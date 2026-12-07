package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.BiometriaDTO;
import br.com.transjobes.epi.service.biometria.BiometriaService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

/**
 * Cadastro facial do funcionário. Nenhum endpoint devolve o descritor: só metadados de status e consentimento.
 *  GET    /api/funcionarios/{id}/biometria  – status
 *  PUT    /api/funcionarios/{id}/biometria  – cadastra/atualiza (amostras + consentimento LGPD + PIN)
 *  DELETE /api/funcionarios/{id}/biometria  – revoga e apaga o template
 */
@RestController
@RequestMapping("/api/funcionarios/{id}/biometria")
@RequiredArgsConstructor
public class BiometriaController {

    private final BiometriaService service;

    @GetMapping
    public BiometriaDTO.StatusResponse status(@PathVariable Long id) {
        return service.status(id);
    }

    @PutMapping
    public BiometriaDTO.StatusResponse cadastrar(@PathVariable Long id, @Valid @RequestBody BiometriaDTO.CadastroRequest req,
                                                 HttpServletRequest http) {
        return service.cadastrar(id, req, http.getRemoteAddr());
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revogar(@PathVariable Long id, HttpServletRequest http) {
        service.revogar(id, "Revogação do consentimento", http.getRemoteAddr());
    }
}
