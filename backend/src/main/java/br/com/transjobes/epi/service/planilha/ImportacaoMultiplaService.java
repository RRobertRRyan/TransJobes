package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.PlanilhaDTO.AbaRoteada;
import br.com.transjobes.epi.dto.PlanilhaDTO.AnaliseMultipla;
import br.com.transjobes.epi.dto.PlanilhaDTO.ResumoDestino;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Contexto;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Lote;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Pendente;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Tipo;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.AbaBruta;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.Linha;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/**
 * Importação de uma planilha com vários destinos: cada aba é lida, o cabeçalho é localizado nas primeiras linhas e
 * as colunas dizem para onde os dados vão — Funcionários, Estoque (itens), Entradas, Veículos ou, da planilha de gestão
 * de frotas, Ordens de serviço, Diário de bordo, Revisões e Entregas do diário ({@link ImportacaoFrotaService}). Uma aba pode ir para
 * mais de um destino (um controle de recebimentos cadastra os itens e lança as entradas deles).
 *
 * <p>Cada destino usa a validação do seu módulo ({@link ImportacaoPlanilhaService#analisarDestino}), que evita
 * duplicados no arquivo e no banco e só completa campos vazios de quem já existe. A exceção é a planilha modelo do
 * sistema (cabeçalho com as obrigatórias marcadas com "*"): nela a chave atualiza o registro inteiro, como sempre. A prévia não grava nada; a
 * importação grava os destinos marcados numa transação só, na ordem de {@link #ORDEM} (colaboradores → itens → entradas →
 * veículos → OS → diário → revisões → entregas).
 */
@Service
@Slf4j
public class ImportacaoMultiplaService {

    /**
     * Ordem de análise e gravação: as entradas precisam dos itens que o estoque cria no mesmo envio, e OS, diário,
     * revisões e entregas, dos veículos.
     */
    static final List<ModeloPlanilha> ORDEM = List.of(ModeloPlanilha.COLABORADORES, ModeloPlanilha.ESTOQUE,
            ModeloPlanilha.ENTRADAS, ModeloPlanilha.VEICULOS, ModeloPlanilha.ORDENS_SERVICO, ModeloPlanilha.DIARIO_BORDO,
            ModeloPlanilha.REVISOES, ModeloPlanilha.ENTREGAS_DIARIO);

    private static final Map<ModeloPlanilha, String> TITULOS = Map.of(
            ModeloPlanilha.COLABORADORES, "Funcionários", ModeloPlanilha.ESTOQUE, "Estoque",
            ModeloPlanilha.ENTRADAS, "Entradas", ModeloPlanilha.VEICULOS, "Veículos",
            ModeloPlanilha.ORDENS_SERVICO, "Ordens de serviço", ModeloPlanilha.DIARIO_BORDO, "Diário de bordo",
            ModeloPlanilha.REVISOES, "Revisões", ModeloPlanilha.ENTREGAS_DIARIO, "Entregas do diário");

    /** Abas de instruções (como a do modelo) nunca são dados, mesmo tendo "Descrição" numa célula. */
    private static final Set<String> ABAS_DE_AJUDA = Set.of("instrucoes", "instrucao", "leiame", "ajuda", "comopreencher");

    private final ImportacaoPlanilhaService importacao;
    private final ImportacaoFrotaService frota;

    public ImportacaoMultiplaService(ImportacaoPlanilhaService importacao, ImportacaoFrotaService frota) {
        this.importacao = importacao;
        this.frota = frota;
    }

    /**
     * Prévia: para onde vai cada aba e o que cada destino receberia. Nada é gravado.
     *
     * @param destinos destinos marcados (slugs); null = os detectados, menos Entradas (mexe no saldo: só se marcar),
     *                 mais o destino da tela de origem
     * @param rotas    aba → destinos escolhidos pelo usuário (lista vazia = ignorar a aba); abas ausentes = detecção
     * @param origem   módulo da tela que abriu o modal (estoque, colaboradores, entradas)
     */
    public AnaliseMultipla analisar(MultipartFile arquivo, Collection<String> destinos, Map<String, List<String>> rotas, String origem) {
        return analisar(arquivo.getOriginalFilename(), importacao.bytes(arquivo), destinos, rotas, origem);
    }

    public AnaliseMultipla analisar(String nome, byte[] bytes, Collection<String> destinos, Map<String, List<String>> rotas, String origem) {
        return executar(nome, bytes, destinos, rotas, origem).resposta(false);
    }

    public AnaliseMultipla importar(MultipartFile arquivo, Collection<String> destinos, Map<String, List<String>> rotas, String origem) {
        return importar(arquivo.getOriginalFilename(), importacao.bytes(arquivo), destinos, rotas, origem);
    }

