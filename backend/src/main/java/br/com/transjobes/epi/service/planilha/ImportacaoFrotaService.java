package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.PlanilhaDTO.ErroLinha;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.frota.DiarioBordo;
import br.com.transjobes.epi.model.frota.DiarioEntrega;
import br.com.transjobes.epi.model.frota.OrdemServico;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import br.com.transjobes.epi.repository.frota.DiarioEntregaRepository;
import br.com.transjobes.epi.repository.frota.OrdemServicoRepository;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Contagem;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Contexto;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Lote;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Pendente;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService.Tipo;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.AbaBruta;
import br.com.transjobes.epi.service.planilha.LeitorPlanilha.Linha;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Destinos de frota da importação com vários destinos (planilha de gestão de frotas): ordens de serviço, diário de
 * bordo, revisões e a grade de entregas do diário. Seguem a regra geral da importação: nada é lançado duas vezes e
 * quem já existe só é completado.
 * <ul>
 *   <li>OS: a chave é o número. OS que já existe com o mesmo serviço só é encerrada (se a planilha diz que foi
 *       concluída/cancelada) e tem prioridade/observações vazias completadas; com outro serviço, a linha é recusada.</li>
 *   <li>Diário: frota + data + km/horímetro de saída identificam o lançamento. Meses da frota que já têm o resumo
 *       consolidado são pulados (o consumo seria contado duas vezes).</li>
 *   <li>Revisões: só uma revisão mais nova que a do cadastro substitui a data/medidor da última revisão; o km/horímetro
 *       atual só aumenta.</li>
 *   <li>Entregas: marca o mês que ainda não tem marcação, e passa "Não entregue" para "Entregue"; nunca o contrário.</li>
 * </ul>
 * A frota é achada pelo número com ou sem prefixo ("F-04" = "4") e pode ser um veículo criado no mesmo envio.
 */
@Service
public class ImportacaoFrotaService {

    private static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");
    private static final Pattern FROTA = Pattern.compile("^(?:F(?:ROTA)?)?[\\s\\-–.:Nº°O]*0*(\\d+)$");
    private static final Pattern MES_TEXTO = Pattern.compile("^(\\d{1,2})[/\\-.](\\d{2}|\\d{4})$");
    private static final double LIMITE_KM = 2_000, LIMITE_HORAS = 24;

    private final VeiculoRepository veiculoRepo;
    private final OrdemServicoRepository osRepo;
    private final DiarioBordoRepository diarioRepo;
    private final DiarioEntregaRepository entregaRepo;

    public ImportacaoFrotaService(VeiculoRepository veiculoRepo, OrdemServicoRepository osRepo,
                                  DiarioBordoRepository diarioRepo, DiarioEntregaRepository entregaRepo) {
        this.veiculoRepo = veiculoRepo;
        this.osRepo = osRepo;
        this.diarioRepo = diarioRepo;
        this.entregaRepo = entregaRepo;
    }

    static boolean ehFrota(ModeloPlanilha m) {
        return m == ModeloPlanilha.ORDENS_SERVICO || m == ModeloPlanilha.DIARIO_BORDO
                || m == ModeloPlanilha.REVISOES || m == ModeloPlanilha.ENTREGAS_DIARIO;
    }

    /** "F-04", "F 4", "Frota 4", "04" e 4 → "4"; outros textos ficam normalizados ("Almoxarifado" → "almoxarifado"). */
    static String chaveFrota(String frota) {
        if (frota == null) return null;
        String s = frota.trim().toUpperCase(Locale.ROOT);
        Matcher m = FROTA.matcher(s);
        if (m.matches()) return m.group(1);
        String n = PlanilhaUtil.normalizar(s);
        return n.isEmpty() ? null : n;
    }

    // ================================================================== grade de entregas (colunas por mês)

    /** Mês (yyyy-MM) de um cabeçalho: célula de data (01/10/2025) ou texto 10/2025. */
    static String mesDoCabecalho(Object celula) {
        if (celula instanceof LocalDateTime d) return YearMonth.from(d).toString();
        if (celula instanceof LocalDate d) return YearMonth.from(d).toString();
        String t = PlanilhaUtil.texto(celula);
        if (t == null || celula instanceof Double) return null;
        Matcher m = MES_TEXTO.matcher(t.trim());
        if (!m.matches()) return null;
        int mes = Integer.parseInt(m.group(1));
        int ano = Integer.parseInt(m.group(2));
        if (ano < 100) ano += 2000;
        return mes >= 1 && mes <= 12 ? YearMonth.of(ano, mes).toString() : null;
    }

