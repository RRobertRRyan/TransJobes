package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.AuthDTO;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.security.JwtService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UsuarioRepository repo;
    private final PasswordEncoder encoder;
    private final JwtService jwt;

    @Transactional
    public AuthDTO.LoginResponse login(AuthDTO.LoginRequest req) {
        var u = repo.findByEmailIgnoreCase(req.email())
                .filter(x -> x.getAtivo() && encoder.matches(req.senha(), x.getSenhaHash()))
                .orElseThrow(() -> new BadCredentialsException("credenciais"));
        u.setUltimoAcesso(LocalDateTime.now());
        String token = jwt.gerar(u.getEmail(), u.getPerfil().name(), u.getNome());
        return new AuthDTO.LoginResponse(token, jwt.getExpiracaoMinutos(), AuthDTO.UsuarioResponse.of(u));
    }

    @Transactional(readOnly = true)
    public AuthDTO.UsuarioResponse me(String email) {
        return repo.findByEmailIgnoreCase(email).map(AuthDTO.UsuarioResponse::of)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário", email));
    }
}
