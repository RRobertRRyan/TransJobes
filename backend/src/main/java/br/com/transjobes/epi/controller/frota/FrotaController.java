package br.com.transjobes.epi.controller.frota;

import br.com.transjobes.epi.dto.FrotaDTO.*;
import br.com.transjobes.epi.model.frota.OrdemServico;
import br.com.transjobes.epi.model.frota.StatusRevisao;
import br.com.transjobes.epi.model.frota.TipoVeiculo;
import br.com.transjobes.epi.service.frota.DiarioBordoService;
import br.com.transjobes.epi.service.frota.FrotaDashboardService;
import br.com.transjobes.epi.service.frota.OrdemServicoService;
import br.com.transjobes.epi.service.frota.VeiculoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * API do módulo de Gestão de Frotas.
 *  /api/frota/veiculos   – cadastro de veículos e máquinas, revisões e grade de diários
 *  /api/frota/diarios    – diário de bordo (saídas/retornos e abastecimento; /mensal = grade do mês em lote)
 *  /api/frota/ordens     – ordens de serviço
 *  /api/frota/dashboard  – indicadores de frota & OS
 */
@RestController
@RequestMapping("/api/frota")
@RequiredArgsConstructor
public class FrotaController {

    private final VeiculoService veiculos;
    private final DiarioBordoService diarios;
    private final OrdemServicoService ordens;
    private final FrotaDashboardService dashboard;

    // ---------------------------------------------------------------- veículos
    @GetMapping("/veiculos")
    public List<VeiculoResponse> listarVeiculos(@RequestParam(required = false) String busca,
                                                @RequestParam(required = false) TipoVeiculo tipo,
                                                @RequestParam(required = false) Boolean ativo,
                                                @RequestParam(required = false) StatusRevisao revisao) {
        return veiculos.listar(busca, tipo, ativo, revisao);
    }

    @PostMapping("/veiculos")
    @ResponseStatus(HttpStatus.CREATED)
    public VeiculoResponse criarVeiculo(@Valid @RequestBody VeiculoRequest req) {
        return veiculos.criar(req);
    }

    @PutMapping("/veiculos/{id}")
    public VeiculoResponse atualizarVeiculo(@PathVariable Long id, @Valid @RequestBody VeiculoRequest req) {
        return veiculos.atualizar(id, req);
    }

    @DeleteMapping("/veiculos/{id}")
    public Map<String, Boolean> excluirVeiculo(@PathVariable Long id) {
        return Map.of("excluido", veiculos.excluir(id)); // false = foi apenas inativado
    }

    @PostMapping("/veiculos/{id}/revisao")
    public VeiculoResponse registrarRevisao(@PathVariable Long id, @Valid @RequestBody RevisaoRequest req) {
        return veiculos.registrarRevisao(id, req);
    }

    @PutMapping("/veiculos/{id}/diarios/{mes}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void marcarDiario(@PathVariable Long id, @PathVariable String mes, @RequestBody Map<String, Boolean> body) {
        veiculos.marcarDiario(id, mes, Boolean.TRUE.equals(body.get("entregue")));
    }

    // ---------------------------------------------------------------- diário de bordo
    @GetMapping("/diarios")
    public List<DiarioResponse> listarDiarios(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) Long veiculoId,
            @RequestParam(required = false) TipoVeiculo tipo,
            @RequestParam(required = false) Boolean emUso) {
        return diarios.listar(inicio, fim, veiculoId, tipo, emUso);
    }

    /** Grade mensal (modelo Trans Jobes) de uma frota. */
    @GetMapping("/diarios/mensal")
    public DiarioMensal diarioMensal(@RequestParam Long veiculoId, @RequestParam String mes) {
        return diarios.mensal(veiculoId, mes);
    }

    /** Grava a grade mensal de uma vez (tudo ou nada). */
    @PutMapping("/diarios/mensal")
    public ResultadoDiarioMensal salvarDiarioMensal(@Valid @RequestBody DiarioMensalRequest req) {
        return diarios.salvarMensal(req);
    }

    @PostMapping("/diarios")
    @ResponseStatus(HttpStatus.CREATED)
    public DiarioResponse criarDiario(@Valid @RequestBody DiarioRequest req) {
        return diarios.criar(req);
    }

    @PutMapping("/diarios/{id}")
    public DiarioResponse atualizarDiario(@PathVariable Long id, @Valid @RequestBody DiarioRequest req) {
        return diarios.atualizar(id, req);
    }

    @DeleteMapping("/diarios/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluirDiario(@PathVariable Long id) {
        diarios.excluir(id);
    }

    // ---------------------------------------------------------------- ordens de serviço
    @GetMapping("/ordens")
    public List<OrdemResponse> listarOrdens(
            @RequestParam(required = false) OrdemServico.Status status,
            @RequestParam(required = false) Long veiculoId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) String busca) {
        return ordens.listar(status, veiculoId, inicio, fim, busca);
    }

    @PostMapping("/ordens")
    @ResponseStatus(HttpStatus.CREATED)
    public OrdemResponse criarOrdem(@Valid @RequestBody OrdemRequest req) {
        return ordens.criar(req);
    }

    @PutMapping("/ordens/{id}")
    public OrdemResponse atualizarOrdem(@PathVariable Long id, @Valid @RequestBody OrdemRequest req) {
        return ordens.atualizar(id, req);
    }

    @DeleteMapping("/ordens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluirOrdem(@PathVariable Long id) {
        ordens.excluir(id);
    }

    // ---------------------------------------------------------------- dashboard
    @GetMapping("/dashboard")
    public Painel painel(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) TipoVeiculo tipo) {
        return dashboard.painel(inicio, fim, tipo);
    }
}