    public AnaliseMultipla importar(String nome, byte[] bytes, Collection<String> destinos, Map<String, List<String>> rotas, String origem) {
        Execucao e = executar(nome, bytes, destinos, rotas, origem);
        List<Pendente> pendentes = new ArrayList<>();
        for (ModeloPlanilha d : ORDEM) {
            Lote lote = e.lotes().get(d);
            if (lote != null && e.selecionados().contains(d)) pendentes.addAll(lote.pendentes());
        }
        if (pendentes.isEmpty())
            throw new RegraNegocioException("Nada a importar: marque ao menos um destino com linhas válidas.");
        importacao.gravar(pendentes);

        var auth = SecurityContextHolder.getContext().getAuthentication();
        log.info("Importação de planilha com vários destinos por {}: {}", auth != null ? auth.getName() : "?",
                e.lotes().entrySet().stream().filter(x -> e.selecionados().contains(x.getKey()))
                        .map(x -> x.getKey().slug() + "=" + x.getValue().pendentes().size()).toList());
        return e.resposta(true);
    }

    // ------------------------------------------------------------------ roteamento

    /** Cabeçalho e destinos reconhecidos de uma aba. */
    private record Deteccao(int iCab, Set<ModeloPlanilha> destinos, List<String> colunas, int dados, String motivo) {}

    private record Execucao(List<AbaRoteada> abas, Map<ModeloPlanilha, Lote> lotes, Map<ModeloPlanilha, List<String>> abasPorDestino,
                            Set<ModeloPlanilha> selecionados) {
        AnaliseMultipla resposta(boolean gravado) {
            List<ResumoDestino> resumos = new ArrayList<>();
            for (ModeloPlanilha d : ORDEM) {
                Lote l = lotes.get(d);
                if (l == null) continue;
                resumos.add(new ResumoDestino(d.slug(), TITULOS.get(d), selecionados.contains(d), abasPorDestino.get(d),
                        l.linhas().size(), (int) l.contar(Tipo.CRIADO), (int) l.contar(Tipo.ATUALIZADO),
                        (int) l.contar(Tipo.COMPLEMENTADO), l.contagem().consolidadas, l.contagem().semAlteracao,
                        l.contagem().ignoradas, l.erros(), l.avisos()));
            }
            return new AnaliseMultipla(abas, resumos, gravado);
        }
    }

