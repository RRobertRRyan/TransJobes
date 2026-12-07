package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.RequisicaoDTO.*;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.service.requisicao.RequisicaoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/**
 * Requisições de materiais das OS e retirada no almoxarifado.
 * Criação: junto com a OS (campo "requisicao" de POST/PUT /api/frota/ordens) ou depois, em POST /api/requisicoes.
 */
@RestController
@RequestMapping("/api/requisicoes")
@RequiredArgsConstructor
public class RequisicaoController {

    private final RequisicaoService service;

    @GetMapping
    public List<Response> listar(@RequestParam(required = false) RequisicaoMaterial.Status status,
                                 @RequestParam(required = false) Long ordemId) {
        return service.listar(status, ordemId);
    }

    @GetMapping("/{id}")
    public Response buscar(@PathVariable Long id) {
        return service.buscar(id);
    }

    @GetMapping("/{id}/auditoria")
    public List<LogResponse> auditoria(@PathVariable Long id) {
        return service.auditoria(id);
    }

    @PostMapping
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.CREATED)
    public Response criar(@Valid @RequestBody NovaParaOsRequest req) {
        return service.criarParaOs(req);
    }

    /** Altera itens/quantidades/colaborador antes da retirada (reserva ajustada pela diferença). */
    @PutMapping("/{id}")
    public Response atualizar(@PathVariable Long id, @Valid @RequestBody NovaRequest req) {
        return service.atualizar(id, req);
    }

    @PostMapping("/{id}/aprovar")
    public Response aprovar(@PathVariable Long id) {
        return service.aprovar(id);
    }

    @PostMapping("/{id}/rejeitar")
    public Response rejeitar(@PathVariable Long id, @Valid @RequestBody MotivoRequest req) {
        return service.rejeitar(id, req.motivo());
    }

    @PostMapping("/{id}/cancelar")
    public Response cancelar(@PathVariable Long id, @Valid @RequestBody(required = false) MotivoRequest req) {
        return service.cancelar(id, req != null ? req.motivo() : null);
    }

    @PostMapping("/{id}/retirada/facial")
    public ResultadoRetirada retirarFacial(@PathVariable Long id, @Valid @RequestBody RetiradaFacialRequest req,
                                           HttpServletRequest http) {
        return service.retirarFacial(id, req, http.getRemoteAddr());
    }

    @PostMapping("/{id}/retirada/contingencia")
    public ResultadoRetirada retirarContingencia(@PathVariable Long id, @Valid @RequestBody RetiradaContingenciaRequest req,
                                                 HttpServletRequest http) {
        return service.retirarContingencia(id, req, http.getRemoteAddr());
    }
}
