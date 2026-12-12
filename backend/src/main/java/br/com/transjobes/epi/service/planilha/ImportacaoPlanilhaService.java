package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.dto.FrotaDTO;
import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.PlanilhaDTO.ErroLinha;
import br.com.transjobes.epi.dto.PlanilhaDTO.ResultadoImportacao;
import br.com.transjobes.epi.dto.PlanilhaDTO.ResultadoValidacao;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import br.com.transjobes.epi.service.frota.VeiculoService;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.Linha;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.stream.Collectors;

/**
 * Importação de planilhas: estoque (itens), colaboradores, entradas de estoque e veículos. Cada destino tem a regra
 * do modelo (planilha modelo completa) e a regra flexível (planilhas de controle: só completa campos vazios de quem já
 * existe). A importação com vários destinos num arquivo só fica em {@link ImportacaoMultiplaService}.
 *
 * <p>Fluxo: (1) valida o arquivo (tamanho, tipo real, limites) e mapeia as colunas pelo cabeçalho;
 * (2) valida CADA linha — obrigatórios, tipos (número, inteiro, data, Sim/Não), não negativos, tamanhos,
 * regras de negócio (duplicidade no arquivo e no banco, vínculo do item/equipe) — juntando os erros como
 * "Linha N: ..."; (3) grava todas as linhas válidas numa ÚNICA transação, reaproveitando os serviços de
 * cadastro (as mesmas regras das telas). Linhas com erro não são gravadas e voltam no resumo.
 */
@Service
@Slf4j
public class ImportacaoPlanilhaService {

    private final EpiRepository epiRepo;
    private final FuncionarioRepository funcRepo;
    private final MovimentacaoRepository movRepo;
    private final UsuarioRepository usuarioRepo;
    private final EpiService epiService;
    private final FuncionarioService funcionarioService;
    private final MovimentacaoService movService;
    private final VeiculoRepository veiculoRepo;
    private final VeiculoService veiculoService;
    private final Validator validator;
    private final TransactionTemplate tx;
    private final long maxBytes;
    private final int maxLinhas;

    public ImportacaoPlanilhaService(EpiRepository epiRepo, FuncionarioRepository funcRepo, MovimentacaoRepository movRepo,
                                     UsuarioRepository usuarioRepo, EpiService epiService,
                                     FuncionarioService funcionarioService, MovimentacaoService movService,
                                     VeiculoRepository veiculoRepo, VeiculoService veiculoService,
                                     Validator validator, PlatformTransactionManager txManager,
                                     @Value("${app.planilhas.tamanho-max-mb:20}") int tamanhoMaxMb,
                                     @Value("${app.planilhas.max-linhas:20000}") int maxLinhas) {
        this.epiRepo = epiRepo;
        this.funcRepo = funcRepo;
        this.movRepo = movRepo;
        this.usuarioRepo = usuarioRepo;
        this.epiService = epiService;
        this.funcionarioService = funcionarioService;
        this.movService = movService;
        this.veiculoRepo = veiculoRepo;
        this.veiculoService = veiculoService;
        this.validator = validator;
        this.tx = new TransactionTemplate(txManager);
        this.maxBytes = tamanhoMaxMb * 1024L * 1024L;
        this.maxLinhas = maxLinhas;
    }

    /** O que a gravação de uma linha faz com o registro. */
    enum Tipo { CRIADO, ATUALIZADO, COMPLEMENTADO }

    /** Linha válida pronta para gravar ({@code aba}: null quando o arquivo tem um destino só). */
    record Pendente(int linha, String aba, Tipo tipo, Runnable gravar) {}

    /** Contagens que não viram registro gravado. */
    static final class Contagem {
        /** linhas repetidas somadas a outra linha do mesmo registro */
        int consolidadas;
        /** registros que já existiam sem nada a completar */
        int semAlteracao;
        /** linhas válidas que não geram registro (entrada sem NF ou já lançada) */
        int ignoradas;
    }

    /**
     * Estado compartilhado pelos destinos de uma mesma importação: as entradas acham pela descrição os itens que o
     * estoque vai criar no mesmo envio.
     */
    static final class Contexto {
        boolean estoqueSelecionado;
        /** chave da descrição (ou código em maiúsculas) → descrição final do item (existente ou a criar) */
        final Map<String, String> itensPorChave = new HashMap<>();
        final Map<String, String> itensPorCodigo = new HashMap<>();
        boolean veiculosSelecionado;
        /** frota (chave de {@link ImportacaoFrotaService#chaveFrota}) → tipo, dos veículos que a importação vai criar */
        final Map<String, TipoVeiculo> frotasNovas = new HashMap<>();
    }

    /** Validação de um destino: o que gravar, os erros por linha e os avisos. */
    record Lote(ModeloPlanilha destino, List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes,
                List<String> avisos, Contagem contagem) {
        long contar(Tipo t) { return pendentes.stream().filter(p -> p.tipo() == t).count(); }
        int linhasComErro() { return (int) erros.stream().map(e -> e.aba() + "|" + e.linha()).distinct().count(); }
    }

    /** Resultado da leitura + validação (fase 1), comum à conferência e à importação de um destino só. */
    private record Analise(LeitorPlanilha.Conteudo conteudo, Lote lote) {
        List<ErroLinha> erros() { return lote.erros(); }
        List<String> avisos() { return lote.avisos(); }
        Contagem contagem() { return lote.contagem(); }
        long contar(Tipo t) { return lote.contar(t); }
        int linhasComErro() { return lote.linhasComErro(); }
    }

    private static final class FalhaGravacao extends RuntimeException {
        final int linha;
        final String aba;
        FalhaGravacao(int linha, String aba, String msg) { super(msg); this.linha = linha; this.aba = aba; }
    }

    long maxBytes() { return maxBytes; }
    int maxLinhas() { return maxLinhas; }

    public ResultadoImportacao importar(ModeloPlanilha modelo, MultipartFile arquivo) {
        return importar(modelo, arquivo, null);
    }

    public ResultadoImportacao importar(ModeloPlanilha modelo, MultipartFile arquivo, String aba) {
        return importar(modelo, arquivo.getOriginalFilename(), bytes(arquivo), aba);
    }

    /** Conferência antes de importar: lê e valida como a importação, mas não grava nada. */
    public ResultadoValidacao validar(ModeloPlanilha modelo, MultipartFile arquivo) {
        return validar(modelo, arquivo, null);
    }

    public ResultadoValidacao validar(ModeloPlanilha modelo, MultipartFile arquivo, String aba) {
        return validar(modelo, arquivo.getOriginalFilename(), bytes(arquivo), aba);
    }

