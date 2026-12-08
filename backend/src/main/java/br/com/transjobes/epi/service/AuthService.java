package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.AuthDTO;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.security.JwtService;
import br.com.transjobes.epi.security.LimiteTentativasLogin;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

@Slf4j
@Service
public class AuthService {

    private final UsuarioRepository repo;
    private final PasswordEncoder encoder;
    private final JwtService jwt;
    private final LimiteTentativasLogin limite;
    /** Hash descartável: e-mail inexistente custa o mesmo BCrypt que um existente (sem enumeração por tempo). */
    private final String hashFicticio;

    public AuthService(UsuarioRepository repo, PasswordEncoder encoder, JwtService jwt, LimiteTentativasLogin limite) {
        this.repo = repo;
        this.encoder = encoder;
        this.jwt = jwt;
        this.limite = limite;
        this.hashFicticio = encoder.encode("senha-ficticia-para-tempo-constante");
    }

    @Transactional
    public AuthDTO.LoginResponse login(AuthDTO.LoginRequest req) {
        limite.verificar(req.email());
        Usuario u = repo.findByEmailIgnoreCase(req.email()).orElse(null);
        boolean senhaOk = encoder.matches(req.senha(), u != null ? u.getSenhaHash() : hashFicticio);
        if (u == null || !senhaOk || !Boolean.TRUE.equals(u.getAtivo())) {
            limite.registrarFalha(req.email());
            log.warn("Login recusado para {}", mascarar(req.email()));
            throw new BadCredentialsException("credenciais");
        }
        limite.registrarSucesso(req.email());
        u.setUltimoAcesso(LocalDateTime.now());
        String token = jwt.gerar(u.getEmail(), u.getPerfil().name(), u.getNome());
        return new AuthDTO.LoginResponse(token, jwt.getExpiracaoMinutos(), AuthDTO.UsuarioResponse.of(u));
    }

    @Transactional(readOnly = true)
    public AuthDTO.UsuarioResponse me(String email) {
        return repo.findByEmailIgnoreCase(email).map(AuthDTO.UsuarioResponse::of)
                .orElseThrow(() -> new RecursoNaoEncontradoException("Usuário", email));
    }

    /** Mesma proteção do login contra tentativa e erro da senha atual (chave separada). */
    @Transactional
    public void trocarSenha(String email, AuthDTO.TrocaSenhaRequest req) {
        String chave = "troca-senha:" + email;
        limite.verificar(chave);
        Usuario u = repo.findByEmailIgnoreCase(email).orElseThrow(() -> new BadCredentialsException("credenciais"));
        if (!encoder.matches(req.senhaAtual(), u.getSenhaHash())) {
            limite.registrarFalha(chave);
            throw new br.com.transjobes.epi.exception.RegraNegocioException("Senha atual incorreta");
        }
        if (encoder.matches(req.novaSenha(), u.getSenhaHash()))
            throw new br.com.transjobes.epi.exception.RegraNegocioException("A nova senha deve ser diferente da atual");
        limite.registrarSucesso(chave);
        u.setSenhaHash(encoder.encode(req.novaSenha()));
        log.info("Senha alterada por {}", mascarar(email));
    }

    /** "fulano@empresa.com" → "fu***@empresa.com" (log sem expor o e-mail completo). */
    static String mascarar(String email) {
        if (email == null) return "";
        int at = email.indexOf('@');
        if (at <= 0) return "***";
        return email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }
}
