package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.DashboardDTO.ItemRanking;
import br.com.transjobes.epi.dto.FrotaDTO.Painel;
import br.com.transjobes.epi.dto.FrotaDTO.SerieFrota;
import br.com.transjobes.epi.dto.FrotaDTO.Trabalhado;
import br.com.transjobes.epi.model.frota.*;
import br.com.transjobes.epi.repository.frota.DiarioEntregaRepository;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

/** Indicadores de Frota & OS (painel "Transjobes – Indicadores de Frota & OS"). */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FrotaDashboardService {

    private final VeiculoRepository veiculoRepo;
    private final DiarioBordoService diarioService;
    private final OrdemServicoService osService;
    private final DiarioEntregaRepository entregaRepo;

    /** Fuso da operação: a virada do mês segue o horário de Brasília, não o UTC do servidor. */
    static final ZoneId FUSO = ZoneId.of("America/Sao_Paulo");

    /** Resultado do card "Diários de bordo" para um mês de referência. */
    record DiariosMes(YearMonth mes, long entregues, long naoEntregues, long semRegistro) {}

    /**
     * Mês de referência do card "Diários de bordo": sempre o mês ANTERIOR ao atual, porque o diário
     * físico entregue/cobrado em um mês é o da competência do mês anterior (em dezembro → novembro;
     * em janeiro → dezembro do ano anterior).
     */
    static YearMonth mesReferenciaDiarios(Clock relogio) {
        return YearMonth.now(relogio.withZone(FUSO)).minusMonths(1);
    }

    /**
     * Conta, no mês de referência, as frotas com diário entregue, não entregue e as frotas ATIVAS sem
     * marcação. Marcações de frotas desativadas depois continuam contando (a frota rodava naquele mês).
     *
     * @param veiculos frotas consideradas (já filtradas por tipo)
     * @param entregas marcações da grade (de qualquer mês; as de outros meses são ignoradas)
     */
    static DiariosMes diariosDoMes(YearMonth mes, Collection<Veiculo> veiculos, Collection<DiarioEntrega> entregas) {
        Set<Long> ids = veiculos.stream().map(Veiculo::getId).collect(Collectors.toSet());
        String chave = mes.toString(); // yyyy-MM, o mesmo formato gravado na coluna diario_entrega.mes
        var doMes = entregas.stream()
                .filter(e -> chave.equals(e.getMes()) && e.getEntregue() != null && ids.contains(e.getVeiculo().getId()))
                .collect(Collectors.toMap(e -> e.getVeiculo().getId(), DiarioEntrega::getEntregue, (a, b) -> b));
        long entregues = doMes.values().stream().filter(Boolean::booleanValue).count();
        long semRegistro = veiculos.stream()
                .filter(v -> Boolean.TRUE.equals(v.getAtivo()) && !doMes.containsKey(v.getId())).count();
        return new DiariosMes(mes, entregues, doMes.size() - entregues, semRegistro);
    }

    public Painel painel(LocalDate inicio, LocalDate fim, TipoVeiculo tipo) {
        LocalDate f = fim != null ? fim : LocalDate.now();
        LocalDate i = inicio != null ? inicio : f.minusMonths(11).withDayOfMonth(1);

        var veiculos = veiculoRepo.findAll().stream().filter(v -> tipo == null || v.getTipo() == tipo).toList();
        var ativos = veiculos.stream().filter(Veiculo::getAtivo).toList();
        Set<Long> ids = veiculos.stream().map(Veiculo::getId).collect(Collectors.toSet());

        var diarios = diarioService.buscar(i, f, null, tipo);
        var todasOs = osService.buscar(null, null).stream().filter(o -> ids.contains(o.getVeiculo().getId())).toList();
        var osPeriodo = todasOs.stream()
                .filter(o -> !o.getDataAbertura().isBefore(i) && !o.getDataAbertura().isAfter(f)).toList();

        // card "Diários de bordo": sempre o mês anterior ao atual, independente do período filtrado
        YearMonth referencia = mesReferenciaDiarios(Clock.systemUTC());
        var diariosMes = diariosDoMes(referencia, veiculos, entregaRepo.findByMes(referencia.toString()));

        // série mensal
        List<SerieFrota> serie = new ArrayList<>();
        for (YearMonth ym = YearMonth.from(i); !ym.isAfter(YearMonth.from(f)); ym = ym.plusMonths(1)) {
            final YearMonth m = ym;
            var dm = diarios.stream().filter(d -> YearMonth.from(d.getData()).equals(m)).toList();
            var om = osPeriodo.stream().filter(o -> YearMonth.from(o.getDataAbertura()).equals(m)).toList();
            serie.add(new SerieFrota(m.toString(), rodado(dm, TipoVeiculo.VEICULO), rodado(dm, TipoVeiculo.MAQUINA),
                    dm.stream().mapToDouble(DiarioBordo::getLitros).sum(), combustivel(dm),
                    om.stream().map(OrdemServico::getCustoTotal).reduce(BigDecimal.ZERO, BigDecimal::add)));
        }

        // km/horas trabalhados por equipamento
        var trabalhados = diarios.stream().collect(Collectors.groupingBy(DiarioBordo::getVeiculo)).entrySet().stream()
                .map(en -> {
                    Veiculo v = en.getKey();
                    var l = en.getValue();
                    double rod = l.stream().map(DiarioBordo::getRodado).filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum();
                    double lts = l.stream().mapToDouble(DiarioBordo::getLitros).sum();
                    Double consumo = lts > 0 ? rod / lts : null; // km/L ou h/L
                    return new Trabalhado(v.getId(), v.getFrotaNumero(), v.getEquipamento(), v.getTipo().getUnidade(),
                            rod, lts, combustivel(l), consumo, l.stream().map(DiarioBordo::getData).distinct().count());
                })
                .sorted(Comparator.comparing(Trabalhado::rodado).reversed())
                .toList();

        var revisoes = Arrays.stream(StatusRevisao.values())
                .map(s -> new ItemRanking(null, s.name(), ativos.stream().filter(v -> v.getStatusRevisao() == s).count(), null))
                .toList();
        var osStatus = Arrays.stream(OrdemServico.Status.values())
                .map(s -> new ItemRanking(null, s.name(), todasOs.stream().filter(o -> o.getStatus() == s).count(),
                        todasOs.stream().filter(o -> o.getStatus() == s).map(OrdemServico::getCustoTotal)
                                .reduce(BigDecimal.ZERO, BigDecimal::add)))
                .toList();

        return new Painel(
                ativos.size(),
                todasOs.stream().filter(OrdemServico::isAberta).count(),
                ativos.stream().filter(v -> v.getStatusRevisao() == StatusRevisao.EM_ATENCAO).count(),
                ativos.stream().filter(v -> v.getStatusRevisao() == StatusRevisao.VENCIDO).count(),
                rodado(diarios, TipoVeiculo.VEICULO),
                rodado(diarios, TipoVeiculo.MAQUINA),
                combustivel(diarios),
                osPeriodo.stream().map(OrdemServico::getCustoTotal).reduce(BigDecimal.ZERO, BigDecimal::add),
                diarioService.buscar(null, null, null, tipo).stream().filter(d -> d.getMedidorRetorno() == null).count(),
                diariosMes.mes().toString(),
                diariosMes.entregues(),
                diariosMes.naoEntregues(),
                diariosMes.semRegistro(),
                serie, trabalhados, revisoes, osStatus);
    }

    private static double rodado(List<DiarioBordo> l, TipoVeiculo t) {
        return l.stream().filter(d -> d.getVeiculo().getTipo() == t).map(DiarioBordo::getRodado)
                .filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum();
    }

    private static BigDecimal combustivel(List<DiarioBordo> l) {
        return l.stream().map(DiarioBordo::getValorCombustivel).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
