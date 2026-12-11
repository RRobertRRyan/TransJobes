package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.DashboardDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.service.DashboardService;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService service;

    /** Visão Geral (Resumo Executivo). Sem período informado: últimos 12 meses. Filtros: categoria e equipe (setor). */
    @GetMapping("/visao-geral")
    public DashboardDTO.VisaoGeral visaoGeral(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) String categoria,
            @RequestParam(required = false) String setor) {
        return service.visaoGeral(inicio, fim, categoria, setor);
    }

    @GetMapping("/estoque")
    public DashboardDTO.Estoque estoque(@RequestParam(required = false) String categoria) {
        return service.estoque(categoria);
    }

    @GetMapping("/movimentacoes")
    public DashboardDTO.Movimentos movimentacoes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) List<TipoMovimentacao> tipos,
            @RequestParam(required = false) Long epiId,
            @RequestParam(required = false) Long funcionarioId,
            @RequestParam(required = false) String categoria) {
        return service.movimentos(new MovimentacaoFiltro(inicio, fim, tipos, epiId, funcionarioId, categoria, null));
    }

    @GetMapping("/funcionarios")
    public DashboardDTO.Funcionarios funcionarios(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) String cargo) {
        return service.funcionarios(inicio, fim, cargo);
    }
}
