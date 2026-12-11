package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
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
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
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
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Importação de planilhas dos três pontos: estoque (itens), colaboradores e entradas de estoque.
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
    private final Validator validator;
    private final TransactionTemplate tx;
    private final long maxBytes;
    private final int maxLinhas;

    public ImportacaoPlanilhaService(EpiRepository epiRepo, FuncionarioRepository funcRepo, MovimentacaoRepository movRepo,
                                     UsuarioRepository usuarioRepo, EpiService epiService,
                                     FuncionarioService funcionarioService, MovimentacaoService movService,
                                     Validator validator, PlatformTransactionManager txManager,
                                     @Value("${app.planilhas.tamanho-max-mb:5}") int tamanhoMaxMb,
                                     @Value("${app.planilhas.max-linhas:5000}") int maxLinhas) {
        this.epiRepo = epiRepo;
        this.funcRepo = funcRepo;
        this.movRepo = movRepo;
        this.usuarioRepo = usuarioRepo;
        this.epiService = epiService;
        this.funcionarioService = funcionarioService;
        this.movService = movService;
        this.validator = validator;
        this.tx = new TransactionTemplate(txManager);
        this.maxBytes = tamanhoMaxMb * 1024L * 1024L;
        this.maxLinhas = maxLinhas;
    }

    /** Linha validada, pronta para gravar. {@code gravar} devolve true quando cria e false quando atualiza. */
    /** Linha válida pronta para gravar. {@code novo}: cria (true) ou atualiza (false) um registro. */
    private record Pendente(int linha, boolean novo, Supplier<Boolean> gravar) {}

    /** Resultado da leitura + validação (fase 1), comum à conferência e à importação. */
    private record Analise(LeitorPlanilha.Conteudo conteudo, List<ErroLinha> erros, List<Pendente> pendentes,
                           List<String> avisos) {}

    private static final class FalhaGravacao extends RuntimeException {
        final int linha;
        FalhaGravacao(int linha, String msg) { super(msg); this.linha = linha; }
    }

    public ResultadoImportacao importar(ModeloPlanilha modelo, MultipartFile arquivo) {
        return importar(modelo, arquivo.getOriginalFilename(), bytes(arquivo));
    }

    /** Conferência antes de importar: lê e valida como a importação, mas não grava nada. */
    public ResultadoValidacao validar(ModeloPlanilha modelo, MultipartFile arquivo) {
        return validar(modelo, arquivo.getOriginalFilename(), bytes(arquivo));
    }

    public ResultadoValidacao validar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes) {
        Analise a = analisar(modelo, nomeArquivo, bytes);
        int novas = (int) a.pendentes().stream().filter(Pendente::novo).count();
        return new ResultadoValidacao(modelo.slug(), a.conteudo().linhas().size(), a.pendentes().size(),
                novas, a.pendentes().size() - novas, a.erros(), a.avisos());
    }

    private byte[] bytes(MultipartFile arquivo) {
        if (arquivo == null || arquivo.isEmpty()) throw new RegraNegocioException("Selecione o arquivo da planilha.");
        if (arquivo.getSize() > maxBytes)
            throw new RegraNegocioException("Arquivo maior que o limite de " + (maxBytes / (1024 * 1024)) + " MB.");
        try {
            return arquivo.getBytes();
        } catch (IOException e) {
            throw new RegraNegocioException("Não foi possível ler o arquivo enviado.");
        }
    }

    private Analise analisar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes) {
        LeitorPlanilha.Conteudo conteudo = LeitorPlanilha.ler(modelo, nomeArquivo, bytes, maxBytes, maxLinhas);
        List<ErroLinha> erros = new ArrayList<>();
        List<Pendente> pendentes = new ArrayList<>();
        int[] neutralizados = {0};
        Map<String, Integer> equipesSemEncarregado = new LinkedHashMap<>();

        switch (modelo) {
            case ESTOQUE -> validarEstoque(conteudo.linhas(), erros, pendentes, neutralizados);
            case COLABORADORES -> validarColaboradores(conteudo.linhas(), erros, pendentes, neutralizados, equipesSemEncarregado);
            case ENTRADAS -> validarEntradas(conteudo.linhas(), erros, pendentes, neutralizados);
        }

        erros.sort(Comparator.comparingInt(ErroLinha::linha));
        List<String> avisos = new ArrayList<>();
        if (neutralizados[0] > 0)
            avisos.add(neutralizados[0] + " valor(es) de texto começavam com =, +, - ou @ e tiveram esses caracteres removidos (proteção contra fórmulas maliciosas).");
        if (!conteudo.colunasIgnoradas().isEmpty())
            avisos.add("Colunas ignoradas (não fazem parte do modelo): " + String.join(", ", conteudo.colunasIgnoradas()) + ".");
        if (!equipesSemEncarregado.isEmpty()) {
            int total = equipesSemEncarregado.values().stream().mapToInt(Integer::intValue).sum();
            avisos.add(total + " colaborador(es) com equipe que não corresponde a nenhum encarregado e não aparecerão para "
                    + "encarregados: " + equipesSemEncarregado.entrySet().stream()
                        .map(e -> "\"" + e.getKey() + "\" (" + e.getValue() + ")").collect(Collectors.joining(", ")) + ".");
        }
        return new Analise(conteudo, erros, pendentes, avisos);
    }

    public ResultadoImportacao importar(ModeloPlanilha modelo, String nomeArquivo, byte[] bytes) {
        Analise a = analisar(modelo, nomeArquivo, bytes);
        List<Pendente> pendentes = a.pendentes();

        int[] criadas = {0}, atualizadas = {0};
        if (!pendentes.isEmpty()) {
            try {
                tx.executeWithoutResult(status -> {
                    for (Pendente p : pendentes) {
                        try {
                            if (Boolean.TRUE.equals(p.gravar().get())) criadas[0]++;
                            else atualizadas[0]++;
                        } catch (RegraNegocioException | RecursoNaoEncontradoException e) {
                            throw new FalhaGravacao(p.linha(), e.getMessage());
                        } catch (DataIntegrityViolationException e) {
                            throw new FalhaGravacao(p.linha(), "registro duplicado ou inválido para o banco de dados");
                        }
                    }
                });
            } catch (FalhaGravacao f) {
                // regra violada só no momento da gravação (ex.: outro usuário cadastrou o mesmo código agora)
                throw new RegraNegocioException("Nenhuma linha foi gravada. Linha " + f.linha + ": " + f.getMessage()
                        + ". Corrija e envie o arquivo novamente.");
            }
        }

        var auth = SecurityContextHolder.getContext().getAuthentication();
        log.info("Importação de planilha [{}] por {}: {} linha(s), {} criada(s), {} atualizada(s), {} erro(s)",
                modelo.slug(), auth != null ? auth.getName() : "?", a.conteudo().linhas().size(), criadas[0], atualizadas[0],
                a.erros().stream().map(ErroLinha::linha).distinct().count());
        return new ResultadoImportacao(modelo.slug(), a.conteudo().linhas().size(), criadas[0] + atualizadas[0],
                criadas[0], atualizadas[0], a.erros(), a.avisos());
    }

    // ================================================================== estoque

    private void validarEstoque(List<Linha> linhas, List<ErroLinha> erros, List<Pendente> pendentes, int[] neutralizados) {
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
            final Long idFinal = id;
            pendentes.add(new Pendente(l.numero(), idFinal == 0L, () -> {
                if (idFinal == 0L) { epiService.criar(req); return true; }
                epiService.atualizar(idFinal, req);
                return false;
            }));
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
            pendentes.add(new Pendente(l.numero(), idFinal == 0L, () -> {
                if (idFinal == 0L) { funcionarioService.criar(req); return true; }
                funcionarioService.atualizar(idFinal, req);
                return false;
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
            pendentes.add(new Pendente(l.numero(), true, () -> { movService.criar(req); return true; }));
        }
    }

    // ================================================================== leitura tipada de uma linha

    /** Lê os campos de uma linha acumulando os erros ("Linha N: Quantidade inválida: ..."). */
    private final class Campos {
        private final ModeloPlanilha modelo;
        private final Linha linha;
        private final int[] neutralizados;
        private final List<ErroLinha> erros = new ArrayList<>();

        Campos(ModeloPlanilha modelo, Linha linha, int[] neutralizados) {
            this.modelo = modelo;
            this.linha = linha;
            this.neutralizados = neutralizados;
        }

        boolean ok() { return erros.isEmpty(); }
        List<ErroLinha> erros() { return erros; }
        void erro(String msg) { erros.add(new ErroLinha(linha.numero(), msg)); }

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
                if (col(campo).obrigatoria() && !(linha.get(campo) instanceof LeitorPlanilha.ErroCelula))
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
                    if (col(campo).obrigatoria()) erro(invalido(campo) + " (só tinha caracteres de fórmula)");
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
