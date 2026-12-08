package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.AuthDTO;
import br.com.transjobes.epi.service.AuthService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService service;

    @PostMapping("/login")
    public AuthDTO.LoginResponse login(@Valid @RequestBody AuthDTO.LoginRequest req) {
        return service.login(req);
    }

    /** Dados da conta logada (exibidos no canto superior direito). */
    @GetMapping("/me")
    public AuthDTO.UsuarioResponse me(Authentication auth) {
        return service.me(auth.getName());
    }

    /** Troca da própria senha (exige a senha atual). */
    @PutMapping("/senha")
    @org.springframework.web.bind.annotation.ResponseStatus(org.springframework.http.HttpStatus.NO_CONTENT)
    public void trocarSenha(Authentication auth, @Valid @RequestBody AuthDTO.TrocaSenhaRequest req) {
        service.trocarSenha(auth.getName(), req);
    }
}
