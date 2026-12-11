package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.FrotaDTO.DiarioMensal;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioMensalLinha;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioMensalRequest;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioRequest;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioResponse;
import br.com.transjobes.epi.dto.FrotaDTO.ResultadoDiarioMensal;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.frota.DiarioBordo;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static br.com.transjobes.epi.service.frota.VeiculoService.vazio;

/**
 * Saídas e retornos de veículos/máquinas (diário de bordo + abastecimento).
 * - retorno >= saída; jornada máxima de 2.000 km ou 24 h por lançamento;
 * - o retorno atualiza o hodômetro/horímetro do veículo;
 * - lançar um diário marca o mês como "Entregue" na grade de controle;
 * - o lançamento mensal grava a grade inteira de um mês (modelo Trans Jobes) de uma vez: tudo ou nada.
 */
@Service
@RequiredArgsConstructor
public class DiarioBordoService {

    static final String CONSOLIDADO = "CONSOLIDADO";
    private static final Clock RELOGIO = Clock.system(ZoneId.of("America/Sao_Paulo"));

    private final DiarioBordoRepository repo;
    private final VeiculoService veiculoService;
    private final FuncionarioRepository funcionarioRepo;

    @Transactional(readOnly = true)
    public List<DiarioResponse> listar(LocalDate inicio, LocalDate fim, Long veiculoId, TipoVeiculo tipo, Boolean emUso) {
        return buscar(inicio, fim, veiculoId, tipo).stream()
                .filter(d -> emUso == null || (d.getMedidorRetorno() == null) == emUso)
                .map(DiarioResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public List<DiarioBordo> buscar(LocalDate inicio, LocalDate fim, Long veiculoId, TipoVeiculo tipo) {
        return repo.buscar(inicio, fim, veiculoId).stream()
                .filter(d -> tipo == null || d.getVeiculo().getTipo() == tipo).toList();
    }

    @Transactional
    public DiarioResponse criar(DiarioRequest req) {
        DiarioBordo d = new DiarioBordo();
        aplicar(d, req);
        return DiarioResponse.of(repo.save(d));
    }

    @Transactional
    public DiarioResponse atualizar(Long id, DiarioRequest req) {
        DiarioBordo d = obter(id);
        aplicar(d, req);
        return DiarioResponse.of(d);
    }

    @Transactional
    public void excluir(Long id) {
        repo.delete(obter(id));
    }

    // ---------------------------------------------------------------- lançamento mensal

    /** A grade de um mês: cabeçalho da frota, motorista mais frequente e os lançamentos diários. */
    @Transactional(readOnly = true)
    public DiarioMensal mensal(Long veiculoId, String mes) {
        return montarMensal(veiculoService.obter(veiculoId), competencia(mes));
    }

    /**
     * Grava a grade mensal de uma vez. Valida todas as linhas antes de gravar: se alguma tiver erro,
     * nada é salvo e a resposta (422) traz o erro de cada linha em {@code campos} ("linha-N").
     * Linhas com id e sem conteúdo excluem o lançamento; lançamentos não enviados ficam como estão.
     */
    @Transactional
    public ResultadoDiarioMensal salvarMensal(DiarioMensalRequest req) {
        YearMonth ym = competencia(req.mes());
        LocalDate hoje = LocalDate.now(RELOGIO);
        if (ym.isAfter(YearMonth.from(hoje)))
            throw new RegraNegocioException("Não é possível lançar o diário de um mês futuro");

        Veiculo v = veiculoService.obter(req.veiculoId());
        Funcionario func = req.funcionarioId() != null
                ? funcionarioRepo.findById(req.funcionarioId())
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Funcionário", req.funcionarioId()))
                : null;
        String motoristaNome = func != null ? func.getNome() : vazio(req.motoristaNome());

        Map<Long, DiarioBordo> existentes = repo.buscar(ym.atDay(1), ym.atEndOfMonth(), v.getId()).stream()
                .filter(d -> !CONSOLIDADO.equals(d.getOrigem()))
                .collect(Collectors.toMap(DiarioBordo::getId, Function.identity()));

        Map<String, String> erros = new LinkedHashMap<>();
        List<DiarioMensalLinha> linhas = req.linhas();
        for (int i = 0; i < linhas.size(); i++) {
            String erro = validarLinha(linhas.get(i), ym, hoje, v, existentes, motoristaNome != null);
            if (erro != null) erros.put("linha-" + i, "Dia " + linhas.get(i).dia() + ": " + erro);
        }
        boolean temNovas = linhas.stream().anyMatch(l -> l.id() == null && !l.semConteudo());
        if (temNovas && !v.getAtivo())
            erros.put("veiculo", "Frota " + v.getFrotaNumero() + " está inativa");
        if (!erros.isEmpty()) {
            String primeiro = erros.values().iterator().next();
            throw new RegraNegocioException(erros.size() == 1 ? primeiro
                    : "Confira " + erros.size() + " linhas. " + primeiro, erros);
        }

        int criados = 0, atualizados = 0, excluidos = 0;
        List<DiarioBordo> salvar = new ArrayList<>();
        for (DiarioMensalLinha l : linhas) {
            if (l.semConteudo()) {
                if (l.id() != null) { repo.delete(existentes.get(l.id())); excluidos++; }
                continue;
            }
            DiarioBordo d = l.id() != null ? existentes.get(l.id()) : new DiarioBordo();
            if (l.id() == null) criados++; else atualizados++;
            d.setData(ym.atDay(l.dia()));
            d.setVeiculo(v);
            if (motoristaNome != null) {
                d.setFuncionario(func);
                d.setMotoristaNome(motoristaNome);
            }
            d.setMedidorSaida(l.medidorSaida());
            d.setMedidorRetorno(l.medidorRetorno());
            d.setLitros(l.litros() != null ? l.litros() : 0d);
            d.setValorCombustivel(l.valorCombustivel() != null ? l.valorCombustivel() : BigDecimal.ZERO);
            d.setAssinatura(vazio(l.assinatura()));
            d.setDestino(vazio(l.descricao()));
            salvar.add(d);
            atualizarMedidor(v, l.medidorRetorno() != null ? l.medidorRetorno() : l.medidorSaida());
        }
        repo.saveAll(salvar);
        repo.flush();
        if (!salvar.isEmpty()) veiculoService.marcarDiario(v.getId(), ym.toString(), true);
        return new ResultadoDiarioMensal(criados, atualizados, excluidos, montarMensal(v, ym));
    }

    /** Erro da linha, ou null se estiver ok. */
    static String validarLinha(DiarioMensalLinha l, YearMonth ym, LocalDate hoje, Veiculo v,
                               Map<Long, DiarioBordo> existentes, boolean temMotorista) {
        if (l.id() != null && !existentes.containsKey(l.id()))
            return "lançamento não pertence a esta frota/mês";
        if (l.semConteudo()) return null;
        if (l.dia() > ym.lengthOfMonth())
            return "não existe em " + String.format("%02d/%d", ym.getMonthValue(), ym.getYear());
        if (ym.atDay(l.dia()).isAfter(hoje)) return "data futura";
        if (l.medidorSaida() == null) return "informe a saída (" + rotulo(v) + " inicial)";
        if (l.id() == null && !temMotorista) return "informe o motorista/operador no cabeçalho";
        return erroMedidor(v, l.medidorSaida(), l.medidorRetorno());
    }

    // ---------------------------------------------------------------- comuns

    private DiarioBordo obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Diário de bordo", id));
    }

    private void aplicar(DiarioBordo d, DiarioRequest r) {
        Veiculo v = veiculoService.obter(r.veiculoId());
        if (!v.getAtivo() && d.getId() == null)
            throw new RegraNegocioException("Frota " + v.getFrotaNumero() + " está inativa");

        var func = r.funcionarioId() != null
                ? funcionarioRepo.findById(r.funcionarioId())
                    .orElseThrow(() -> new RecursoNaoEncontradoException("Funcionário", r.funcionarioId()))
                : null;
        if (func == null && vazio(r.motoristaNome()) == null)
            throw new RegraNegocioException("Informe o motorista/operador");

        String erro = erroMedidor(v, r.medidorSaida(), r.medidorRetorno());
        if (erro != null) throw new RegraNegocioException(erro);

        d.setData(r.data());
        d.setVeiculo(v);
        d.setFuncionario(func);
        d.setMotoristaNome(func != null ? func.getNome() : vazio(r.motoristaNome()));
        d.setMedidorSaida(r.medidorSaida());
        d.setMedidorRetorno(r.medidorRetorno());
        d.setDestino(vazio(r.destino()));
        d.setLitros(r.litros() != null ? r.litros() : 0d);
        d.setValorCombustivel(r.valorCombustivel() != null ? r.valorCombustivel() : BigDecimal.ZERO);
        d.setObservacoes(vazio(r.observacoes()));
        if (r.assinatura() != null) d.setAssinatura(vazio(r.assinatura()));

        atualizarMedidor(v, r.medidorRetorno() != null ? r.medidorRetorno() : r.medidorSaida());
        veiculoService.marcarDiario(v.getId(), YearMonth.from(r.data()).toString(), true);
    }

    /** Retorno >= saída e jornada dentro do limite (2.000 km ou 24 h). Null se estiver ok. */
    static String erroMedidor(Veiculo v, Double saida, Double retorno) {
        if (saida == null || retorno == null) return null;
        double rodado = retorno - saida;
        String un = v.getTipo().getUnidade();
        if (rodado < 0)
            return "o " + rotulo(v) + " de chegada não pode ser menor que o de saída";
        double limite = v.getTipo() == TipoVeiculo.VEICULO ? 2_000 : 24;
        if (rodado > limite)
            return String.format("jornada de %.1f %s em um único lançamento. Confira os valores (máx. %.0f %s).",
                    rodado, un, limite, un);
        return null;
    }

    private static String rotulo(Veiculo v) {
        return v.getTipo().getUnidade().equals("km") ? "km" : "horímetro";
    }

    private static void atualizarMedidor(Veiculo v, double medidor) {
        if (v.getMedidorAtual() == null || medidor > v.getMedidorAtual()) v.setMedidorAtual(medidor);
    }

    private DiarioMensal montarMensal(Veiculo v, YearMonth ym) {
        List<DiarioBordo> doMes = repo.buscar(ym.atDay(1), ym.atEndOfMonth(), v.getId());
        List<DiarioBordo> diarios = doMes.stream()
                .filter(d -> !CONSOLIDADO.equals(d.getOrigem()))
                .sorted(Comparator.comparing(DiarioBordo::getData).thenComparing(DiarioBordo::getId))
                .toList();

        // motorista do cabeçalho: o mais frequente do mês (cadastrado ou só pelo nome)
        Map<String, List<DiarioBordo>> porMotorista = diarios.stream()
                .filter(d -> d.getFuncionario() != null || d.getMotoristaNome() != null)
                .collect(Collectors.groupingBy(d -> d.getFuncionario() != null
                        ? "f" + d.getFuncionario().getId() : "n" + d.getMotoristaNome(), LinkedHashMap::new, Collectors.toList()));
        DiarioBordo ref = porMotorista.values().stream()
                .max(Comparator.comparingInt(List::size)).map(l -> l.get(0)).orElse(null);

        Double anterior = repo.findFirstByVeiculoIdAndDataBeforeOrderByDataDescIdDesc(v.getId(), ym.atDay(1))
                .map(d -> d.getMedidorRetorno() != null ? d.getMedidorRetorno() : d.getMedidorSaida())
                .orElse(null);

        return new DiarioMensal(ym.toString(), v.getId(), v.getFrotaNumero(), v.getEquipamento(), v.getModelo(),
                v.getPlaca(), v.getTipo(), v.getTipo().getUnidade(),
                ref != null && ref.getFuncionario() != null ? ref.getFuncionario().getId() : null,
                ref == null ? null : ref.getFuncionario() != null ? ref.getFuncionario().getNome() : ref.getMotoristaNome(),
                anterior, diarios.stream().map(DiarioResponse::of).toList(), doMes.size() - diarios.size());
    }

    static YearMonth competencia(String mes) {
        try {
            return YearMonth.parse(mes);
        } catch (DateTimeParseException | NullPointerException ex) {
            throw new RegraNegocioException("Mês inválido: use o formato yyyy-MM");
        }
    }
}
