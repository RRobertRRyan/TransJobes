package br.com.transjobes.epi.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import jakarta.annotation.PostConstruct;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Set;

/**
 * Impede que o sistema rode FORA do perfil "dev" com segredos conhecidos (os valores de desenvolvimento estão
 * no repositório público) ou fracos. Falha na inicialização com a lista do que corrigir.
 */
@Slf4j
@Component
public class ValidadorConfiguracaoSegura {

    /** Valores de desenvolvimento publicados no Git: nunca aceitos fora do perfil dev. */
    static final Set<String> SEGREDOS_PUBLICOS = Set.of(
            "dHJhbnNqb2Jlcy1lcGktY2hhdmUtc2VjcmV0YS1kZS1kZXNlbnZvbHZpbWVudG8tMjAyNg==",
            "dHJhbnNqb2Jlcy1iaW9tZXRyaWEtY2hhdmUtZGV2LTI=",
            "admin123", "transjobes123", "root123", "encarregado123");

    private final Environment env;
    private final String jwtSecret;
    private final String chaveBiometria;
    private final String senhaAdmin;
    private final String senhaBanco;

    public ValidadorConfiguracaoSegura(Environment env,
                                       @Value("${app.jwt.secret}") String jwtSecret,
                                       @Value("${app.biometria.chave}") String chaveBiometria,
                                       @Value("${app.admin.senha}") String senhaAdmin,
                                       @Value("${spring.datasource.password:}") String senhaBanco) {
        this.env = env;
        this.jwtSecret = jwtSecret;
        this.chaveBiometria = chaveBiometria;
        this.senhaAdmin = senhaAdmin;
        this.senhaBanco = senhaBanco;
    }

    // roda na criação do bean: antes de qualquer CommandLineRunner (ex.: criação do admin)
    @PostConstruct
    public void validar() {
        if (env.acceptsProfiles(Profiles.of("dev"))) {
            log.warn("Perfil DEV ativo: senhas e chaves de desenvolvimento em uso. Não use em produção.");
            return;
        }
        List<String> problemas = problemas(jwtSecret, chaveBiometria, senhaAdmin, senhaBanco);
        if (!problemas.isEmpty()) {
            throw new IllegalStateException("Configuração insegura para produção:\n - " + String.join("\n - ", problemas));
        }
    }

    static List<String> problemas(String jwt, String biometria, String admin, String banco) {
        List<String> p = new ArrayList<>();
        if (SEGREDOS_PUBLICOS.contains(jwt)) p.add("JWT_SECRET usa o valor público de desenvolvimento");
        else if (bytes(jwt) < 32) p.add("JWT_SECRET deve ser Base64 de pelo menos 32 bytes aleatórios");
        if (SEGREDOS_PUBLICOS.contains(biometria)) p.add("BIOMETRIA_CHAVE usa o valor público de desenvolvimento");
        if (SEGREDOS_PUBLICOS.contains(admin) || admin == null || admin.length() < 12)
            p.add("ADMIN_PASSWORD deve ter pelo menos 12 caracteres e não pode ser a senha de desenvolvimento");
        if (SEGREDOS_PUBLICOS.contains(banco)) p.add("DB_PASSWORD usa a senha pública de desenvolvimento");
        return p;
    }

    private static int bytes(String base64) {
        try {
            return Base64.getDecoder().decode(base64).length;
        } catch (IllegalArgumentException e) {
            return 0;
        }
    }
}