    /** Índice da coluna → mês, para as colunas de mês de um cabeçalho. */
    static Map<Integer, String> colunasDeMes(List<Object> cabecalho) {
        Map<Integer, String> meses = new LinkedHashMap<>();
        if (cabecalho == null) return meses;
        for (int i = 1; i < cabecalho.size(); i++) {
            String mes = mesDoCabecalho(cabecalho.get(i));
            if (mes != null && !meses.containsValue(mes)) meses.put(i, mes);
        }
        return meses;
    }

    /** Linhas da grade: "frota" e cada mês (yyyy-MM) → valor da célula. */
    static List<Linha> linhasEntregas(AbaBruta aba, int iCab, int maxLinhas) {
        List<List<Object>> brutas = aba.linhas();
        List<Object> cab = brutas.get(iCab);
        Integer iFrota = LeitorPlanilha.mapaCabecalho(ModeloPlanilha.ENTREGAS_DIARIO, cab).get("frota");
        Map<Integer, String> meses = colunasDeMes(cab);
        List<Linha> linhas = new ArrayList<>();
        if (iFrota == null || meses.isEmpty()) return linhas;
        for (int k = iCab + 1; k < brutas.size(); k++) {
            List<Object> l = brutas.get(k);
            if (l == null || linhas.size() >= maxLinhas)
                throw new RegraNegocioException("A aba \"" + aba.nome() + "\" passa do limite de " + maxLinhas
                        + " linhas por importação. Divida o arquivo.");
            Map<String, Object> valores = new HashMap<>();
            valores.put("frota", iFrota < l.size() ? l.get(iFrota) : null);
            meses.forEach((i, mes) -> valores.put(mes, i < l.size() ? l.get(i) : null));
            linhas.add(new Linha((Integer) l.get(0), valores, aba.nome()));
        }
        return linhas;
    }

    // ================================================================== análise

    /** Valida as linhas de um destino de frota (a prévia não grava nada). */
    Lote analisar(ModeloPlanilha destino, List<Linha> linhas, Contexto ctx) {
        Analise a = new Analise(destino, linhas, ctx);
        switch (destino) {
            case ORDENS_SERVICO -> a.ordens();
            case DIARIO_BORDO -> a.diario();
            case REVISOES -> a.revisoes();
            case ENTREGAS_DIARIO -> a.entregas();
            default -> throw new IllegalArgumentException(destino.name());
        }
        a.erros.sort(Comparator.comparing((ErroLinha e) -> e.aba() == null ? "" : e.aba()).thenComparingInt(ErroLinha::linha));
        if (a.neutralizados[0] > 0)
            a.avisos.add(a.neutralizados[0] + " valor(es) de texto começavam com =, +, - ou @ e tiveram esses caracteres removidos (proteção contra fórmulas maliciosas).");
        return new Lote(destino, a.linhasValidas(), a.erros, a.pendentes, a.avisos, a.contagem);
    }

    /** Frota conhecida na análise: cadastrada (id) ou criada no mesmo envio (sem id). */
    private record FrotaConhecida(Long id, String numero, TipoVeiculo tipo, Veiculo cadastro) {}

    /**
     * Veículos achados na hora de gravar, já dentro da transação (inclui os criados pela aba de veículos do mesmo
     * envio, que grava antes).
     */
    private final class Gravacao {
        private Map<String, Veiculo> porChave;

        Veiculo veiculo(String chave) {
            if (porChave == null) {
                porChave = new HashMap<>();
                for (Veiculo v : veiculoRepo.findAll()) porChave.putIfAbsent(chaveFrota(v.getFrotaNumero()), v);
            }
            Veiculo v = porChave.get(chave);
            if (v == null) throw new RegraNegocioException("frota " + chave + " não encontrada no cadastro");
            return v;
        }
    }

    private final class Analise {
        final ModeloPlanilha destino;
        final List<Linha> linhas;
        final Contexto ctx;
        final List<ErroLinha> erros = new ArrayList<>();
        final List<Pendente> pendentes = new ArrayList<>();
        final List<String> avisos = new ArrayList<>();
        final Contagem contagem = new Contagem();
        final int[] neutralizados = {0};
        final Map<String, FrotaConhecida> frotas = new HashMap<>();
        final Gravacao gravacao = new Gravacao();
        /** linhas sem nenhum dado (fórmulas de apoio no fim da aba): não contam como lidas */
        int vazias;

