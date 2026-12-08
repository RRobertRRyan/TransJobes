package br.com.transjobes.epi.security;

import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class ValidadorConfiguracaoSeguraTest {

    private static final String JWT_FORTE = Base64.getEncoder().encodeToString(new byte[64]);
    private static final String BIO = Base64.getEncoder().encodeToString(new byte[32]);

    @Test
    void recusaSegredosPublicosDeDesenvolvimento() {
        var p = ValidadorConfiguracaoSegura.problemas(
                "dHJhbnNqb2Jlcy1lcGktY2hhdmUtc2VjcmV0YS1kZS1kZXNlbnZvbHZpbWVudG8tMjAyNg==",
                "dHJhbnNqb2Jlcy1iaW9tZXRyaWEtY2hhdmUtZGV2LTI=", "admin123", "transjobes123");
        assertThat(p).hasSize(4);
    }

    @Test
    void recusaJwtCurtoESenhaAdminFraca() {
        var p = ValidadorConfiguracaoSegura.problemas(Base64.getEncoder().encodeToString(new byte[16]), BIO, "curta", "x");
        assertThat(p).anyMatch(s -> s.startsWith("JWT_SECRET")).anyMatch(s -> s.startsWith("ADMIN_PASSWORD"));
    }

    @Test
    void aceitaConfiguracaoForte() {
        assertThat(ValidadorConfiguracaoSegura.problemas(JWT_FORTE, BIO, "Senha-Forte-2026!", "senha-do-banco-gerada")).isEmpty();
    }
}
