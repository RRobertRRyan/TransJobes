package br.com.transjobes.epi.security;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class EncarregadosVisibilidadeTest {

    @AfterEach
    void limpar() { SecurityContextHolder.clearContext(); }

    static void logar(String perfil) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
                "u@x", null, List.of(new SimpleGrantedAuthority("ROLE_" + perfil))));
    }

    @Test
    void encarregadoNaoVeValores() {
        logar("ENCARREGADO");
        assertThat(Visibilidade.podeVerValores()).isFalse();
        assertThat(Visibilidade.ehEncarregado()).isTrue();
        assertThat(Visibilidade.valor(new java.math.BigDecimal("75.00"))).isNull();
    }

    @Test
    void almoxarifadoVeValores() {
        for (String p : List.of("ADMIN", "ALMOXARIFE", "MANUTENCAO", "SOLICITANTE", "CONSULTA")) {
            logar(p);
            assertThat(Visibilidade.podeVerValores()).as(p).isTrue();
            assertThat(Visibilidade.ehEncarregado()).as(p).isFalse();
        }
    }

    @Test
    void perfilDesconhecidoNaoVeValores() {
        logar("NOVO_PERFIL");
        assertThat(Visibilidade.podeVerValores()).isFalse();
    }

    @Test
    void senhaInicialDoEncarregado() {
        assertThat(EncarregadosInitializer.problemaSenha("", false)).isNotNull();
        assertThat(EncarregadosInitializer.problemaSenha("encarregado123", false)).contains("desenvolvimento");
        assertThat(EncarregadosInitializer.problemaSenha("curta", false)).contains("12");
        assertThat(EncarregadosInitializer.problemaSenha("Itiquira-Equipe-2026", false)).isNull();
        assertThat(EncarregadosInitializer.problemaSenha("encarregado123", true)).isNull();
    }
}