        Analise(ModeloPlanilha destino, List<Linha> linhas, Contexto ctx) {
            this.destino = destino;
            this.linhas = linhas;
            this.ctx = ctx;
            for (Veiculo v : veiculoRepo.findAll())
                frotas.putIfAbsent(chaveFrota(v.getFrotaNumero()), new FrotaConhecida(v.getId(), v.getFrotaNumero(), v.getTipo(), v));
            if (ctx != null)
                ctx.frotasNovas.forEach((chave, tipo) -> frotas.putIfAbsent(chave, new FrotaConhecida(null, chave, tipo, null)));
        }

        List<Linha> linhasValidas() {
            if (vazias == 0) return linhas;
            return linhas.stream().filter(l -> !semDados(l)).toList();
        }

        boolean semDados(Linha l) {
            for (Object v : l.valores().values()) if (PlanilhaUtil.texto(v) != null) return false;
            return true;
        }

        /** Frota da linha, ou erro. */
        FrotaConhecida frota(Leitura c, String bruto, String rotulo) {
            if (bruto == null) { c.erro("informe a frota"); return null; }
            FrotaConhecida f = frotas.get(chaveFrota(bruto));
            if (f == null) c.erro(rotulo + " \"" + bruto + "\" não está cadastrada em Frota (cadastre o veículo/máquina ou importe a aba de veículos junto)");
            return f;
        }

        // ------------------------------------------------------------ ordens de serviço