    private Execucao executar(String nome, byte[] bytes, Collection<String> destinosPedidos, Map<String, List<String>> rotas,
                              String origem) {
        List<AbaBruta> abas = LeitorPlanilha.lerAbas(nome, bytes, importacao.maxBytes(), importacao.maxLinhas());
        Map<String, List<String>> escolhas = rotas == null ? Map.of() : rotas;

        List<AbaRoteada> roteadas = new ArrayList<>();
        Map<ModeloPlanilha, List<Linha>> linhas = new EnumMap<>(ModeloPlanilha.class);
        Map<ModeloPlanilha, Boolean> modeloOficial = new EnumMap<>(ModeloPlanilha.class);
        Map<ModeloPlanilha, List<String>> abasPorDestino = new EnumMap<>(ModeloPlanilha.class);
        Set<ModeloPlanilha> detectadosNoArquivo = EnumSet.noneOf(ModeloPlanilha.class);

        for (AbaBruta aba : abas) {
            Deteccao d = detectar(aba);
            detectadosNoArquivo.addAll(d.destinos());
            List<String> escolha = escolhas.get(aba.nome());
            Set<ModeloPlanilha> destinos = escolha == null ? d.destinos() : destinosDe(escolha);
            String motivo = d.motivo();
            if (d.iCab() < 0 || d.dados() == 0) destinos = Set.of();
            else if (destinos.isEmpty() && escolha != null) motivo = "ignorada por escolha sua";
            for (ModeloPlanilha destino : ORDEM) {
                if (!destinos.contains(destino)) continue;
                List<Linha> daAba = destino == ModeloPlanilha.ENTREGAS_DIARIO
                        ? ImportacaoFrotaService.linhasEntregas(aba, d.iCab(), importacao.maxLinhas())
                        : LeitorPlanilha.mapearAba(destino, aba, d.iCab(), importacao.maxLinhas()).linhas();
                linhas.computeIfAbsent(destino, k -> new ArrayList<>()).addAll(daAba);
                // regra do modelo (atualiza o registro inteiro) só quando TODAS as abas do destino são a planilha modelo
                modeloOficial.merge(destino, LeitorPlanilha.ehModeloOficial(destino, aba.linhas().get(d.iCab())), Boolean::logicalAnd);
                abasPorDestino.computeIfAbsent(destino, k -> new ArrayList<>()).add(aba.nome());
            }
            roteadas.add(new AbaRoteada(aba.nome(), d.iCab() >= 0 ? (Integer) aba.linhas().get(d.iCab()).get(0) : null,
                    d.dados(), slugs(d.destinos()), slugs(destinos), d.colunas(), destinos.isEmpty() ? motivo : null));
        }

        Set<ModeloPlanilha> selecionados;
        if (destinosPedidos != null) {
            selecionados = destinosDe(destinosPedidos);
        } else {
            selecionados = EnumSet.noneOf(ModeloPlanilha.class);
            selecionados.addAll(linhas.keySet());
            selecionados.remove(ModeloPlanilha.ENTRADAS); // mexe no saldo: só quando a pessoa marca
            ModeloPlanilha daTela = ModeloPlanilha.doSlug(origem == null ? "" : origem);
            if (daTela != null && linhas.containsKey(daTela)) selecionados.add(daTela);
        }

        Contexto ctx = new Contexto();
        ctx.estoqueSelecionado = selecionados.contains(ModeloPlanilha.ESTOQUE);
        ctx.veiculosSelecionado = selecionados.contains(ModeloPlanilha.VEICULOS);
        Map<ModeloPlanilha, Lote> lotes = new EnumMap<>(ModeloPlanilha.class);
        for (ModeloPlanilha destino : ORDEM) {
            List<Linha> doDestino = linhas.get(destino);
            if (doDestino == null || doDestino.isEmpty()) continue;
            lotes.put(destino, ImportacaoFrotaService.ehFrota(destino) ? frota.analisar(destino, doDestino, ctx)
                    : importacao.analisarDestino(destino, doDestino, modeloOficial.getOrDefault(destino, false), ctx));
        }
        if (lotes.isEmpty() && detectadosNoArquivo.isEmpty())
            throw new RegraNegocioException("Nenhuma aba do arquivo tem colunas reconhecidas. O cabeçalho é procurado nas "
                    + LeitorPlanilha.LINHAS_BUSCA_CABECALHO + " primeiras linhas de cada aba: use nomes como Descrição/Item, "
                    + "Matrícula/Nome, Data/Quantidade/NF, Frota nº/Placa, Nº da OS/Data de abertura ou Data/Frota/KM inicial.");
        return new Execucao(roteadas, lotes, abasPorDestino, selecionados);
    }

    /**
     * Linha do cabeçalho (entre as primeiras) e destinos, pelas colunas reconhecidas:
     * <ul>
     *   <li>Funcionários: nome + (matrícula, CPF ou cargo);</li>
     *   <li>Veículos: frota nº + (equipamento, placa, marca ou modelo);</li>
     *   <li>Entradas: data + item (código ou descrição) + quantidade + (documento ou valor);</li>
     *   <li>Estoque: descrição do item (quando a aba não é de funcionários, veículos nem frota);</li>
     *   <li>Ordens de serviço: nº da OS + data de abertura + descrição do serviço;</li>
     *   <li>Diário de bordo: data + frota + km/horímetro inicial;</li>
     *   <li>Revisões: frota + data da última revisão;</li>
     *   <li>Entregas do diário: frota + duas ou mais colunas de mês (cabeçalho com data).</li>
     * </ul>
     * Uma aba de diário, revisões ou OS não vai para Veículos, mesmo tendo equipamento/marca/modelo.
     */
    static Deteccao detectar(AbaBruta aba) {
        List<List<Object>> brutas = aba.linhas();
        if (ABAS_DE_AJUDA.contains(PlanilhaUtil.normalizar(aba.nome())))
            return new Deteccao(-1, Set.of(), List.of(), 0, "aba de instruções");
        if (brutas.isEmpty() || brutas.get(0) == null) return new Deteccao(-1, Set.of(), List.of(), 0, "aba vazia");

        int melhor = -1, melhorQtd = 0;
        Set<ModeloPlanilha> melhorDestinos = Set.of();
        List<String> melhorColunas = List.of();
        for (int k = 0; k < brutas.size() && k < LeitorPlanilha.LINHAS_BUSCA_CABECALHO; k++) {
            List<Object> linha = brutas.get(k);
            if (linha == null) break;
            Map<ModeloPlanilha, Map<String, Integer>> mapas = new EnumMap<>(ModeloPlanilha.class);
            for (ModeloPlanilha m : ORDEM) mapas.put(m, LeitorPlanilha.mapaCabecalho(m, linha));
            Map<Integer, String> meses = ImportacaoFrotaService.colunasDeMes(linha);
            Set<ModeloPlanilha> destinos = destinosPelasColunas(mapas, meses.size());
            if (destinos.isEmpty()) continue;
            Set<Integer> indices = new TreeSet<>();
            destinos.forEach(m -> indices.addAll(mapas.get(m).values()));
            if (destinos.contains(ModeloPlanilha.ENTREGAS_DIARIO)) indices.addAll(meses.keySet());
            if (indices.size() > melhorQtd) {
                melhor = k;
                melhorQtd = indices.size();
                melhorDestinos = destinos;
                List<String> cols = new ArrayList<>();
                for (Integer i : indices) cols.add(PlanilhaUtil.texto(linha.get(i)));
                melhorColunas = cols;
            }
        }
        if (melhor < 0)
            return new Deteccao(-1, Set.of(), List.of(), 0, "nenhuma coluna reconhecida (painel, gráfico ou resumo)");
        int dados = 0;
        for (int k = melhor + 1; k < brutas.size(); k++) if (brutas.get(k) != null) dados++;
        return new Deteccao(melhor, melhorDestinos, melhorColunas, dados,
                dados == 0 ? "sem linhas de dados abaixo do cabeçalho" : null);
    }

