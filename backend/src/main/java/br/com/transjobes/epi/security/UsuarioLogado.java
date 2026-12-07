package br.com.transjobes.epi.security;

import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Usuário do sistema autenticado na requisição atual (via JWT). */
@Component
@RequiredArgsConstructor
public class UsuarioLogado {

    private final UsuarioRepository repo;

    public Usuario atual() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        return repo.findByEmailIgnoreCase(auth.getName()).orElse(null);
    }
}
