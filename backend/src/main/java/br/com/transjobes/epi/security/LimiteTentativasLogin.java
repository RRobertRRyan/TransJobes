package br.com.transjobes.epi.security;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Proteção contra força bruta no login: após {@code maxTentativas} falhas para o mesmo e-mail dentro da janela,
 * o login dessa conta fica bloqueado por {@code bloqueio}. O sucesso zera o contador.
 * <p>
 * A chave é o e-mail (não o IP): o IP que chega pelo proxy (Vercel/Railway) vem de X-Forwarded-For, que o cliente
 * pode forjar. Em memória: suficiente para uma instância; com várias réplicas, trocar por Redis/banco.
 */
@Component
public class LimiteTentativasLogin {

    private static final int MAX_CHAVES = 10_000; // teto de memória contra inundação de e-mails aleatórios

    private record Estado(int falhas, Instant inicio, Instant bloqueadoAte) {}

    private final Map<String, Estado> estados = new ConcurrentHashMap<>();
    private final int maxTentativas;
    private final Duration bloqueio;
    private final Clock relogio;

    @Autowired
    public LimiteTentativasLogin(@Value("${app.login.max-tentativas:5}") int maxTentativas,
                                 @Value("${app.login.bloqueio-minutos:15}") long bloqueioMinutos) {
        this(maxTentativas, Duration.ofMinutes(bloqueioMinutos), Clock.systemUTC());
    }

    LimiteTentativasLogin(int maxTentativas, Duration bloqueio, Clock relogio) {
        this.maxTentativas = maxTentativas;
        this.bloqueio = bloqueio;
        this.relogio = relogio;
    }

    /** Lança {@link MuitasTentativasException} se a conta estiver bloqueada. */
    public void verificar(String email) {
        Estado e = estados.get(chave(email));
        Instant agora = relogio.instant();
        if (e != null && e.bloqueadoAte() != null && agora.isBefore(e.bloqueadoAte())) {
            long min = Math.max(1, Duration.between(agora, e.bloqueadoAte()).toMinutes() + 1);
            throw new MuitasTentativasException(min);
        }
    }

    public void registrarFalha(String email) {
        Instant agora = relogio.instant();
        if (estados.size() >= MAX_CHAVES) limparExpirados(agora);
        estados.compute(chave(email), (k, e) -> {
            if (e == null || agora.isAfter(e.inicio().plus(bloqueio))) e = new Estado(0, agora, null);
            int falhas = e.falhas() + 1;
            return new Estado(falhas, e.inicio(), falhas >= maxTentativas ? agora.plus(bloqueio) : null);
        });
    }

    public void registrarSucesso(String email) {
        estados.remove(chave(email));
    }

    private void limparExpirados(Instant agora) {
        estados.entrySet().removeIf(en -> {
            Estado e = en.getValue();
            Instant fim = e.bloqueadoAte() != null ? e.bloqueadoAte() : e.inicio().plus(bloqueio);
            return agora.isAfter(fim);
        });
    }

    private static String chave(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** 429 Too Many Requests. */
    public static class MuitasTentativasException extends RuntimeException {
        private final long minutos;

        public MuitasTentativasException(long minutos) {
            super("Muitas tentativas de login. Tente novamente em " + minutos + " minuto(s).");
            this.minutos = minutos;
        }

        public long getMinutos() { return minutos; }
    }
}
