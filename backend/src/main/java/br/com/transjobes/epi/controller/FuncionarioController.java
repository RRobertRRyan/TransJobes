package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/funcionarios")
@RequiredArgsConstructor
public class FuncionarioController {

    private final FuncionarioService service;
    private final MovimentacaoService movService;

    @GetMapping
    public List<FuncionarioDTO.Response> listar(@RequestParam(required = false) String busca,
                                                @RequestParam(required = false) String cargo,
                                                @RequestParam(required = false) Boolean ativo) {
        return service.listar(busca, cargo, ativo);
    }

    @GetMapping("/{id}")
    public FuncionarioDTO.Response buscar(@PathVariable Long id) {
        return service.buscar(id);
    }

    /** Ficha individual de EPI do funcionário (histórico completo). */
    @GetMapping("/{id}/ficha")
    public List<MovimentacaoDTO.Response> ficha(@PathVariable Long id) {
        return movService.listar(new MovimentacaoFiltro(null, null, null, null, id, null, null));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FuncionarioDTO.Response criar(@Valid @RequestBody FuncionarioDTO.Request req) {
        return service.criar(req);
    }

    @PutMapping("/{id}")
    public FuncionarioDTO.Response atualizar(@PathVariable Long id, @Valid @RequestBody FuncionarioDTO.Request req) {
        return service.atualizar(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluir(@PathVariable Long id) {
        service.excluir(id);
    }
}
