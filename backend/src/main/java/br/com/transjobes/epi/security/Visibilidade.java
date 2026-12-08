package br.com.transjobes.epi.security;

import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Objects;
import java.util.Set;

/**
 * Regras de exibição por perfil, aplicadas na montagem dos DTOs (o dado nem sai do servidor).
 * Lista de PERMISSÃO: um perfil novo não vê valores até ser incluído aqui de propósito.
 */
public final class Visibilidade {

    private Visibilidade() {}

    /** Perfis que veem custos, preços e valores (R$). O ENCARREGADO fica de fora. */
    private static final Set<String> VEEM_VALORES = Set.of(
            "ROLE_ADMIN", "ROLE_ALMOXARIFE", "ROLE_MANUTENCAO", "ROLE_SOLICITANTE", "ROLE_CONSULTA");

    /** Sem usuário no contexto = chamada interna do sistema (ex.: inicialização). */
    public static boolean podeVerValores() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return true;
        return auth.getAuthorities().stream().map(GrantedAuthority::getAuthority).filter(Objects::nonNull).anyMatch(VEEM_VALORES::contains);
    }

    public static boolean ehEncarregado() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getAuthorities().stream().anyMatch(a -> "ROLE_ENCARREGADO".equals(a.getAuthority()));
    }

    /** null quando o perfil não pode ver valores. */
    public static <T> T valor(T v) {
        return podeVerValores() ? v : null;
    }
}
