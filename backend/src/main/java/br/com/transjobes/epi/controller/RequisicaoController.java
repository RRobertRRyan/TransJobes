package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.RequisicaoDTO.*;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.service.requisicao.RequisicaoService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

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

    /**
     * @param setor  equipe (relatório por encarregado/setor). Para o ENCARREGADO é sempre a dele, imposta pelo servidor.
     * @param equipe true = só solicitações de equipe (sem OS) · false = só de OS
     * @param inicio/fim período de abertura (yyyy-MM-dd)
     */
    @GetMapping
    public List<Response> listar(@RequestParam(required = false) RequisicaoMaterial.Status status,
                                 @RequestParam(required = false) Long ordemId,
                                 @RequestParam(required = false) String setor,
                                 @RequestParam(required = false) Boolean equipe,
                                 @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate inicio,
                                 @RequestParam(required = false) @org.springframework.format.annotation.DateTimeFormat(iso = org.springframework.format.annotation.DateTimeFormat.ISO.DATE) java.time.LocalDate fim) {
        return service.listar(status, ordemId, setor, equipe, inicio, fim);
    }

    @GetMapping("/setores")
    public List<String> setores() {
        return service.setores();
    }

    /**
     * Solicitação de equipe (encarregado) com fotos, numa única requisição multipart:
     * parte "dados" (JSON de SolicitacaoEquipeRequest) + partes "fotos" (JPG/PNG/WEBP, até 5 MB cada).
     */
    @PostMapping(value = "/solicitacao", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public Response solicitar(@Valid @RequestPart("dados") SolicitacaoEquipeRequest dados,
                              @RequestPart(name = "fotos", required = false) List<MultipartFile> fotos) {
        return service.criarSolicitacaoEquipe(dados, fotos);
    }

    /** Foto anexada: só com login e dentro do escopo. Nunca é servida como HTML/script (nosniff + tipo fixo). */
    @GetMapping("/{id}/anexos/{anexoId}")
    public ResponseEntity<byte[]> anexo(@PathVariable Long id, @PathVariable Long anexoId) {
        var a = service.lerAnexo(id, anexoId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(a.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename(a.nomeDownload()).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "default-src 'none'; sandbox")
                .cacheControl(CacheControl.noStore().cachePrivate())
                .body(a.dados());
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
    @ResponseStatus(HttpStatus.CREATED)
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
