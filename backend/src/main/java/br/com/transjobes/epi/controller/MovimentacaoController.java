package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.service.MovimentacaoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;

/**
 * Entradas (tipo=ENTRADA) e saídas (tipo=ENTREGA, DEVOLUCAO, BAIXA) de EPIs.
 * Ex.: GET /api/movimentacoes?tipos=ENTREGA&funcionarioId=3&inicio=2026-01-01
 */
@RestController
@RequestMapping("/api/movimentacoes")
@RequiredArgsConstructor
public class MovimentacaoController {

    private final MovimentacaoService service;

    @GetMapping
    public List<MovimentacaoDTO.Response> listar(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) List<TipoMovimentacao> tipos,
            @RequestParam(required = false) Long epiId,
            @RequestParam(required = false) Long funcionarioId,
            @RequestParam(required = false) String categoria,
            @RequestParam(required = false) String busca) {
        return service.listar(new MovimentacaoFiltro(inicio, fim, tipos, epiId, funcionarioId, categoria, busca));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MovimentacaoDTO.Response criar(@Valid @RequestBody MovimentacaoDTO.Request req) {
        return service.criar(req);
    }

    @PutMapping("/{id}")
    public MovimentacaoDTO.Response atualizar(@PathVariable Long id, @Valid @RequestBody MovimentacaoDTO.Request req) {
        return service.atualizar(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluir(@PathVariable Long id) {
        service.excluir(id);
    }
}
