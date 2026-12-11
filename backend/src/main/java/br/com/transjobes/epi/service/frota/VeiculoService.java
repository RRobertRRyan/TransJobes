package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.FrotaDTO.RevisaoRequest;
import br.com.transjobes.epi.dto.FrotaDTO.VeiculoRequest;
import br.com.transjobes.epi.dto.FrotaDTO.VeiculoResponse;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.frota.*;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import br.com.transjobes.epi.repository.frota.DiarioEntregaRepository;
import br.com.transjobes.epi.repository.frota.OrdemServicoRepository;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class VeiculoService {

    private final VeiculoRepository repo;
    private final DiarioEntregaRepository entregaRepo;
    private final DiarioBordoRepository diarioRepo;
    private final OrdemServicoRepository osRepo;

    @Transactional(readOnly = true)
    public List<VeiculoResponse> listar(String busca, TipoVeiculo tipo, Boolean ativo, StatusRevisao revisao) {
        String b = busca == null ? null : busca.trim().toLowerCase();
        // grade de entrega dos diários: últimos 12 meses
        YearMonth fim = YearMonth.now();
        Map<Long, Map<String, Boolean>> grade = entregaRepo
                .findByMesBetween(fim.minusMonths(11).toString(), fim.toString()).stream()
                .collect(Collectors.groupingBy(e -> e.getVeiculo().getId(),
                        Collectors.toMap(DiarioEntrega::getMes, DiarioEntrega::getEntregue, (a, c) -> c, TreeMap::new)));

        return repo.findAll().stream()
                .filter(v -> tipo == null || v.getTipo() == tipo)
                .filter(v -> ativo == null || v.getAtivo().equals(ativo))
                .filter(v -> revisao == null || v.getStatusRevisao() == revisao)
                .filter(v -> b == null || b.isEmpty() || (v.getFrotaNumero() + " " + v.getEquipamento() + " "
                        + Objects.toString(v.getPlaca(), "") + " " + Objects.toString(v.getMarca(), "") + " "
                        + Objects.toString(v.getModelo(), "")).toLowerCase().contains(b))
                .sorted(Comparator.comparing((Veiculo v) -> !v.getAtivo())
                        .thenComparing(v -> Integer.parseInt(v.getFrotaNumero().replaceAll("\\D", "0"))))
                .map(v -> VeiculoResponse.of(v, grade.getOrDefault(v.getId(), Map.of())))
                .toList();
    }

    @Transactional
    public VeiculoResponse criar(VeiculoRequest req) {
        validar(req, 0L);
        Veiculo v = new Veiculo();
        aplicar(v, req);
        return VeiculoResponse.of(repo.save(v), Map.of());
    }

    @Transactional
    public VeiculoResponse atualizar(Long id, VeiculoRequest req) {
        Veiculo v = obter(id);
        validar(req, id);
        aplicar(v, req);
        return VeiculoResponse.of(v, Map.of());
    }

    /** Com histórico (diários ou OS) o veículo é inativado; sem histórico, excluído. */
    @Transactional
    public boolean excluir(Long id) {
        Veiculo v = obter(id);
        if (diarioRepo.existsByVeiculoId(id) || osRepo.existsByVeiculoId(id)) {
            v.setAtivo(false);
            return false;
        }
        entregaRepo.deleteByVeiculoId(id);
        repo.delete(v);
        return true;
    }

    @Transactional
    public VeiculoResponse registrarRevisao(Long id, RevisaoRequest req) {
        Veiculo v = obter(id);
        v.setDataUltimaRevisao(req.data());
        v.setMedidorUltimaRevisao(req.medidor());
        if (v.getMedidorAtual() == null || req.medidor() > v.getMedidorAtual()) v.setMedidorAtual(req.medidor());
        return VeiculoResponse.of(v, Map.of());
    }

    /** Marca/desmarca a entrega do diário de bordo físico de um mês. */
    @Transactional
    public void marcarDiario(Long id, String mes, boolean entregue) {
        final String competencia;
        try {
            competencia = YearMonth.parse(mes).toString(); // rejeita 2026-13, 2026-00, 11/2026...
        } catch (DateTimeParseException | NullPointerException ex) {
            throw new RegraNegocioException("Mês inválido: use o formato yyyy-MM");
        }
        Veiculo v = obter(id);
        DiarioEntrega e = entregaRepo.findByVeiculoIdAndMes(id, competencia).orElseGet(() -> {
            DiarioEntrega n = new DiarioEntrega();
            n.setVeiculo(v);
            n.setMes(competencia);
            return n;
        });
        e.setEntregue(entregue);
        entregaRepo.save(e);
    }

    Veiculo obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Veículo", id));
    }

    private void validar(VeiculoRequest r, Long id) {
        if (repo.existsByFrotaNumeroAndIdNot(r.frotaNumero().trim(), id))
            throw new RegraNegocioException("Já existe um veículo com a frota nº " + r.frotaNumero());
        String placa = normalizarPlaca(r.placa());
        if (placa != null && repo.existsByPlacaIgnoreCaseAndIdNot(placa, id))
            throw new RegraNegocioException("Placa " + placa + " já cadastrada");
        if (r.tipo() == TipoVeiculo.VEICULO && placa == null && Boolean.TRUE.equals(r.ativo()))
            throw new RegraNegocioException("Informe a placa do veículo");
    }

    private void aplicar(Veiculo v, VeiculoRequest r) {
        v.setFrotaNumero(r.frotaNumero().trim());
        v.setTipo(r.tipo());
        v.setEquipamento(r.equipamento().trim());
        v.setMarca(vazio(r.marca()));
        v.setModelo(vazio(r.modelo()));
        v.setAnoFabricacao(r.anoFabricacao());
        v.setPlaca(normalizarPlaca(r.placa()));
        v.setAtivo(r.ativo() == null || r.ativo());
        v.setMedidorAtual(r.medidorAtual());
        v.setDataUltimaRevisao(r.dataUltimaRevisao());
        v.setMedidorUltimaRevisao(r.medidorUltimaRevisao());
        v.setIntervaloRevisao(r.intervaloRevisao() != null ? r.intervaloRevisao()
                : r.tipo() == TipoVeiculo.VEICULO ? 10_000 : 250);
        v.setValidadeRevisaoMeses(r.validadeRevisaoMeses() != null ? r.validadeRevisaoMeses() : 6);
        v.setObservacoes(vazio(r.observacoes()));
    }

    static String vazio(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    static String normalizarPlaca(String p) {
        String s = vazio(p);
        return s == null ? null : s.replaceAll("[^A-Za-z0-9]", "").toUpperCase();
    }
}
