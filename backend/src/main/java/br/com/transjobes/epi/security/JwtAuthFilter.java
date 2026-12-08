package br.com.transjobes.epi.security;

import br.com.transjobes.epi.repository.UsuarioRepository;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.lang.NonNull;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Lê o token "Authorization: Bearer ..." e autentica a requisição.
 * A assinatura e a validade vêm do JWT, mas o usuário e o perfil são conferidos no banco a cada requisição:
 * conta desativada ou perfil rebaixado perdem o acesso na hora, sem esperar o token expirar.
 */
@Component
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private final JwtService jwtService;
    private final UsuarioRepository usuarios;

    @Override
    protected void doFilterInternal(@NonNull HttpServletRequest req, @NonNull HttpServletResponse res,
                                    @NonNull FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header != null && header.startsWith("Bearer ")) {
            try {
                var claims = jwtService.validar(header.substring(7));
                usuarios.findByEmailIgnoreCase(claims.getSubject())
                        .filter(u -> Boolean.TRUE.equals(u.getAtivo()))
                        .ifPresentOrElse(u -> SecurityContextHolder.getContext().setAuthentication(
                                new UsernamePasswordAuthenticationToken(u.getEmail(), null,
                                        List.of(new SimpleGrantedAuthority("ROLE_" + u.getPerfil().name())))),
                                SecurityContextHolder::clearContext);
            } catch (Exception e) {
                SecurityContextHolder.clearContext(); // token inválido/expirado -> 401 adiante
            }
        }
        chain.doFilter(req, res);
    }
}
