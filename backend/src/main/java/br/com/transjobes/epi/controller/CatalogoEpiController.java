package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.CatalogoEpiDTO;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.service.CatalogoEpiService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * /api/catalogo-epis — Book de EPIs da Rumo.
 * Leitura: perfis de leitura (SecurityConfig, GET /api/**; o ENCARREGADO não entra).
 * Importação e código de barras: só o almoxarifado (SecurityConfig + @PreAuthorize).
 */
@RestController
@RequestMapping("/api/catalogo-epis")
@RequiredArgsConstructor
public class CatalogoEpiController {

    private final CatalogoEpiService service;

    @GetMapping
    public List<CatalogoEpiDTO.Item> buscar(@RequestParam(required = false) String busca) {
        return service.buscar(busca);
    }

    @GetMapping("/resumo")
    public CatalogoEpiDTO.Resumo resumo() {
        return service.resumo();
    }

    @PostMapping(value = "/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('ADMIN','ALMOXARIFE')")
    public CatalogoEpiDTO.ResultadoImportacao importar(@RequestPart("arquivo") MultipartFile arquivo) {
        try {
            return service.importar(arquivo.getOriginalFilename(), arquivo.getBytes());
        } catch (IOException e) {
            throw new RegraNegocioException("Não foi possível ler o arquivo enviado.");
        }
    }

    @PutMapping("/{id}/codigo-barras")
    @PreAuthorize("hasAnyRole('ADMIN','ALMOXARIFE')")
    public CatalogoEpiDTO.Item definirCodigoBarras(@PathVariable Long id, @Valid @RequestBody CatalogoEpiDTO.CodigoBarrasRequest req) {
        return service.definirCodigoBarras(id, req.codigoBarras());
    }
}