        void ordens() {
            Map<Integer, OrdemServico> existentes = new HashMap<>();
            for (OrdemServico o : osRepo.findAll()) existentes.put(o.getNumero(), o);
            Map<Integer, String> vistos = new HashMap<>();
            Map<Integer, String[]> primeira = new HashMap<>(); // nº → {aba, chave da descrição}
            Map<String, Integer> conflitos = new LinkedHashMap<>(); // "aba A" e "aba B" → OS com o mesmo nº e outro serviço
            int concluidasSemData = 0, conclusaoAntes = 0;
            for (Linha l : linhas) {
                if (semDados(l)) { vazias++; continue; }
                Leitura c = new Leitura(l);
                Integer numero = c.inteiro("numero", "Nº da OS");
                LocalDate abertura = c.data("dataAbertura", "Data de abertura");
                String descricao = c.texto("descricao", 255, true);
                String solicitante = c.texto("solicitante", 120, true);
                String frotaTxt = c.texto("frota", 120, false);
                String statusTxt = c.texto("status", 40, false);
                Integer prioridade = prioridade(c.texto("prioridade", 40, false));
                LocalDate conclusao = c.data("dataConclusao", "Data de conclusão");
                String tipoTxt = c.texto("tipo", 40, false);
                String obs = c.texto("observacoes", 255, true);
                if (numero == null && c.ok()) c.erro("informe o nº da OS");
                if (numero != null && numero <= 0) c.erro("Nº da OS inválido: " + numero);
                if (abertura == null && c.ok()) c.erro("informe a data de abertura");
                if (descricao == null && c.ok()) c.erro("informe a descrição do serviço");
                OrdemServico.Status status = statusOs(c, statusTxt, conclusao);
                FrotaConhecida f = c.ok() ? frota(c, frotaTxt, "Frota") : null;
                if (!c.ok()) { erros.addAll(c.erros); continue; }

                String antes = vistos.putIfAbsent(numero, onde(l));
                String[] p = primeira.putIfAbsent(numero, new String[]{l.aba(), ImportacaoPlanilhaService.chaveDescricao(descricao)});
                if (p != null && !Objects.equals(p[0], l.aba()) && !p[1].equals(ImportacaoPlanilhaService.chaveDescricao(descricao)))
                    conflitos.merge("\"" + p[0] + "\" e \"" + l.aba() + "\"", 1, Integer::sum);
                if (antes != null) {
                    erros.add(new ErroLinha(l.numero(), "OS nº " + numero + " repetida no arquivo (já aparece " + antes + ")", l.aba()));
                    continue;
                }
                boolean encerrada = status == OrdemServico.Status.CONCLUIDA || status == OrdemServico.Status.CANCELADA;
                if (!encerrada) conclusao = null;
                else if (conclusao == null) { conclusao = abertura; concluidasSemData++; }
                else if (conclusao.isBefore(abertura)) { conclusao = abertura; conclusaoAntes++; }
                OrdemServico.Tipo tipo = tipoTxt != null && PlanilhaUtil.normalizar(tipoTxt).startsWith("prevent")
                        ? OrdemServico.Tipo.PREVENTIVA : OrdemServico.Tipo.CORRETIVA;

                OrdemServico existente = existentes.get(numero);
                if (existente != null) {
                    if (!ImportacaoPlanilhaService.chaveDescricao(existente.getDescricao())
                            .equals(ImportacaoPlanilhaService.chaveDescricao(descricao))) {
                        erros.add(new ErroLinha(l.numero(), "a OS nº " + numero + " já existe no sistema com outro serviço (\""
                                + resumo(existente.getDescricao()) + "\"); a linha não foi importada", l.aba()));
                        continue;
                    }
                    boolean fechar = existente.isAberta() && encerrada;
                    boolean completarPrio = existente.getPrioridade() == null && prioridade != null;
                    boolean completarObs = vazio(existente.getObservacoes()) && obs != null;
                    if (!fechar && !completarPrio && !completarObs) { contagem.semAlteracao++; continue; }
                    final Long id = existente.getId();
                    final OrdemServico.Status st = status;
                    final LocalDate fim = conclusao;
                    pendentes.add(new Pendente(l.numero(), l.aba(), Tipo.COMPLEMENTADO, () -> {
                        OrdemServico o = osRepo.findById(id).orElseThrow(() -> new RegraNegocioException("OS nº " + numero + " não existe mais"));
                        if (fechar) { o.setStatus(st); o.setDataConclusao(fim); }
                        if (completarPrio) o.setPrioridade(prioridade);
                        if (completarObs) o.setObservacoes(obs);
                    }));
                    continue;
                }
                final String chave = chaveFrota(frotaTxt);
                final OrdemServico.Status st = status;
                final LocalDate fim = conclusao;
                final String quem = solicitante != null ? solicitante : "Não informado";
                pendentes.add(new Pendente(l.numero(), l.aba(), Tipo.CRIADO, () -> {
                    OrdemServico o = new OrdemServico();
                    o.setNumero(numero);
                    o.setDataAbertura(abertura);
                    o.setSolicitante(quem);
                    o.setDescricao(descricao);
                    o.setVeiculo(gravacao.veiculo(chave));
                    o.setTipo(tipo);
                    o.setStatus(st);
                    o.setPrioridade(prioridade);
                    o.setDataConclusao(fim);
                    o.setObservacoes(obs);
                    o.recalcularCustoPecas(BigDecimal.ZERO);
                    osRepo.save(o);
                }));
            }
            conflitos.forEach((abas, n) -> avisos.add(0, "As abas " + abas + " usam os mesmos números de OS para serviços "
                    + "diferentes (" + n + " caso(s)): parecem controles separados. Deixe só uma delas na importação "
                    + "(marque a outra como Ignorar)."));
            if (concluidasSemData > 0)
                avisos.add(concluidasSemData + " OS concluída(s)/cancelada(s) sem data de conclusão: foi usada a data de abertura.");
            if (conclusaoAntes > 0)
                avisos.add(conclusaoAntes + " OS com conclusão anterior à abertura: foi usada a data de abertura como conclusão.");
            if (contagem.semAlteracao > 0)
                avisos.add(contagem.semAlteracao + " OS já cadastrada(s) sem nada a atualizar.");
        }

        OrdemServico.Status statusOs(Leitura c, String txt, LocalDate conclusao) {
            if (txt == null) return conclusao != null ? OrdemServico.Status.CONCLUIDA : OrdemServico.Status.PENDENTE;
            String t = PlanilhaUtil.normalizar(txt);
            if (t.startsWith("final") || t.startsWith("conclu") || t.startsWith("fechad") || t.startsWith("encerr")
                    || t.equals("ok") || t.startsWith("realizad") || t.startsWith("resolvid"))
                return OrdemServico.Status.CONCLUIDA;
            if (t.startsWith("pend") || t.startsWith("abert") || t.startsWith("aguard") || t.equals("novo") || t.equals("nova"))
                return OrdemServico.Status.PENDENTE;
            if (t.startsWith("emandamento") || t.startsWith("andamento") || t.startsWith("emexecucao") || t.startsWith("execu"))
                return OrdemServico.Status.EM_ANDAMENTO;
            if (t.startsWith("recus") || t.startsWith("cancel") || t.startsWith("negad") || t.startsWith("reprov"))
                return OrdemServico.Status.CANCELADA;
            c.erro("Status inválido: \"" + txt + "\" (use Pendente, Em andamento, Finalizado ou Cancelada)");
            return null;
        }

