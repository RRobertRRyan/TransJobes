package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.service.EpiService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api/epis")
@RequiredArgsConstructor
public class EpiController {

    private final EpiService service;

    @GetMapping
    public List<EpiDTO.Response> listar(@RequestParam(required = false) String busca,
                                        @RequestParam(required = false) String categoria,
                                        @RequestParam(required = false) StatusEstoque status) {
        return service.listar(busca, categoria, status);
    }

    @GetMapping("/{id}")
    public EpiDTO.Response buscar(@PathVariable Long id) {
        return service.buscar(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public EpiDTO.Response criar(@Valid @RequestBody EpiDTO.Request req) {
        return service.criar(req);
    }

    @PutMapping("/{id}")
    public EpiDTO.Response atualizar(@PathVariable Long id, @Valid @RequestBody EpiDTO.Request req) {
        return service.atualizar(id, req);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void excluir(@PathVariable Long id) {
        service.excluir(id);
    }
}
