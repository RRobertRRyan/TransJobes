package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.FrotaDTO.DiarioRequest;
import br.com.transjobes.epi.dto.FrotaDTO.DiarioResponse;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.frota.DiarioBordo;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.frota.DiarioBordoRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static br.com.transjobes.epi.service.frota.VeiculoService.vazio;

/**
 * Saídas e retornos de veículos/máquinas (diário de bordo + abastecimento).
 * - retorno >= saída; jornada máxima de 2.000 km ou 24 h por lançamento;
 * - o retorno atualiza o hodômetro/horímetro do veículo;
 * - lançar um diário marca o mês como "Entregue" na grade de controle.
 */
@Service
@RequiredArgsConstructor
public class DiarioBordoService {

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

        if (r.medidorRetorno() != null) {
            double rodado = r.medidorRetorno() - r.medidorSaida();
            String un = v.getTipo().getUnidade();
            if (rodado < 0)
                throw new RegraNegocioException("O " + (un.equals("km") ? "km" : "horímetro") + " de retorno não pode ser menor que o de saída");
            double limite = v.getTipo() == TipoVeiculo.VEICULO ? 2_000 : 24;
            if (rodado > limite)
                throw new RegraNegocioException(String.format("Jornada de %.1f %s em um único lançamento. Confira os valores (máx. %.0f %s).",
                        rodado, un, limite, un));
        }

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

        double medidor = r.medidorRetorno() != null ? r.medidorRetorno() : r.medidorSaida();
        if (v.getMedidorAtual() == null || medidor > v.getMedidorAtual()) v.setMedidorAtual(medidor);

        veiculoService.marcarDiario(v.getId(), YearMonth.from(r.data()).toString(), true);
    }
}