        // ------------------------------------------------------------ diário de bordo

        void diario() {
            Set<String> lancados = new HashSet<>();
            Set<String> consolidados = new HashSet<>();
            Map<Long, LocalDate> ultimoNoSistema = new HashMap<>();
            for (Object[] r : diarioRepo.chavesImportacao()) {
                Long vid = (Long) r[0];
                LocalDate data = (LocalDate) r[1];
                lancados.add(chaveDiario(vid, null, data, (Double) r[2]));
                if ("CONSOLIDADO".equals(r[3])) consolidados.add(vid + "|" + YearMonth.from(data));
                ultimoNoSistema.merge(vid, data, (a, b) -> a.isAfter(b) ? a : b);
            }
            /* o km/horímetro atual da frota passa a ser o do lançamento MAIS RECENTE do arquivo (não o maior: planilhas
               antigas trocam de escala ou têm um dígito a mais), se ele for mais novo que o último lançamento do sistema */
            record Novo(Linha l, String chaveF, Long veiculoId, LocalDate data, String motorista, double saida, Double retorno,
                        double litros, BigDecimal valor, String destino, String obs) {
                double medidor() { return retorno != null ? retorno : saida; }
            }
            List<Novo> novos = new ArrayList<>();
            LocalDate hoje = LocalDate.now(FUSO);
            Set<String> doArquivo = new HashSet<>();
            int jaLancados = 0, mesConsolidado = 0;
            for (Linha l : linhas) {
                if (semDados(l)) { vazias++; continue; }
                Leitura c = new Leitura(l);
                LocalDate data = c.data("data", "Data");
                String frotaTxt = c.texto("frota", 40, false);
                String motorista = c.texto("motorista", 120, true);
                Double saida = c.decimal("medidorSaida", "KM/horímetro inicial");
                Double retorno = c.decimal("medidorRetorno", "KM/horímetro final");
                Double litros = c.decimal("litros", "Litros");
                BigDecimal valor = c.dinheiro("valor", "Valor");
                String destinoTxt = c.texto("destino", 255, true);
                String obs = c.texto("observacoes", 255, true);
                if (data == null && c.ok()) c.erro("informe a data");
                if (data != null && data.isAfter(hoje)) c.erro("Data " + data.format(PlanilhaUtil.DATA_BR) + " está no futuro");
                FrotaConhecida f = c.ok() ? frota(c, frotaTxt, "Frota") : null;
                if (c.ok() && saida == null) c.erro("informe o km/horímetro inicial");
                if (c.ok() && retorno != null) {
                    double rodado = retorno - saida;
                    String un = f.tipo().getUnidade();
                    double limite = f.tipo() == TipoVeiculo.VEICULO ? LIMITE_KM : LIMITE_HORAS;
                    if (rodado < 0)
                        c.erro(String.format(Locale.ROOT, "km/horímetro final (%s) menor que o inicial (%s)", num(retorno), num(saida)));
                    else if (rodado > limite)
                        c.erro(String.format(Locale.ROOT, "jornada de %s %s em um único lançamento (máx. %.0f %s): confira os valores",
                                num(rodado), un, limite, un));
                }
                if (!c.ok()) { erros.addAll(c.erros); continue; }

                String chave = chaveDiario(f.id(), f.numero(), data, saida);
                if (!doArquivo.add(chave)) { contagem.consolidadas++; continue; }
                if (f.id() != null && lancados.contains(chave)) { jaLancados++; contagem.ignoradas++; continue; }
                if (f.id() != null && consolidados.contains(f.id() + "|" + YearMonth.from(data))) {
                    mesConsolidado++;
                    contagem.ignoradas++;
                    continue;
                }
                novos.add(new Novo(l, chaveFrota(frotaTxt), f.id(), data, motorista, saida, retorno,
                        litros != null ? litros : 0d, valor != null ? valor : BigDecimal.ZERO, destinoTxt, obs));
            }
            Map<String, Novo> maisRecente = new HashMap<>();
            for (Novo n : novos)
                maisRecente.merge(n.chaveF(), n, (a, b) -> b.data().isAfter(a.data())
                        || (b.data().equals(a.data()) && b.medidor() > a.medidor()) ? b : a);
            for (Novo n : novos) {
                LocalDate ultimo = n.veiculoId() == null ? null : ultimoNoSistema.get(n.veiculoId());
                boolean atualizaMedidor = maisRecente.get(n.chaveF()) == n && (ultimo == null || !n.data().isBefore(ultimo));
                pendentes.add(new Pendente(n.l().numero(), n.l().aba(), Tipo.CRIADO, () -> {
                    Veiculo v = gravacao.veiculo(n.chaveF());
                    DiarioBordo d = new DiarioBordo();
                    d.setData(n.data());
                    d.setVeiculo(v);
                    d.setMotoristaNome(n.motorista());
                    d.setMedidorSaida(n.saida());
                    d.setMedidorRetorno(n.retorno());
                    d.setLitros(n.litros());
                    d.setValorCombustivel(n.valor());
                    d.setDestino(n.destino());
                    d.setObservacoes(n.obs());
                    diarioRepo.save(d);
                    if (atualizaMedidor) v.setMedidorAtual(n.medidor());
                }));
            }
            if (jaLancados > 0) avisos.add(jaLancados + " lançamento(s) já estavam no sistema (mesma frota, data e km/horímetro inicial) e foram pulados.");
            if (mesConsolidado > 0)
                avisos.add(mesConsolidado + " lançamento(s) de meses que já têm o resumo mensal consolidado no sistema foram pulados, para o consumo não contar duas vezes.");
            if (contagem.consolidadas > 0)
                avisos.add(contagem.consolidadas + " linha(s) repetida(s) no arquivo (mesma frota, data e km/horímetro inicial) contaram uma vez só.");
        }

