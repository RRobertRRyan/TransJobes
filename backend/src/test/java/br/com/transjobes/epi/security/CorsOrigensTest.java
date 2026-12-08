package br.com.transjobes.epi.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class CorsOrigensTest {

    @Test
    void aceitaVariacoesComunsDeDigitacao() {
        assertThat(SecurityConfig.origensPermitidas(" \"https://trans-jobes.vercel.app/\" , http://localhost:5173;http://localhost:5174 "))
                .containsExactly("https://trans-jobes.vercel.app", "http://localhost:5173", "http://localhost:5174");
    }

    @Test
    void vazioOuNuloNaoLibera() {
        assertThat(SecurityConfig.origensPermitidas(null)).isEmpty();
        assertThat(SecurityConfig.origensPermitidas(" , ")).isEmpty();
    }
}