    public ResultadoValidacao validar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes) {
        return validar(modelo, nomeArquivo, bytes, null);
    }

    public ResultadoValidacao validar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes, String aba) {
        Analise a = analisar(modelo, nomeArquivo, bytes, aba);
        int total = a.conteudo().linhas().size();
        return new ResultadoValidacao(modelo.slug(), total, total - a.linhasComErro(),
                (int) a.contar(Tipo.CRIADO), (int) a.contar(Tipo.ATUALIZADO), a.erros(), a.avisos(),
                (int) a.contar(Tipo.COMPLEMENTADO), a.contagem().consolidadas, a.contagem().semAlteracao,
                a.conteudo().abas(), a.conteudo().aba());
    }

    byte[] bytes(MultipartFile arquivo) {
        if (arquivo == null || arquivo.isEmpty()) throw new RegraNegocioException("Selecione o arquivo da planilha.");
        if (arquivo.getSize() > maxBytes)
            throw new RegraNegocioException("Arquivo maior que o limite de " + (maxBytes / (1024 * 1024)) + " MB.");
        try {
            return arquivo.getBytes();
        } catch (IOException e) {
            throw new RegraNegocioException("Não foi possível ler o arquivo enviado.");
        }
    }

    private Analise analisar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes, String aba) {
        LeitorPlanilha.Conteudo conteudo = LeitorPlanilha.ler(modelo, nomeArquivo, bytes, maxBytes, maxLinhas, aba);
        Contexto ctx = new Contexto();
        ctx.estoqueSelecionado = modelo == ModeloPlanilha.ESTOQUE;
        Lote lote = analisarDestino(modelo, conteudo.linhas(), modelo.temTodasObrigatorias(conteudo.campos()), ctx);
        if (conteudo.aba() != null && modelo.flexivel() && !modelo.temTodasObrigatorias(conteudo.campos()))
            lote.avisos().add(0, "Dados lidos da aba \"" + conteudo.aba() + "\" (cabeçalho na linha " + conteudo.linhaCabecalho() + ").");
        if (!conteudo.colunasIgnoradas().isEmpty())
            lote.avisos().add("Colunas ignoradas" + (modelo.temTodasObrigatorias(conteudo.campos()) ? " (não fazem parte do modelo)" : "")
                    + ": " + String.join(", ", conteudo.colunasIgnoradas()) + ".");
        return new Analise(conteudo, lote);
    }

    /**
     * Valida as linhas de um destino. Com todas as colunas obrigatórias do modelo vale a regra do modelo (a chave
     * atualiza o registro inteiro); sem elas, a regra flexível: só completa campos vazios de quem já existe.
     *
     * @param modelo usar a regra do modelo (planilha modelo completa)
     */
    Lote analisarDestino(ModeloPlanilha destino, List<Linha> linhas, boolean modelo, Contexto ctx) {
        List<ErroLinha> erros = new ArrayList<>();
        List<Pendente> pendentes = new ArrayList<>();
        List<String> avisos = new ArrayList<>();
        Contagem contagem = new Contagem();
        int[] neutralizados = {0};
        Map<String, Integer> equipesSemEncarregado = new LinkedHashMap<>();

        switch (destino) {
            case ESTOQUE -> {
                if (modelo) validarEstoque(linhas, erros, pendentes, neutralizados, ctx);
                else validarEstoqueFlexivel(linhas, erros, pendentes, neutralizados, contagem, avisos, ctx);
            }
            case COLABORADORES -> {
                if (modelo) validarColaboradores(linhas, erros, pendentes, neutralizados, equipesSemEncarregado);
                else validarColaboradoresFlexivel(linhas, erros, pendentes, neutralizados, contagem, avisos, equipesSemEncarregado);
            }
            case ENTRADAS -> {
                if (modelo) validarEntradas(linhas, erros, pendentes, neutralizados);
                else validarEntradasFlexivel(linhas, erros, pendentes, neutralizados, contagem, avisos, ctx);
            }
            case VEICULOS -> validarVeiculos(linhas, erros, pendentes, neutralizados, contagem, avisos, ctx);
            default -> throw new IllegalArgumentException("destino de frota: use ImportacaoFrotaService");
        }

        erros.sort(Comparator.comparing((ErroLinha e) -> e.aba() == null ? "" : e.aba()).thenComparingInt(ErroLinha::linha));
        if (neutralizados[0] > 0)
            avisos.add(neutralizados[0] + " valor(es) de texto começavam com =, +, - ou @ e tiveram esses caracteres removidos (proteção contra fórmulas maliciosas).");
        if (!equipesSemEncarregado.isEmpty()) {
            int total = equipesSemEncarregado.values().stream().mapToInt(Integer::intValue).sum();
            avisos.add(total + " colaborador(es) com equipe que não corresponde a nenhum encarregado e não aparecerão para "
                    + "encarregados: " + equipesSemEncarregado.entrySet().stream()
                        .map(e -> "\"" + e.getKey() + "\" (" + e.getValue() + ")").collect(Collectors.joining(", ")) + ".");
        }
        return new Lote(destino, linhas, erros, pendentes, avisos, contagem);
    }

    /** Grava tudo numa transação só: se uma linha falhar agora, nada é gravado. */
    void gravar(List<Pendente> pendentes) {
        if (pendentes.isEmpty()) return;
        try {
            tx.executeWithoutResult(status -> {
                for (Pendente p : pendentes) {
                    try {
                        p.gravar().run();
                    } catch (RegraNegocioException | RecursoNaoEncontradoException e) {
                        throw new FalhaGravacao(p.linha(), p.aba(), e.getMessage());
                    } catch (DataIntegrityViolationException e) {
                        throw new FalhaGravacao(p.linha(), p.aba(), "registro duplicado ou inválido para o banco de dados");
                    }
                }
            });
        } catch (FalhaGravacao f) {
            // regra violada só no momento da gravação (ex.: outro usuário cadastrou o mesmo código agora)
            throw new RegraNegocioException("Nenhuma linha foi gravada. " + new ErroLinha(f.linha, f.getMessage(), f.aba).texto()
                    + ". Corrija e envie o arquivo novamente.");
        }
    }

    public ResultadoImportacao importar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes) {
        return importar(modelo, nomeArquivo, bytes, null);
    }

    public ResultadoImportacao importar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes, String aba) {
        Analise a = analisar(modelo, nomeArquivo, bytes, aba);
        gravar(a.lote().pendentes());

        int criadas = (int) a.contar(Tipo.CRIADO), atualizadas = (int) a.contar(Tipo.ATUALIZADO),
                complementadas = (int) a.contar(Tipo.COMPLEMENTADO);
        var auth = SecurityContextHolder.getContext().getAuthentication();
        log.info("Importação de planilha [{}] por {}: {} linha(s), {} criada(s), {} atualizada(s), {} complementada(s), "
                        + "{} consolidada(s), {} erro(s)",
                modelo.slug(), auth != null ? auth.getName() : "?", a.conteudo().linhas().size(), criadas, atualizadas,
                complementadas, a.contagem().consolidadas, a.linhasComErro());
        return new ResultadoImportacao(modelo.slug(), a.conteudo().linhas().size(), criadas + atualizadas + complementadas,
                criadas, atualizadas, a.erros(), a.avisos(), complementadas, a.contagem().consolidadas,
                a.contagem().semAlteracao, a.conteudo().abas(), a.conteudo().aba());
    }

    // ================================================================== estoque

    private void validarEstoque(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes, int[] neutralizados,
                                Contexto ctx) {
        Map<String, Integer> codigos = new HashMap<>(), descricoes = new HashMap<>();
        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.ESTOQUE, l, neutralizados);
            String codigo = c.texto("codigo", 20);
            String descricao = c.texto("descricao", 120);
            String categoria = c.texto("categoria", 60);
            String ca = c.texto("ca", 20);
            LocalDate validadeCa = c.data("validadeCa", false);
            Integer min = c.inteiro("estoqueMinimo", 0);
            Integer max = c.inteiro("estoqueMaximo", 0);
            BigDecimal valor = c.dinheiro("valorUnitario");
            String obs = c.texto("observacoes", 255);

            if (min != null && max != null && max < min)
                c.erro("estoque máximo (" + max + ") menor que o estoque mínimo (" + min + ")");
            Long id = 0L;
            if (codigo != null) {
                c.duplicadoNoArquivo(codigos, codigo, "Código " + codigo);
                List<Epi> mesmos = epiRepo.findByCodigoIgnoreCase(codigo);
                Optional<Epi> ativo = mesmos.stream().filter(Epi::getAtivo).findFirst();
                if (ativo.isPresent()) id = ativo.get().getId();
                else if (!mesmos.isEmpty())
                    c.erro("o código " + codigo + " pertence a um item excluído; use outro código ou reative o item");
            }
            if (descricao != null) {
                c.duplicadoNoArquivo(descricoes, descricao, "Descrição \"" + descricao + "\"");
                if (epiRepo.existsByDescricaoIgnoreCaseAndIdNot(descricao, id))
                    c.erro("já existe outro item com a descrição \"" + descricao + "\"");
            }
            if (!c.ok()) { erros.addAll(c.erros()); continue; }

            var req = new EpiDTO.Request(codigo, descricao, categoria, ca, validadeCa, min, max, valor, obs);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            ctx.itensPorChave.put(chaveDescricao(descricao), descricao);
            ctx.itensPorCodigo.put(codigo.toUpperCase(Locale.ROOT), descricao);
            final Long idFinal = id;
            pendentes.add(new Pendente(l.numero(), l.aba(), idFinal == 0L ? Tipo.CRIADO : Tipo.ATUALIZADO, () -> {
                if (idFinal == 0L) epiService.criar(req);
                else epiService.atualizar(idFinal, req);
            }));
        }
    }

    // ================================================================== estoque: planilha operacional

    static final String CATEGORIA_PADRAO = "Geral";
    private static final BigDecimal VALOR_MAXIMO = new BigDecimal("99999999");

    /** Um item da planilha: a primeira linha dele e o que as linhas repetidas acrescentaram. */
    private static final class ItemPlanilha {
        final int linha;
        final String aba, descricao, chave;
        String codigo, categoria, ca, obs;
        LocalDate validadeCa;
        Integer min, max;
        BigDecimal valor;
        Epi existente;
        /** item em que este foi somado (mesmo item do banco achado por código numa linha e descrição noutra) */
        ItemPlanilha mesclado;
        /** descrição do item depois da importação (existente ou criado); null = linha com erro */
        String descricaoFinal;

        ItemPlanilha(int linha, String aba, String descricao) {
            this.linha = linha;
            this.aba = aba;
            this.descricao = descricao;
            this.chave = chaveDescricao(descricao);
        }

        /** Completa só o que está vazio: a primeira linha preenchida de cada campo vale. */
        void completar(ItemPlanilha o) {
            if (codigo == null) codigo = o.codigo;
            if (categoria == null) categoria = o.categoria;
            if (ca == null) ca = o.ca;
            if (validadeCa == null) validadeCa = o.validadeCa;
            if (obs == null) obs = o.obs;
            if (min == null) min = o.min;
            if (max == null) max = o.max;
            if (!positivo(valor)) valor = positivo(o.valor) ? o.valor : (valor != null ? valor : o.valor);
        }
    }

    /** Descrição para comparar itens: sem acento, sem diferença de maiúsculas e com espaços simples. */
    static String chaveDescricao(String s) {
        if (s == null) return "";
        String semAcento = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return semAcento.toLowerCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
    }

    private static boolean positivo(BigDecimal v) { return v != null && v.signum() > 0; }
    private static boolean vazio(String s) { return s == null || s.isBlank(); }

    /**
     * Planilha operacional (ex.: controle de recebimentos, compras diretas, pedidos): só a descrição é obrigatória.
     * <ul>
     *   <li>linhas do mesmo item (mesmo código ou mesma descrição normalizada) viram um item só;</li>
     *   <li>item que já existe (pelo código ou pela descrição normalizada) não é duplicado: só os campos vazios
     *       ou zerados dele (valor unitário, observações, categoria, CA) são preenchidos;</li>
     *   <li>item novo: código gerado quando não vier, categoria "Geral", mínimo/máximo 0 e valor unitário pelo
     *       valor total ÷ quantidade quando a planilha só tiver o total.</li>
     * </ul>
     * O saldo não muda (quantidades servem só para calcular o valor unitário).
     */
    private void validarEstoqueFlexivel(List<Linha> linhasArquivo, List<ErroLinha> erros, List<Pendente> pendentes,
                                        int[] neutralizados, Contagem contagem, List<String> avisos, Contexto ctx) {
        List<ItemPlanilha> itens = new ArrayList<>();
        Map<String, ItemPlanilha> porCodigo = new HashMap<>(), porDescricao = new HashMap<>();
        int calculados = 0, ignorados = 0;
        Set<String> obrigatorios = Set.of("descricao");

        for (Linha l : linhasArquivo) {
            Campos c = new Campos(ModeloPlanilha.ESTOQUE, l, neutralizados, obrigatorios);
            String descricao = c.texto("descricao", 120);
            ItemPlanilha it = new ItemPlanilha(l.numero(), l.aba(), descricao);
            it.codigo = c.texto("codigo", 20);
            it.categoria = c.texto("categoria", 60);
            it.ca = c.texto("ca", 20);
            it.validadeCa = c.data("validadeCa", false);
            it.min = c.inteiro("estoqueMinimo", 0);
            it.max = c.inteiro("estoqueMaximo", 0);
            it.obs = c.texto("observacoes", 255);
            if (it.min != null && it.max != null && it.max < it.min)
                c.erro("estoque máximo (" + it.max + ") menor que o estoque mínimo (" + it.min + ")");

            // valor unitário: a coluna própria; senão valor total da linha ÷ quantidade. Texto que não é número
            // (comum em planilhas de controle: "80cm", "a confirmar") é ignorado, sem barrar a linha.
            Object brutoUnit = l.get("valorUnitario"), brutoTotal = l.get("valorTotal");
            BigDecimal unit = numeroOuNulo(brutoUnit);
            if (unit == null && PlanilhaUtil.texto(brutoUnit) != null) ignorados++;
            if (unit == null) {
                BigDecimal total = numeroOuNulo(brutoTotal);
                if (total == null && PlanilhaUtil.texto(brutoTotal) != null) ignorados++;
                BigDecimal qtd = numeroOuNulo(l.get("quantidade"));
                if (total != null && qtd != null && qtd.signum() > 0) {
                    unit = total.divide(qtd, 2, RoundingMode.HALF_UP);
                    calculados++;
                }
            }
            if (unit != null && unit.compareTo(VALOR_MAXIMO) > 0) { c.erro("Valor unitário muito alto"); unit = null; }
            it.valor = unit == null ? null : unit.setScale(2, RoundingMode.HALF_UP);

            if (!c.ok()) { erros.addAll(c.erros()); continue; }

            ItemPlanilha mesmo = it.codigo != null ? porCodigo.get(it.codigo.toUpperCase(Locale.ROOT)) : null;
            if (mesmo == null) mesmo = porDescricao.get(it.chave);
            if (mesmo != null && it.codigo != null && mesmo.codigo != null && !mesmo.codigo.equalsIgnoreCase(it.codigo)) {
                erros.add(new ErroLinha(l.numero(), "a descrição \"" + descricao + "\" já aparece " + onde(mesmo.aba, mesmo.linha, l.aba())
                        + " com o código " + mesmo.codigo, l.aba()));
                continue;
            }
            if (mesmo != null) {
                mesmo.completar(it);
                contagem.consolidadas++;
                if (mesmo.codigo != null) porCodigo.putIfAbsent(mesmo.codigo.toUpperCase(Locale.ROOT), mesmo);
                porDescricao.putIfAbsent(it.chave, mesmo);
                continue;
            }
            itens.add(it);
            if (it.codigo != null) porCodigo.put(it.codigo.toUpperCase(Locale.ROOT), it);
            porDescricao.put(it.chave, it);
        }

        // ---- itens do banco: pelo código e, sem código (ou código desconhecido), pela descrição normalizada
        Map<String, Epi> bancoPorDescricao = new HashMap<>();
        for (Epi e : epiRepo.findByAtivoTrueOrderByDescricaoAsc()) bancoPorDescricao.putIfAbsent(chaveDescricao(e.getDescricao()), e);
        Map<Long, ItemPlanilha> porExistente = new LinkedHashMap<>();
        List<ItemPlanilha> novos = new ArrayList<>();
        int pelaDescricaoComOutroCodigo = 0;
        for (ItemPlanilha it : itens) {
            Epi existente = null;
            if (it.codigo != null) {
                List<Epi> mesmos = epiRepo.findByCodigoIgnoreCase(it.codigo);
                existente = mesmos.stream().filter(Epi::getAtivo).findFirst().orElse(null);
                if (existente == null && !mesmos.isEmpty()) {
                    erros.add(new ErroLinha(it.linha, "o código " + it.codigo + " pertence a um item excluído; use outro código ou reative o item", it.aba));
                    continue;
                }
            }
            if (existente == null) {
                existente = bancoPorDescricao.get(it.chave);
                if (existente != null && it.codigo != null) pelaDescricaoComOutroCodigo++;
            }
            if (existente == null) { novos.add(it); continue; }
            ItemPlanilha anterior = porExistente.get(existente.getId());
            if (anterior != null) { anterior.completar(it); it.mesclado = anterior; contagem.consolidadas++; continue; } // código numa linha, descrição noutra
            it.existente = existente;
            porExistente.put(existente.getId(), it);
        }

        // ---- existentes: só completa o que está vazio ou zerado (nada digitado à mão é sobrescrito)
        for (ItemPlanilha it : porExistente.values()) {
            Epi e = it.existente;
            String categoria = vazio(e.getCategoria()) && it.categoria != null ? it.categoria : e.getCategoria();
            boolean semCa = vazio(e.getCa());
            String ca = semCa && it.ca != null ? it.ca : e.getCa();
            LocalDate validade = e.getValidadeCa() == null && (semCa || it.ca == null || it.ca.equalsIgnoreCase(e.getCa()))
                    && it.validadeCa != null ? it.validadeCa : e.getValidadeCa();
            BigDecimal valor = !positivo(e.getValorUnitario()) && positivo(it.valor) ? it.valor : e.getValorUnitario();
            String obs = vazio(e.getObservacoes()) && it.obs != null ? it.obs : e.getObservacoes();
            boolean muda = !Objects.equals(categoria, e.getCategoria()) || !Objects.equals(ca, e.getCa())
                    || !Objects.equals(validade, e.getValidadeCa()) || !Objects.equals(obs, e.getObservacoes())
                    || valor != e.getValorUnitario();
            if (!muda) { contagem.semAlteracao++; it.descricaoFinal = e.getDescricao(); continue; }
            // código de barras e vínculo com o book ficam como estão (null = mantém)
            var req = new EpiDTO.Request(e.getCodigo(), e.getDescricao(), categoria, ca, validade, e.getEstoqueMinimo(),
                    e.getEstoqueMaximo(), valor, obs);
            Campos c = new Campos(ModeloPlanilha.ESTOQUE, new Linha(it.linha, Map.of()), neutralizados, obrigatorios);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            final Long id = e.getId();
            pendentes.add(new Pendente(it.linha, it.aba, Tipo.COMPLEMENTADO, () -> epiService.atualizar(id, req)));
            it.descricaoFinal = e.getDescricao();
        }

        // ---- novos: código gerado (próximo número livre) quando a planilha não traz
        Set<String> codigosUsados = new HashSet<>();
        long maior = 0;
        for (String cod : epiRepo.todosCodigos()) {
            if (cod == null) continue;
            codigosUsados.add(cod.trim().toUpperCase(Locale.ROOT));
            if (cod.trim().matches("\\d{1,12}")) maior = Math.max(maior, Long.parseLong(cod.trim()));
        }
        for (ItemPlanilha it : novos) if (it.codigo != null) codigosUsados.add(it.codigo.toUpperCase(Locale.ROOT));
        List<String> gerados = new ArrayList<>();
        int semValor = 0, semCategoria = 0;
        for (ItemPlanilha it : novos) {
            String codigo = it.codigo;
            if (codigo == null) {
                do { codigo = String.valueOf(++maior); } while (!codigosUsados.add(codigo));
                gerados.add(codigo);
            }
            if (epiRepo.existsByDescricaoIgnoreCaseAndIdNot(it.descricao, 0L)) {
                erros.add(new ErroLinha(it.linha, "já existe outro item com a descrição \"" + it.descricao + "\" (item excluído; reative-o)", it.aba));
                continue;
            }
            if (it.categoria == null) semCategoria++;
            if (it.valor == null) semValor++;
            int min = it.min != null ? it.min : 0;
            int max = it.max != null ? it.max : min;
            var req = new EpiDTO.Request(codigo, it.descricao, it.categoria != null ? it.categoria : CATEGORIA_PADRAO,
                    it.ca, it.validadeCa, min, max, it.valor != null ? it.valor : BigDecimal.ZERO.setScale(2), it.obs);
            Campos c = new Campos(ModeloPlanilha.ESTOQUE, new Linha(it.linha, Map.of()), neutralizados, obrigatorios);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            pendentes.add(new Pendente(it.linha, it.aba, Tipo.CRIADO, () -> epiService.criar(req)));
            it.descricaoFinal = it.descricao;
        }

        // ---- itens que as entradas do mesmo envio podem usar (pela descrição ou pelo código da planilha)
        porDescricao.forEach((chave, g) -> { String d = descricaoFinal(g); if (d != null) ctx.itensPorChave.put(chave, d); });
        porCodigo.forEach((cod, g) -> { String d = descricaoFinal(g); if (d != null) ctx.itensPorCodigo.put(cod, d); });

        // ---- avisos do que foi deduzido
        if (contagem.consolidadas > 0)
            avisos.add(contagem.consolidadas + " linha(s) repetida(s) do mesmo item foram consolidadas (o item não é duplicado).");
        if (calculados > 0)
            avisos.add(calculados + " valor(es) unitário(s) calculado(s) pelo valor total ÷ quantidade da linha.");
        if (ignorados > 0)
            avisos.add(ignorados + " valor(es) que não são número foram ignorados.");
        if (!gerados.isEmpty())
            avisos.add(gerados.size() + " item(ns) sem código receberam código automático"
                    + (gerados.size() == 1 ? " (" + gerados.get(0) + ")." : " (" + gerados.get(0) + " a " + gerados.get(gerados.size() - 1) + ")."));
        if (semCategoria > 0)
            avisos.add(semCategoria + " item(ns) novo(s) sem categoria entram em \"" + CATEGORIA_PADRAO + "\".");
        if (semValor > 0)
            avisos.add(semValor + " item(ns) novo(s) sem valor ficam com valor unitário R$ 0,00.");
        if (pelaDescricaoComOutroCodigo > 0)
            avisos.add(pelaDescricaoComOutroCodigo + " item(ns) encontrado(s) pela descrição com código diferente: o código do cadastro foi mantido.");
        if (contagem.semAlteracao > 0)
            avisos.add(contagem.semAlteracao + " item(ns) já cadastrado(s) sem nada a completar.");
        avisos.add("O cadastro de itens não muda o saldo: as quantidades só entram pelas entradas.");
    }

    private static String descricaoFinal(ItemPlanilha g) {
        while (g.mesclado != null) g = g.mesclado;
        return g.descricaoFinal;
    }

    /** "na linha 3" (mesma aba) ou "na aba Compras, linha 3". */
    static String onde(String aba, int linha, String abaAtual) {
        return aba == null || aba.equals(abaAtual) ? "na linha " + linha : "na aba \"" + aba + "\", linha " + linha;
    }

    /** Número da célula ou null (vazio, texto que não é número, erro de fórmula ou negativo). */
    private static BigDecimal numeroOuNulo(Object v) {
        if (v == null || v instanceof LeitorPlanilha.ErroCelula || PlanilhaUtil.texto(v) == null) return null;
        try {
            BigDecimal n = PlanilhaUtil.numero(v);
            return n.signum() < 0 ? null : n;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    // ================================================================== colaboradores

    private void validarColaboradores(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes, int[] neutralizados,
                                      Map<String, Integer> equipesSemEncarregado) {
        Map<String, Integer> matriculas = new HashMap<>(), cpfs = new HashMap<>();
        // vínculo com as equipes: grafia diferente ("equipe inocencia - ms") é corrigida para o nome oficial,
        // senão o encarregado não enxerga o colaborador (o escopo da equipe compara o nome do setor)
        Map<String, String> equipes = new HashMap<>();
        usuarioRepo.setoresDeEncarregados().forEach(s -> equipes.put(PlanilhaUtil.normalizar(s), s));

        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.COLABORADORES, l, neutralizados);
            String matricula = c.texto("matricula", 20);
            String nome = c.texto("nome", 120);
            String cpf = c.cpf("cpf");
            String cargo = c.texto("cargo", 80);
            String setor = c.texto("setor", 80);
            LocalDate admissao = c.data("dataAdmissao", true);
            Boolean ativo = c.booleano("ativo");
            String obs = c.texto("observacoes", 255);

            // grafia diferente é corrigida; equipe que não é de nenhum encarregado vira aviso (só para linhas válidas)
            String equipeDesconhecida = null;
            if (setor != null) {
                String oficial = equipes.get(PlanilhaUtil.normalizar(setor));
                if (oficial != null) setor = oficial;
                else if (!equipes.isEmpty()) equipeDesconhecida = setor;
            }
            Long id = 0L;
            Funcionario existente = null;
            if (matricula != null) {
                c.duplicadoNoArquivo(matriculas, matricula, "Matrícula " + matricula);
                existente = funcRepo.findByMatricula(matricula).orElse(null);
                if (existente != null) id = existente.getId();
            }
            if (cpf != null) {
                c.duplicadoNoArquivo(cpfs, cpf, "CPF " + cpf);
                if (funcRepo.cpfEmUso(cpf, cpf.replaceAll("\\D", ""), id))
                    c.erro("CPF " + cpf + " já cadastrado para outro colaborador");
            }
            if (!c.ok()) { erros.addAll(c.erros()); continue; }

            // "Ativo" vazio: novo entra ativo; existente mantém a situação atual
            Boolean ativoFinal = ativo != null ? ativo : existente == null || Boolean.TRUE.equals(existente.getAtivo());
            var req = new FuncionarioDTO.Request(matricula, nome, cpf, cargo, setor, admissao, ativoFinal, obs);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            final Long idFinal = id;
            pendentes.add(new Pendente(l.numero(), l.aba(), idFinal == 0L ? Tipo.CRIADO : Tipo.ATUALIZADO, () -> {
                if (idFinal == 0L) funcionarioService.criar(req);
                else funcionarioService.atualizar(idFinal, req);
            }));
            if (equipeDesconhecida != null) equipesSemEncarregado.merge(equipeDesconhecida, 1, Integer::sum);
        }
    }

    // ================================================================== entradas

    private void validarEntradas(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes, int[] neutralizados) {
        Map<String, Integer> notas = new HashMap<>();
        Map<String, Optional<Epi>> cacheEpi = new HashMap<>();
        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.ENTRADAS, l, neutralizados);
            LocalDate data = c.data("data", true);
            String codigo = c.texto("codigo", 20);
            Integer qtd = c.inteiro("quantidade", 1);
            BigDecimal valor = c.dinheiro("valorUnitario");
            String documento = c.texto("documento", 40);
            String fornecedor = c.texto("fornecedor", 120);
            String obs = c.texto("observacoes", 255);

            if (qtd != null && qtd > 1_000_000) c.erro("Quantidade inválida: " + qtd + " (máximo 1.000.000 por linha)");
            if (data != null && data.isBefore(LocalDate.now().minusYears(10))) c.erro("data " + data.format(PlanilhaUtil.DATA_BR) + " muito antiga");
            Epi epi = null;
            if (codigo != null) {
                epi = cacheEpi.computeIfAbsent(codigo.toLowerCase(Locale.ROOT), k ->
                        epiRepo.findByCodigoIgnoreCase(codigo).stream().filter(Epi::getAtivo).findFirst()).orElse(null);
                if (epi == null) c.erro("item com código " + codigo + " não encontrado no estoque (cadastre o item antes)");
            }
            if (epi != null && documento != null) {
                c.duplicadoNoArquivo(notas, epi.getId() + "|" + documento.toLowerCase(Locale.ROOT),
                        "Entrada do item " + codigo + " com o documento " + documento);
                if (movRepo.existsByTipoAndEpiIdAndDocumentoIgnoreCase(TipoMovimentacao.ENTRADA, epi.getId(), documento))
                    c.erro("a entrada do documento " + documento + " para o item " + codigo + " já foi lançada");
            }
            if (!c.ok()) { erros.addAll(c.erros()); continue; }

            var req = new MovimentacaoDTO.Request(data, TipoMovimentacao.ENTRADA, epi.getId(), null, qtd, valor,
                    documento, fornecedor, obs);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            pendentes.add(new Pendente(l.numero(), l.aba(), Tipo.CRIADO, () -> movService.criar(req)));
        }
    }

    // ================================================================== colaboradores: planilha operacional

    /** Um colaborador da planilha (a primeira linha e o que as repetidas acrescentaram). */
    private static final class PessoaPlanilha {
        final int linha;
        final String aba;
        String matricula, nome, chaveNome, cpf, cargo, setor, obs;
        LocalDate admissao;
        Boolean ativo;
        Funcionario existente;

        PessoaPlanilha(int linha, String aba) { this.linha = linha; this.aba = aba; }

        void completar(PessoaPlanilha o) {
            if (matricula == null) matricula = o.matricula;
            if (nome == null) { nome = o.nome; chaveNome = o.chaveNome; }
            if (cpf == null) cpf = o.cpf;
            if (cargo == null) cargo = o.cargo;
            if (setor == null) setor = o.setor;
            if (admissao == null) admissao = o.admissao;
            if (ativo == null) ativo = o.ativo;
            if (obs == null) obs = o.obs;
        }

        /** Matrícula ou CPF diferentes: são pessoas diferentes (homônimos). */
        boolean conflita(PessoaPlanilha o) {
            return (matricula != null && o.matricula != null && !matricula.equalsIgnoreCase(o.matricula))
                    || (cpf != null && o.cpf != null && !digitos(cpf).equals(digitos(o.cpf)));
        }
    }

    private static String digitos(String s) { return s == null ? null : s.replaceAll("\\D", ""); }

    /**
     * Colaboradores de uma planilha qualquer: chave pela matrícula, depois CPF, depois nome normalizado (só quando o
     * nome é de um cadastro só). Quem já existe só tem campos vazios completados (CPF, cargo, equipe, admissão,
     * observações); a situação (ativo) nunca muda por aqui. Colaborador novo precisa de matrícula, nome e cargo.
     */
    private void validarColaboradoresFlexivel(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes,
                                              int[] neutralizados, Contagem contagem, List<String> avisos,
                                              Map<String, Integer> equipesSemEncarregado) {
        Map<String, String> equipes = new HashMap<>();
        usuarioRepo.setoresDeEncarregados().forEach(s -> equipes.put(PlanilhaUtil.normalizar(s), s));
        List<PessoaPlanilha> pessoas = new ArrayList<>();
        Map<String, PessoaPlanilha> porMatricula = new HashMap<>(), porCpf = new HashMap<>(), porNome = new HashMap<>();

        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.COLABORADORES, l, neutralizados, Set.of());
            PessoaPlanilha p = new PessoaPlanilha(l.numero(), l.aba());
            p.matricula = c.texto("matricula", 20);
            p.nome = c.texto("nome", 120);
            p.cpf = c.cpf("cpf");
            p.cargo = c.texto("cargo", 80);
            p.setor = c.texto("setor", 80);
            p.admissao = c.data("dataAdmissao", true);
            p.ativo = c.booleano("ativo");
            p.obs = c.texto("observacoes", 255);
            if (c.ok() && p.matricula == null && p.cpf == null && p.nome == null)
                c.erro("linha sem matrícula, CPF ou nome do colaborador");
            if (!c.ok()) { erros.addAll(c.erros()); continue; }
            if (p.setor != null) {
                String oficial = equipes.get(PlanilhaUtil.normalizar(p.setor));
                if (oficial != null) p.setor = oficial;
            }
            p.chaveNome = p.nome == null ? null : chaveDescricao(p.nome);

            PessoaPlanilha mesmo = p.matricula != null ? porMatricula.get(p.matricula.toUpperCase(Locale.ROOT)) : null;
            if (mesmo == null && p.cpf != null) mesmo = porCpf.get(digitos(p.cpf));
            if (mesmo == null && p.chaveNome != null) {
                PessoaPlanilha n = porNome.get(p.chaveNome);
                if (n != null && !n.conflita(p)) mesmo = n;
            }
            if (mesmo != null && mesmo.conflita(p)) {
                erros.add(new ErroLinha(l.numero(), "matrícula ou CPF diferente do mesmo colaborador " + onde(mesmo.aba, mesmo.linha, l.aba()), l.aba()));
                continue;
            }
            PessoaPlanilha alvo = mesmo != null ? mesmo : p;
            if (mesmo != null) { mesmo.completar(p); contagem.consolidadas++; }
            else pessoas.add(p);
            if (alvo.matricula != null) porMatricula.putIfAbsent(alvo.matricula.toUpperCase(Locale.ROOT), alvo);
            if (alvo.cpf != null) porCpf.putIfAbsent(digitos(alvo.cpf), alvo);
            if (alvo.chaveNome != null) porNome.putIfAbsent(alvo.chaveNome, alvo);
        }

        // ---- cadastro: matrícula, CPF e (sem matrícula na planilha) nome normalizado
        Map<String, List<Funcionario>> bancoPorNome = new HashMap<>();
        for (Funcionario f : funcRepo.findAll())
            bancoPorNome.computeIfAbsent(chaveDescricao(f.getNome()), k -> new ArrayList<>()).add(f);
        Map<Long, PessoaPlanilha> porExistente = new LinkedHashMap<>();
        List<PessoaPlanilha> novos = new ArrayList<>();
        for (PessoaPlanilha p : pessoas) {
            Funcionario f = p.matricula != null ? funcRepo.findByMatricula(p.matricula).orElse(null) : null;
            if (f == null && p.cpf != null) {
                f = funcRepo.porCpf(p.cpf, digitos(p.cpf)).stream().findFirst().orElse(null);
                if (f != null && p.matricula != null) {
                    erros.add(new ErroLinha(p.linha, "CPF " + p.cpf + " já cadastrado para a matrícula " + f.getMatricula(), p.aba));
                    continue;
                }
            }
            if (f == null && p.matricula == null && p.chaveNome != null) {
                List<Funcionario> mesmos = bancoPorNome.getOrDefault(p.chaveNome, List.of()).stream()
                        .filter(x -> p.cpf == null || vazio(x.getCpf()) || digitos(x.getCpf()).equals(digitos(p.cpf))).toList();
                if (mesmos.size() > 1) {
                    erros.add(new ErroLinha(p.linha, mesmos.size() + " colaboradores com o nome \"" + p.nome + "\": informe a matrícula", p.aba));
                    continue;
                }
                if (mesmos.size() == 1) f = mesmos.get(0);
            }
            if (f == null) { novos.add(p); continue; }
            PessoaPlanilha anterior = porExistente.get(f.getId());
            if (anterior != null) { anterior.completar(p); contagem.consolidadas++; continue; }
            p.existente = f;
            porExistente.put(f.getId(), p);
        }

        for (PessoaPlanilha p : porExistente.values()) {
            Funcionario f = p.existente;
            String cpf = f.getCpf();
            if (vazio(cpf) && p.cpf != null) {
                if (funcRepo.cpfEmUso(p.cpf, digitos(p.cpf), f.getId()))
                    erros.add(new ErroLinha(p.linha, "CPF " + p.cpf + " já cadastrado para outro colaborador (não foi completado)", p.aba));
                else cpf = p.cpf;
            }
            String cargo = vazio(f.getCargo()) && p.cargo != null ? p.cargo : f.getCargo();
            String setor = vazio(f.getSetor()) && p.setor != null ? p.setor : f.getSetor();
            LocalDate admissao = f.getDataAdmissao() == null && p.admissao != null ? p.admissao : f.getDataAdmissao();
            String obs = vazio(f.getObservacoes()) && p.obs != null ? p.obs : f.getObservacoes();
            if (Objects.equals(cpf, f.getCpf()) && Objects.equals(cargo, f.getCargo()) && Objects.equals(setor, f.getSetor())
                    && Objects.equals(admissao, f.getDataAdmissao()) && Objects.equals(obs, f.getObservacoes())) {
                contagem.semAlteracao++;
                continue;
            }
            var req = new FuncionarioDTO.Request(f.getMatricula(), f.getNome(), cpf, cargo, setor, admissao, f.getAtivo(), obs);
            Campos c = new Campos(ModeloPlanilha.COLABORADORES, new Linha(p.linha, Map.of(), p.aba), neutralizados, Set.of());
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            if (!Objects.equals(setor, f.getSetor()) && !equipes.isEmpty() && !equipes.containsValue(setor))
                equipesSemEncarregado.merge(setor, 1, Integer::sum);
            final Long id = f.getId();
            pendentes.add(new Pendente(p.linha, p.aba, Tipo.COMPLEMENTADO, () -> funcionarioService.atualizar(id, req)));
        }

        for (PessoaPlanilha p : novos) {
            List<String> faltam = new ArrayList<>();
            if (p.matricula == null) faltam.add("Matrícula");
            if (p.nome == null) faltam.add("Nome");
            if (p.cargo == null) faltam.add("Cargo");
            if (!faltam.isEmpty()) {
                erros.add(new ErroLinha(p.linha, "colaborador não encontrado no cadastro; para cadastrar informe " + String.join(", ", faltam), p.aba));
                continue;
            }
            if (p.cpf != null && funcRepo.cpfEmUso(p.cpf, digitos(p.cpf), 0L)) {
                erros.add(new ErroLinha(p.linha, "CPF " + p.cpf + " já cadastrado para outro colaborador", p.aba));
                continue;
            }
            var req = new FuncionarioDTO.Request(p.matricula, p.nome, p.cpf, p.cargo, p.setor, p.admissao,
                    p.ativo == null || p.ativo, p.obs);
            Campos c = new Campos(ModeloPlanilha.COLABORADORES, new Linha(p.linha, Map.of(), p.aba), neutralizados, Set.of());
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            if (p.setor != null && !equipes.isEmpty() && !equipes.containsValue(p.setor))
                equipesSemEncarregado.merge(p.setor, 1, Integer::sum);
            pendentes.add(new Pendente(p.linha, p.aba, Tipo.CRIADO, () -> funcionarioService.criar(req)));
        }

        if (contagem.consolidadas > 0)
            avisos.add(contagem.consolidadas + " linha(s) repetida(s) do mesmo colaborador foram consolidadas.");
        if (contagem.semAlteracao > 0)
            avisos.add(contagem.semAlteracao + " colaborador(es) já cadastrado(s) sem nada a completar.");
    }

    // ================================================================== entradas: planilha operacional

    /**
     * Recebimentos/compras de uma planilha qualquer: o item é achado pelo código ou pela descrição normalizada
     * (inclusive os que o destino Estoque vai cadastrar no mesmo envio). Sem nota fiscal/documento a linha não é
     * lançada (não daria para evitar lançar o mesmo saldo duas vezes); item + documento já lançado também não.
     */
    private void validarEntradasFlexivel(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes,
                                         int[] neutralizados, Contagem contagem, List<String> avisos, Contexto ctx) {
        Map<String, Epi> porDescricao = new HashMap<>();
        for (Epi e : epiRepo.findByAtivoTrueOrderByDescricaoAsc()) porDescricao.putIfAbsent(chaveDescricao(e.getDescricao()), e);
        Map<String, Optional<Epi>> porCodigo = new HashMap<>();
        Set<String> notas = new HashSet<>();
        int semDocumento = 0, jaLancadas = 0, calculados = 0, aCadastrar = 0;

        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.ENTRADAS, l, neutralizados, Set.of("data", "quantidade"));
            LocalDate data = c.data("data", true);
            String codigo = c.texto("codigo", 20);
            String descricao = c.texto("descricao", 120);
            Integer qtd = c.inteiro("quantidade", 1);
            String documento = c.texto("documento", 40);
            String fornecedor = c.texto("fornecedor", 120);
            String obs = c.texto("observacoes", 255);
            if (c.ok() && codigo == null && descricao == null) c.erro("informe o código ou a descrição do item");
            if (qtd != null && qtd > 1_000_000) c.erro("Quantidade inválida: " + qtd + " (máximo 1.000.000 por linha)");
            if (data != null && data.isBefore(LocalDate.now().minusYears(10))) c.erro("data " + data.format(PlanilhaUtil.DATA_BR) + " muito antiga");
            BigDecimal valor = numeroOuNulo(l.get("valorUnitario"));
            if (valor == null && qtd != null && qtd > 0) {
                BigDecimal total = numeroOuNulo(l.get("valorTotal"));
                if (total != null) { valor = total.divide(BigDecimal.valueOf(qtd), 2, RoundingMode.HALF_UP); calculados++; }
            }
            if (valor != null && valor.compareTo(VALOR_MAXIMO) > 0) c.erro("Valor unitário muito alto");
            if (!c.ok()) { erros.addAll(c.erros()); continue; }
            if (documento == null) { semDocumento++; continue; }

            Epi epi = null;
            if (codigo != null)
                epi = porCodigo.computeIfAbsent(codigo.toUpperCase(Locale.ROOT), k ->
                        epiRepo.findByCodigoIgnoreCase(codigo).stream().filter(Epi::getAtivo).findFirst()).orElse(null);
            if (epi == null && descricao != null) epi = porDescricao.get(chaveDescricao(descricao));
            String novo = null;
            if (epi == null && ctx.estoqueSelecionado) {
                if (codigo != null) novo = ctx.itensPorCodigo.get(codigo.toUpperCase(Locale.ROOT));
                if (novo == null && descricao != null) novo = ctx.itensPorChave.get(chaveDescricao(descricao));
            }
            if (epi == null && novo == null) {
                String item = descricao != null ? "\"" + descricao + "\"" : "com código " + codigo;
                erros.add(new ErroLinha(l.numero(), "item " + item + " não está no estoque"
                        + (ctx.estoqueSelecionado ? "" : " (marque o destino Estoque para cadastrar os itens desta planilha)"), l.aba()));
                continue;
            }
            String chaveNota = (epi != null ? "id:" + epi.getId() : "novo:" + chaveDescricao(novo)) + "|" + documento.toLowerCase(Locale.ROOT);
            if (!notas.add(chaveNota)) { contagem.consolidadas++; continue; }
            if (epi != null && movRepo.existsByTipoAndEpiIdAndDocumentoIgnoreCase(TipoMovimentacao.ENTRADA, epi.getId(), documento)) {
                jaLancadas++;
                continue;
            }
            var req = new MovimentacaoDTO.Request(data, TipoMovimentacao.ENTRADA, epi != null ? epi.getId() : 0L, null, qtd,
                    valor, documento, fornecedor, obs);
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            if (epi != null) {
                pendentes.add(new Pendente(l.numero(), l.aba(), Tipo.CRIADO, () -> movService.criar(req)));
            } else {
                aCadastrar++;
                final String desc = novo;
                pendentes.add(new Pendente(l.numero(), l.aba(), Tipo.CRIADO, () -> {
                    // o item foi criado antes, na mesma transação (o destino Estoque grava primeiro)
                    Long id = epiRepo.findFirstByDescricaoIgnoreCase(desc).filter(Epi::getAtivo).map(Epi::getId)
                            .orElseThrow(() -> new RegraNegocioException("o item \"" + desc + "\" não foi cadastrado"));
                    movService.criar(new MovimentacaoDTO.Request(req.data(), req.tipo(), id, null, req.quantidade(),
                            req.valorUnitario(), req.documento(), req.fornecedor(), req.observacoes()));
                }));
            }
        }

        contagem.ignoradas = semDocumento + jaLancadas;
        if (semDocumento > 0)
            avisos.add(semDocumento + " linha(s) sem nota fiscal/documento não serão lançadas (sem o documento não dá para evitar lançar o mesmo saldo duas vezes).");
        if (jaLancadas > 0)
            avisos.add(jaLancadas + " entrada(s) já lançada(s) antes (mesmo item e documento) ficam de fora.");
        if (contagem.consolidadas > 0)
            avisos.add(contagem.consolidadas + " linha(s) repetida(s) (mesmo item e documento no arquivo) foram consideradas uma vez só.");
        if (calculados > 0)
            avisos.add(calculados + " valor(es) unitário(s) calculado(s) pelo valor total ÷ quantidade.");
        if (aCadastrar > 0)
            avisos.add(aCadastrar + " entrada(s) de itens que o destino Estoque cadastra neste mesmo envio.");
        if (!pendentes.isEmpty())
            avisos.add("Cada entrada soma a quantidade ao saldo do item.");
    }

    // ================================================================== veículos e máquinas

    private static final class VeiculoPlanilha {
        final int linha;
        final String aba;
        String frota, placa, equipamento, marca, modelo, obs;
        TipoVeiculo tipo;
        Integer ano;
        Boolean ativo;

        VeiculoPlanilha(int linha, String aba) { this.linha = linha; this.aba = aba; }

        void completar(VeiculoPlanilha o) {
            if (ativo == null) ativo = o.ativo;
            if (frota == null) frota = o.frota;
            if (placa == null) placa = o.placa;
            if (equipamento == null) equipamento = o.equipamento;
            if (marca == null) marca = o.marca;
            if (modelo == null) modelo = o.modelo;
            if (obs == null) obs = o.obs;
            if (tipo == null) tipo = o.tipo;
            if (ano == null) ano = o.ano;
        }

        boolean conflita(VeiculoPlanilha o) {
            return (frota != null && o.frota != null && !frota.equalsIgnoreCase(o.frota))
                    || (placa != null && o.placa != null && !placa.equals(o.placa));
        }
    }

    private static final java.util.regex.Pattern ANO_FABRICACAO_MODELO =
            java.util.regex.Pattern.compile("^(\\d{4})\\s*/\\s*(\\d{2}|\\d{4})$");

    static String placa(String p) {
        if (p == null || p.isBlank()) return null;
        String s = p.replaceAll("[^A-Za-z0-9]", "").toUpperCase(Locale.ROOT);
        return s.isEmpty() ? null : s;
    }

    /**
     * Veículos e máquinas: chave pela frota nº, depois pela placa. Quem já existe só tem campos vazios completados
     * (marca, modelo, ano, placa, observações). Novo precisa de frota nº e equipamento; veículo precisa de placa.
     */
    private void validarVeiculos(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes, int[] neutralizados,
                                 Contagem contagem, List<String> avisos, Contexto ctx) {
        List<VeiculoPlanilha> itens = new ArrayList<>();
        List<String> situacaoDiferente = new ArrayList<>();
        Map<String, VeiculoPlanilha> porFrota = new HashMap<>(), porPlaca = new HashMap<>();
        for (Linha l : linhas) {
            Campos c = new Campos(ModeloPlanilha.VEICULOS, l, neutralizados, Set.of());
            VeiculoPlanilha v = new VeiculoPlanilha(l.numero(), l.aba());
            v.frota = c.texto("frotaNumero", 10);
            String tipo = c.texto("tipo", 30);
            v.equipamento = c.texto("equipamento", 120);
            v.marca = c.texto("marca", 60);
            v.modelo = c.texto("modelo", 60);
            // "2019/20" (ano de fabricação/modelo, comum em controles de frota) → 2019
            Matcher anoModelo = ANO_FABRICACAO_MODELO.matcher(Objects.toString(PlanilhaUtil.texto(l.get("anoFabricacao")), ""));
            v.ano = anoModelo.matches() ? Integer.valueOf(anoModelo.group(1)) : c.inteiro("anoFabricacao", 0);
            v.placa = placa(c.texto("placa", 12));
            v.obs = c.texto("observacoes", 255);
            String situacao = c.texto("situacao", 20);
            if (situacao != null) {
                try {
                    v.ativo = PlanilhaUtil.booleano(situacao);
                } catch (IllegalArgumentException e) {
                    c.erro("Situação inválida: \"" + situacao + "\" (use Ativo ou Inativo)");
                }
            }
            if (tipo != null) {
                String t = PlanilhaUtil.normalizar(tipo);
                if (t.startsWith("maq")) v.tipo = TipoVeiculo.MAQUINA;
                else if (t.startsWith("vei") || t.startsWith("cam") || t.startsWith("car")) v.tipo = TipoVeiculo.VEICULO;
                else c.erro("Tipo inválido: \"" + tipo + "\" (use Veículo ou Máquina)");
            }
            if (v.ano != null && (v.ano < 1950 || v.ano > 2100)) c.erro("Ano de fabricação inválido: " + v.ano);
            if (v.placa != null && v.placa.length() > 10) c.erro("Placa inválida: \"" + v.placa + "\"");
            if (c.ok() && v.frota == null && v.placa == null) c.erro("linha sem frota nº ou placa");
            if (!c.ok()) { erros.addAll(c.erros()); continue; }

            VeiculoPlanilha mesmo = v.frota != null ? porFrota.get(v.frota.toUpperCase(Locale.ROOT)) : null;
            if (mesmo == null && v.placa != null) mesmo = porPlaca.get(v.placa);
            if (mesmo != null && mesmo.conflita(v)) {
                erros.add(new ErroLinha(l.numero(), "frota nº ou placa diferente do mesmo veículo " + onde(mesmo.aba, mesmo.linha, l.aba()), l.aba()));
                continue;
            }
            VeiculoPlanilha alvo = mesmo != null ? mesmo : v;
            if (mesmo != null) { mesmo.completar(v); contagem.consolidadas++; }
            else itens.add(v);
            if (alvo.frota != null) porFrota.putIfAbsent(alvo.frota.toUpperCase(Locale.ROOT), alvo);
            if (alvo.placa != null) porPlaca.putIfAbsent(alvo.placa, alvo);
        }

        Set<Long> vistos = new HashSet<>();
        for (VeiculoPlanilha v : itens) {
            Veiculo existente = v.frota != null ? veiculoRepo.findFirstByFrotaNumeroIgnoreCase(v.frota).orElse(null) : null;
            if (existente == null && v.placa != null) {
                existente = veiculoRepo.findFirstByPlacaIgnoreCase(v.placa).orElse(null);
                if (existente != null && v.frota != null) {
                    erros.add(new ErroLinha(v.linha, "placa " + v.placa + " já cadastrada na frota " + existente.getFrotaNumero(), v.aba));
                    continue;
                }
            }
            if (existente != null) {
                if (!vistos.add(existente.getId())) { contagem.consolidadas++; continue; }
                if (v.ativo != null && !v.ativo.equals(existente.getAtivo())) situacaoDiferente.add(existente.getFrotaNumero());
                String marca = vazio(existente.getMarca()) && v.marca != null ? v.marca : existente.getMarca();
                String modelo = vazio(existente.getModelo()) && v.modelo != null ? v.modelo : existente.getModelo();
                Integer ano = existente.getAnoFabricacao() == null && v.ano != null ? v.ano : existente.getAnoFabricacao();
                String placa = existente.getPlaca();
                if (vazio(placa) && v.placa != null) {
                    if (veiculoRepo.existsByPlacaIgnoreCaseAndIdNot(v.placa, existente.getId()))
                        erros.add(new ErroLinha(v.linha, "placa " + v.placa + " já cadastrada em outro veículo (não foi completada)", v.aba));
                    else placa = v.placa;
                }
                String obs = vazio(existente.getObservacoes()) && v.obs != null ? v.obs : existente.getObservacoes();
                if (Objects.equals(marca, existente.getMarca()) && Objects.equals(modelo, existente.getModelo())
                        && Objects.equals(ano, existente.getAnoFabricacao()) && Objects.equals(placa, existente.getPlaca())
                        && Objects.equals(obs, existente.getObservacoes())) {
                    contagem.semAlteracao++;
                    continue;
                }
                if (existente.getTipo() == TipoVeiculo.VEICULO && vazio(placa) && Boolean.TRUE.equals(existente.getAtivo())) {
                    erros.add(new ErroLinha(v.linha, "o veículo " + existente.getFrotaNumero() + " está sem placa no cadastro: informe a placa na planilha", v.aba));
                    continue;
                }
                var req = new FrotaDTO.VeiculoRequest(existente.getFrotaNumero(), existente.getTipo(), existente.getEquipamento(),
                        marca, modelo, ano, placa, existente.getAtivo(), existente.getMedidorAtual(), existente.getDataUltimaRevisao(),
                        existente.getMedidorUltimaRevisao(), existente.getIntervaloRevisao(), existente.getValidadeRevisaoMeses(), obs);
                Campos c = new Campos(ModeloPlanilha.VEICULOS, new Linha(v.linha, Map.of(), v.aba), neutralizados, Set.of());
                if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
                final Long id = existente.getId();
                pendentes.add(new Pendente(v.linha, v.aba, Tipo.COMPLEMENTADO, () -> veiculoService.atualizar(id, req)));
                continue;
            }
            List<String> faltam = new ArrayList<>();
            if (v.frota == null) faltam.add("Frota nº");
            if (v.equipamento == null) faltam.add("Equipamento");
            if (!faltam.isEmpty()) {
                erros.add(new ErroLinha(v.linha, "veículo não encontrado no cadastro; para cadastrar informe " + String.join(", ", faltam), v.aba));
                continue;
            }
            TipoVeiculo tipo = v.tipo != null ? v.tipo : v.placa != null ? TipoVeiculo.VEICULO : TipoVeiculo.MAQUINA;
            if (tipo == TipoVeiculo.VEICULO && v.placa == null) {
                erros.add(new ErroLinha(v.linha, "informe a placa do veículo (ou o tipo Máquina)", v.aba));
                continue;
            }
            if (v.placa != null && veiculoRepo.existsByPlacaIgnoreCaseAndIdNot(v.placa, 0L)) {
                erros.add(new ErroLinha(v.linha, "placa " + v.placa + " já cadastrada em outro veículo", v.aba));
                continue;
            }
            var req = new FrotaDTO.VeiculoRequest(v.frota, tipo, v.equipamento, v.marca, v.modelo, v.ano, v.placa,
                    v.ativo == null || v.ativo, null, null, null, null, null, v.obs);
            Campos c = new Campos(ModeloPlanilha.VEICULOS, new Linha(v.linha, Map.of(), v.aba), neutralizados, Set.of());
            if (!c.beanValidation(req)) { erros.addAll(c.erros()); continue; }
            pendentes.add(new Pendente(v.linha, v.aba, Tipo.CRIADO, () -> veiculoService.criar(req)));
            if (ctx != null && ctx.veiculosSelecionado) ctx.frotasNovas.put(ImportacaoFrotaService.chaveFrota(v.frota), tipo);
        }
        if (!situacaoDiferente.isEmpty())
            avisos.add(situacaoDiferente.size() + " frota(s) com situação (Ativo/Inativo) diferente da planilha, mantida como está no "
                    + "sistema (mude no cadastro, se for o caso): " + String.join(", ", situacaoDiferente) + ".");
        if (contagem.consolidadas > 0)
            avisos.add(contagem.consolidadas + " linha(s) repetida(s) do mesmo veículo foram consolidadas.");
        if (contagem.semAlteracao > 0)
            avisos.add(contagem.semAlteracao + " veículo(s) já cadastrado(s) sem nada a completar.");
    }

    // ================================================================== leitura tipada de uma linha

    /** Lê os campos de uma linha acumulando os erros ("Linha N: Quantidade inválida: ..."). */
    private final class Campos {
        private final ModeloPlanilha modelo;
        private final Linha linha;
        private final int[] neutralizados;
        /** Campos obrigatórios nesta leitura; null = os do modelo. */
        private final Set<String> obrigatorios;
        private final List<ErroLinha> erros = new ArrayList<>();

        Campos(ModeloPlanilha modelo, Linha linha, int[] neutralizados) {
            this(modelo, linha, neutralizados, null);
        }

        Campos(ModeloPlanilha modelo, Linha linha, int[] neutralizados, Set<String> obrigatorios) {
            this.modelo = modelo;
            this.linha = linha;
            this.neutralizados = neutralizados;
            this.obrigatorios = obrigatorios;
        }

        private boolean obrigatorio(String campo) {
            return obrigatorios != null ? obrigatorios.contains(campo) : col(campo).obrigatoria();
        }

        boolean ok() { return erros.isEmpty(); }
        List<ErroLinha> erros() { return erros; }
        void erro(String msg) { erros.add(new ErroLinha(linha.numero(), msg, linha.aba())); }

        private ModeloPlanilha.Coluna col(String campo) { return modelo.coluna(campo); }

        /** "Quantidade inválida", "Estoque mínimo inválido"... (concordância pelo primeiro substantivo). */
        private String invalido(String campo) {
            String t = col(campo).titulo();
            String primeira = PlanilhaUtil.normalizar(t.split(" ")[0]);
            boolean fem = Set.of("quantidade", "data", "validade", "descricao", "categoria", "matricula", "nota").contains(primeira);
            return t + (fem ? " inválida" : " inválido");
        }

        /** Valor bruto; célula com erro de fórmula (#N/D...) vira erro da linha. */
        private Object bruto(String campo) {
            Object v = linha.get(campo);
            if (v instanceof LeitorPlanilha.ErroCelula) {
                erro(col(campo).titulo() + ": a célula tem fórmula com erro (#N/D, #VALOR!...) ou sem valor calculado; digite o valor");
                return null;
            }
            return v;
        }

        private boolean faltando(String campo, Object v) {
            if (PlanilhaUtil.texto(v) == null) {
                if (obrigatorio(campo) && !(linha.get(campo) instanceof LeitorPlanilha.ErroCelula))
                    erro(col(campo).titulo() + " é obrigatório");
                return true;
            }
            return false;
        }

        String texto(String campo, int max) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            String s = PlanilhaUtil.texto(v);
            if (PlanilhaUtil.pareceFormula(s)) {
                neutralizados[0]++;
                s = PlanilhaUtil.neutralizarImportacao(s);
                if (s == null) {
                    if (obrigatorio(campo)) erro(invalido(campo) + " (só tinha caracteres de fórmula)");
                    return null;
                }
            }
            if (s.length() > max) erro(col(campo).titulo() + " passa de " + max + " caracteres");
            return s;
        }

        Integer inteiro(String campo, int minimo) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            try {
                Integer n = PlanilhaUtil.inteiro(v);
                if (n < minimo) {
                    erro(invalido(campo) + ": " + n + (minimo == 0 ? " (não pode ser negativo)" : " (deve ser maior que zero)"));
                    return null;
                }
                return n;
            } catch (IllegalArgumentException e) {
                erro(invalido(campo) + ": \"" + PlanilhaUtil.texto(v) + "\" (use um número inteiro)");
                return null;
            }
        }

        BigDecimal dinheiro(String campo) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            try {
                BigDecimal n = PlanilhaUtil.numero(v);
                if (n.signum() < 0) {
                    erro(invalido(campo) + ": " + n.toPlainString() + " (não pode ser negativo)");
                    return null;
                }
                if (n.compareTo(new BigDecimal("99999999")) > 0) {
                    erro(invalido(campo) + ": valor muito alto");
                    return null;
                }
                return n.setScale(2, RoundingMode.HALF_UP);
            } catch (IllegalArgumentException e) {
                erro(invalido(campo) + ": \"" + PlanilhaUtil.texto(v) + "\" (use número, ex.: 12,90)");
                return null;
            }
        }

        LocalDate data(String campo, boolean naoFutura) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            try {
                LocalDate d = PlanilhaUtil.data(v);
                if (d.getYear() < 1900 || d.getYear() > 2200) throw new IllegalArgumentException();
                if (naoFutura && d.isAfter(LocalDate.now())) {
                    erro(col(campo).titulo() + " " + d.format(PlanilhaUtil.DATA_BR) + " está no futuro");
                    return null;
                }
                return d;
            } catch (IllegalArgumentException e) {
                erro(invalido(campo) + ": \"" + PlanilhaUtil.texto(v) + "\" (use dd/mm/aaaa)");
                return null;
            }
        }

        Boolean booleano(String campo) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            try {
                return PlanilhaUtil.booleano(v);
            } catch (IllegalArgumentException e) {
                erro(invalido(campo) + ": \"" + PlanilhaUtil.texto(v) + "\" (use Sim ou Não)");
                return null;
            }
        }

        /** CPF com dígitos verificadores conferidos; devolve no formato 000.000.000-00. */
        String cpf(String campo) {
            Object v = bruto(campo);
            if (faltando(campo, v)) return null;
            String d = PlanilhaUtil.digitosCpf(v);
            if (!PlanilhaUtil.cpfValido(d)) {
                erro("CPF inválido: \"" + PlanilhaUtil.texto(v) + "\"");
                return null;
            }
            return PlanilhaUtil.formatarCpf(d);
        }

        void duplicadoNoArquivo(Map<String, Integer> vistos, String chave, String rotulo) {
            Integer anterior = vistos.putIfAbsent(chave.toLowerCase(Locale.ROOT), linha.numero());
            if (anterior != null) erro(rotulo + " repetido no arquivo (já aparece na linha " + anterior + ")");
        }

        /** As mesmas anotações de validação dos formulários (@Size, @PositiveOrZero...). */
        <T> boolean beanValidation(T req) {
            for (ConstraintViolation<T> v : validator.validate(req)) {
                String prop = v.getPropertyPath().toString();
                String titulo = modelo.colunas().stream().filter(c -> c.campo().equals(prop)).map(ModeloPlanilha.Coluna::titulo)
                        .findFirst().orElse(prop);
                erro(titulo + ": " + v.getMessage());
            }
            return ok();
        }
    }
}