        String chaveDiario(Long id, String numero, LocalDate data, Double saida) {
            String frota = id != null ? "#" + id : "n" + numero;
            return frota + "|" + data + "|" + (saida == null ? "" : BigDecimal.valueOf(saida).setScale(2, RoundingMode.HALF_UP).toPlainString());
        }

        // ------------------------------------------------------------ revisões

        void revisoes() {
            Map<String, String> vistos = new HashMap<>();
            for (Linha l : linhas) {
                if (semDados(l)) { vazias++; continue; }
                Leitura c = new Leitura(l);
                String frotaTxt = c.texto("frota", 40, false);
                LocalDate data = c.data("dataUltimaRevisao", "Data da última revisão");
                Double medidorRev = c.decimal("medidorUltimaRevisao", "Km/horímetro da última revisão");
                Double atual = c.decimal("medidorAtual", "Km/horímetro atual");
                Double intervalo = c.decimal("intervalo", "Intervalo de revisão");
                Double dias = c.decimal("validadeDias", "Validade (dias)");
                if (data != null && data.isAfter(LocalDate.now(FUSO))) c.erro("Data da última revisão está no futuro");
                FrotaConhecida f = c.ok() ? frota(c, frotaTxt, "Frota") : null;
                if (!c.ok()) { erros.addAll(c.erros); continue; }
                String antes = vistos.putIfAbsent(chaveFrota(frotaTxt), onde(l));
                if (antes != null) { contagem.consolidadas++; continue; }

                Veiculo cad = f.cadastro();
                boolean revisao = data != null && (cad == null || cad.getDataUltimaRevisao() == null || data.isAfter(cad.getDataUltimaRevisao()));
                Double atualDb = cad == null ? null : cad.getMedidorAtual();
                boolean medidor = atual != null && atual > 0 && (atualDb == null || atual > atualDb);
                if (!revisao && !medidor) { contagem.semAlteracao++; continue; }
                final String chave = chaveFrota(frotaTxt);
                final Integer novoIntervalo = intervalo != null && intervalo >= 1 ? (int) Math.round(intervalo) : null;
                final Integer meses = dias != null && dias >= 15 ? Math.max(1, (int) Math.round(dias / 30d)) : null;
                pendentes.add(new Pendente(l.numero(), l.aba(), cad == null ? Tipo.COMPLEMENTADO : Tipo.ATUALIZADO, () -> {
                    Veiculo v = gravacao.veiculo(chave);
                    if (revisao && (v.getDataUltimaRevisao() == null || data.isAfter(v.getDataUltimaRevisao()))) {
                        v.setDataUltimaRevisao(data);
                        v.setMedidorUltimaRevisao(medidorRev);
                        if (novoIntervalo != null) v.setIntervaloRevisao(novoIntervalo);
                        if (meses != null) v.setValidadeRevisaoMeses(meses);
                    }
                    if (medidor && (v.getMedidorAtual() == null || atual > v.getMedidorAtual())) v.setMedidorAtual(atual);
                }));
            }
            if (contagem.semAlteracao > 0)
                avisos.add(contagem.semAlteracao + " frota(s) sem revisão mais nova nem km/horímetro maior que o do sistema.");
            if (contagem.consolidadas > 0)
                avisos.add(contagem.consolidadas + " linha(s) repetida(s) da mesma frota: valeu a primeira.");
        }

