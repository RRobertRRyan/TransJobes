package br.com.transjobes.epi.security;

import br.com.transjobes.epi.security.LimiteTentativasLogin.MuitasTentativasException;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LimiteTentativasLoginTest {

    private final AtomicReference<Instant> agora = new AtomicReference<>(Instant.parse("2026-12-07T12:00:00Z"));
    private final Clock relogio = new Clock() {
        public ZoneOffset getZone() { return ZoneOffset.UTC; }
        public Clock withZone(java.time.ZoneId z) { return this; }
        public Instant instant() { return agora.get(); }
    };
    private final LimiteTentativasLogin limite = new LimiteTentativasLogin(3, Duration.ofMinutes(15), relogio);

    @Test
    void bloqueiaAposMaximoDeFalhas_independenteDeMaiusculas() {
        limite.registrarFalha("Admin@X.com");
        limite.registrarFalha("admin@x.com");
        assertThatCode(() -> limite.verificar("admin@x.com")).doesNotThrowAnyException();
        limite.registrarFalha(" ADMIN@x.com ");
        assertThatThrownBy(() -> limite.verificar("admin@x.com")).isInstanceOf(MuitasTentativasException.class);
    }

    @Test
    void desbloqueiaDepoisDoTempo_eSucessoZera() {
        for (int i = 0; i < 3; i++) limite.registrarFalha("a@x.com");
        agora.set(agora.get().plus(Duration.ofMinutes(16)));
        assertThatCode(() -> limite.verificar("a@x.com")).doesNotThrowAnyException();

        limite.registrarFalha("b@x.com");
        limite.registrarFalha("b@x.com");
        limite.registrarSucesso("b@x.com");
        limite.registrarFalha("b@x.com");
        assertThatCode(() -> limite.verificar("b@x.com")).doesNotThrowAnyException();
    }

    @Test
    void contasSaoIndependentes() {
        for (int i = 0; i < 3; i++) limite.registrarFalha("a@x.com");
        assertThatCode(() -> limite.verificar("outro@x.com")).doesNotThrowAnyException();
    }
}
