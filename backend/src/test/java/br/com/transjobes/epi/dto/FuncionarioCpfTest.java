package br.com.transjobes.epi.dto;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class FuncionarioCpfTest {

    private static void logar(String perfil) {
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("u", null,
                List.of(new SimpleGrantedAuthority("ROLE_" + perfil))));
    }

    @AfterEach
    void limpar() { SecurityContextHolder.clearContext(); }

    @Test
    void adminEAlmoxarifeVeemCpfCompleto() {
        logar("ADMIN");
        assertThat(FuncionarioDTO.cpfVisivel("123.456.789-01")).isEqualTo("123.456.789-01");
        logar("ALMOXARIFE");
        assertThat(FuncionarioDTO.cpfVisivel("12345678901")).isEqualTo("12345678901");
    }

    @Test
    void demaisPerfisVeemCpfMascarado() {
        for (String p : List.of("CONSULTA", "SOLICITANTE", "MANUTENCAO")) {
            logar(p);
            assertThat(FuncionarioDTO.cpfVisivel("123.456.789-01")).isEqualTo("***.***.789-01");
        }
        SecurityContextHolder.clearContext();
        assertThat(FuncionarioDTO.cpfVisivel("12345678901")).isEqualTo("***.***.789-01");
        assertThat(FuncionarioDTO.cpfVisivel(null)).isNull();
    }
}