        // ------------------------------------------------------------ entregas do diário

        void entregas() {
            Map<String, Boolean> marcas = new HashMap<>();
            for (Object[] r : entregaRepo.marcacoesImportacao()) marcas.put(r[0] + "|" + r[1], (Boolean) r[2]);
            String mesAtual = YearMonth.now(FUSO).toString();
            Set<String> vistos = new HashSet<>();
            int futuros = 0;
            for (Linha l : linhas) {
                if (semDados(l)) { vazias++; continue; }
                Leitura c = new Leitura(l);
                String frotaTxt = c.texto("frota", 40, false);
                Map<String, Boolean> doMes = new TreeMap<>();
                for (var e : l.valores().entrySet()) {
                    if (e.getKey().equals("frota")) continue;
                    String t = PlanilhaUtil.texto(e.getValue());
                    if (t == null) continue;
                    Boolean entregue = entregue(t);
                    if (entregue == null) { c.erro(e.getKey() + ": \"" + t + "\" (use Entregue ou Não entregue)"); continue; }
                    doMes.put(e.getKey(), entregue);
                }
                if (doMes.isEmpty() && c.ok()) { vazias++; continue; } // frota sem nenhuma marcação
                FrotaConhecida f = c.ok() ? frota(c, frotaTxt, "Frota") : null;
                if (!c.ok()) { erros.addAll(c.erros); continue; }
                final String chaveF = chaveFrota(frotaTxt);
                for (var e : doMes.entrySet()) {
                    String mes = e.getKey();
                    boolean entregue = e.getValue();
                    if (mes.compareTo(mesAtual) > 0) { futuros++; continue; }
                    if (!vistos.add(chaveF + "|" + mes)) { contagem.consolidadas++; continue; }
                    Boolean atual = f.id() == null ? null : marcas.get(f.id() + "|" + mes);
                    if (atual != null && (atual || !entregue)) { contagem.semAlteracao++; continue; }
                    pendentes.add(new Pendente(l.numero(), l.aba(), atual == null ? Tipo.CRIADO : Tipo.ATUALIZADO, () -> {
                        Veiculo v = gravacao.veiculo(chaveF);
                        DiarioEntrega m = (v.getId() == null ? Optional.<DiarioEntrega>empty()
                                : entregaRepo.findByVeiculoIdAndMes(v.getId(), mes)).orElseGet(() -> {
                            DiarioEntrega n = new DiarioEntrega();
                            n.setVeiculo(v);
                            n.setMes(mes);
                            return n;
                        });
                        if (m.getEntregue() == null || !m.getEntregue()) m.setEntregue(entregue);
                        entregaRepo.save(m);
                    }));
                }
            }
            if (contagem.semAlteracao > 0)
                avisos.add(contagem.semAlteracao + " marcação(ões) de mês já estavam no sistema; \"Entregue\" nunca volta para \"Não entregue\".");
            if (futuros > 0) avisos.add(futuros + " marcação(ões) de meses futuros foram ignoradas.");
        }

        // ------------------------------------------------------------ leitura de uma linha

        String onde(Linha l) {
            return (l.aba() != null ? "na aba \"" + l.aba() + "\", " : "na ") + "linha " + l.numero();
        }

        /** Lê os campos de uma linha acumulando os erros. */
        final class Leitura {
            final Linha linha;
            final List<ErroLinha> erros = new ArrayList<>();

            Leitura(Linha linha) { this.linha = linha; }

            boolean ok() { return erros.isEmpty(); }
            void erro(String msg) { erros.add(new ErroLinha(linha.numero(), msg, linha.aba())); }