    private static Set<ModeloPlanilha> destinosPelasColunas(Map<ModeloPlanilha, Map<String, Integer>> m, int colunasDeMes) {
        Map<String, Integer> col = m.get(ModeloPlanilha.COLABORADORES), vei = m.get(ModeloPlanilha.VEICULOS),
                ent = m.get(ModeloPlanilha.ENTRADAS), est = m.get(ModeloPlanilha.ESTOQUE),
                os = m.get(ModeloPlanilha.ORDENS_SERVICO), dia = m.get(ModeloPlanilha.DIARIO_BORDO),
                rev = m.get(ModeloPlanilha.REVISOES), etg = m.get(ModeloPlanilha.ENTREGAS_DIARIO);
        Set<ModeloPlanilha> d = EnumSet.noneOf(ModeloPlanilha.class);
        boolean ordens = os.containsKey("numero") && os.containsKey("dataAbertura") && os.containsKey("descricao");
        boolean diario = dia.containsKey("data") && dia.containsKey("frota") && dia.containsKey("medidorSaida");
        boolean revisoes = rev.containsKey("frota") && rev.containsKey("dataUltimaRevisao");
        boolean entregas = etg.containsKey("frota") && colunasDeMes >= 2;
        boolean frota = ordens || diario || revisoes;
        boolean colaboradores = col.containsKey("nome")
                && (col.containsKey("matricula") || col.containsKey("cpf") || col.containsKey("cargo"));
        boolean veiculos = !frota && vei.containsKey("frotaNumero")
                && (vei.containsKey("equipamento") || vei.containsKey("placa") || vei.containsKey("marca") || vei.containsKey("modelo"));
        boolean entradas = ent.containsKey("data") && (ent.containsKey("codigo") || ent.containsKey("descricao"))
                && ent.containsKey("quantidade")
                && (ent.containsKey("documento") || ent.containsKey("valorUnitario") || ent.containsKey("valorTotal"));
        if (colaboradores) d.add(ModeloPlanilha.COLABORADORES);
        if (veiculos) d.add(ModeloPlanilha.VEICULOS);
        if (entradas) d.add(ModeloPlanilha.ENTRADAS);
        if (est.containsKey("descricao") && !colaboradores && !veiculos && !frota) d.add(ModeloPlanilha.ESTOQUE);
        if (ordens) d.add(ModeloPlanilha.ORDENS_SERVICO);
        if (diario) d.add(ModeloPlanilha.DIARIO_BORDO);
        if (revisoes) d.add(ModeloPlanilha.REVISOES);
        if (entregas && !frota) d.add(ModeloPlanilha.ENTREGAS_DIARIO);
        return d;
    }

    private static Set<ModeloPlanilha> destinosDe(Collection<String> slugs) {
        Set<ModeloPlanilha> s = EnumSet.noneOf(ModeloPlanilha.class);
        for (String slug : slugs) {
            if (slug == null || slug.isBlank()) continue;
            ModeloPlanilha m = ModeloPlanilha.doSlug(slug.trim());
            if (m == null) throw new RegraNegocioException("Destino de importação desconhecido: " + slug);
            s.add(m);
        }
        return s;
    }

    private static List<String> slugs(Set<ModeloPlanilha> destinos) {
        return ORDEM.stream().filter(destinos::contains).map(ModeloPlanilha::slug).toList();
    }
}