            private Object bruto(String campo, String rotulo) {
                Object v = linha.get(campo);
                if (v instanceof LeitorPlanilha.ErroCelula) {
                    erro(rotulo + ": a célula tem fórmula com erro (#N/D, #VALOR!...) ou sem valor calculado");
                    return null;
                }
                return v;
            }

            /** Texto aparado; acima do limite é cortado ({@code cortar}) ou vira erro. */
            String texto(String campo, int max, boolean cortar) {
                String s = PlanilhaUtil.texto(bruto(campo, campo));
                if (s == null) return null;
                if (PlanilhaUtil.pareceFormula(s)) {
                    neutralizados[0]++;
                    s = PlanilhaUtil.neutralizarImportacao(s);
                    if (s == null) return null;
                }
                if (s.length() > max) {
                    if (cortar) return s.substring(0, max).trim();
                    erro(campo + " passa de " + max + " caracteres");
                }
                return s;
            }

            Integer inteiro(String campo, String rotulo) {
                Object v = bruto(campo, rotulo);
                if (PlanilhaUtil.texto(v) == null) return null;
                try {
                    return PlanilhaUtil.inteiro(v);
                } catch (IllegalArgumentException e) {
                    erro(rotulo + " inválido: \"" + PlanilhaUtil.texto(v) + "\"");
                    return null;
                }
            }

            Double decimal(String campo, String rotulo) {
                Object v = bruto(campo, rotulo);
                if (PlanilhaUtil.texto(v) == null) return null;
                try {
                    BigDecimal n = PlanilhaUtil.numero(v);
                    if (n.signum() < 0) { erro(rotulo + " não pode ser negativo: " + n.toPlainString()); return null; }
                    if (n.compareTo(new BigDecimal("99999999")) > 0) { erro(rotulo + ": valor muito alto"); return null; }
                    return n.setScale(2, RoundingMode.HALF_UP).doubleValue();
                } catch (IllegalArgumentException e) {
                    erro(rotulo + " inválido: \"" + PlanilhaUtil.texto(v) + "\" (use número)");
                    return null;
                }
            }

            BigDecimal dinheiro(String campo, String rotulo) {
                Double d = decimal(campo, rotulo);
                return d == null ? null : BigDecimal.valueOf(d).setScale(2, RoundingMode.HALF_UP);
            }

            LocalDate data(String campo, String rotulo) {
                Object v = bruto(campo, rotulo);
                if (PlanilhaUtil.texto(v) == null) return null;
                try {
                    LocalDate d = PlanilhaUtil.data(v);
                    if (d.getYear() < 1990 || d.getYear() > 2100) throw new IllegalArgumentException();
                    return d;
                } catch (IllegalArgumentException e) {
                    erro(rotulo + " inválida: \"" + PlanilhaUtil.texto(v) + "\" (use dd/mm/aaaa)");
                    return null;
                }
            }
        }
    }

    // ================================================================== auxiliares

    /** "Prioridade 1", "1", "P2" → 1..3; "Alta/Média/Baixa" → 1/2/3; outros → sem prioridade. */
    static Integer prioridade(String txt) {
        if (txt == null) return null;
        String t = PlanilhaUtil.normalizar(txt);
        String d = t.replaceAll("\\D", "");
        if (d.length() == 1 && d.charAt(0) >= '1' && d.charAt(0) <= '3') return d.charAt(0) - '0';
        if (t.startsWith("alta") || t.startsWith("urgent")) return 1;
        if (t.startsWith("media")) return 2;
        if (t.startsWith("baixa")) return 3;
        return null;
    }

    /** "Entregue", "Sim", "X", "OK" → true; "Não entregue", "Não", "Pendente" → false; outro → null. */
    static Boolean entregue(String txt) {
        String t = PlanilhaUtil.normalizar(txt);
        if (t.startsWith("nao") || t.startsWith("pend") || t.equals("n") || t.equals("falta")) return false;
        if (t.startsWith("entreg") || t.equals("sim") || t.equals("s") || t.equals("x") || t.equals("ok")) return true;
        return null;
    }

    private static boolean vazio(String s) { return s == null || s.isBlank(); }

    private static String resumo(String s) { return s.length() > 60 ? s.substring(0, 57) + "..." : s; }

    private static String num(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : BigDecimal.valueOf(d).setScale(1, RoundingMode.HALF_UP).toPlainString();
    }
}
