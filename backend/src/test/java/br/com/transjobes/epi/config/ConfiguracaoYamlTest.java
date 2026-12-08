package br.com.transjobes.epi.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** O application.yml continua válido e as propriedades do Hibernate chegam com o nome exato. */
class ConfiguracaoYamlTest {

    private Binder binder(String arquivo) throws Exception {
        var env = new StandardEnvironment();
        new YamlPropertySourceLoader().load(arquivo, new ClassPathResource(arquivo))
                .forEach(env.getPropertySources()::addFirst);
        return new Binder(ConfigurationPropertySources.get(env));
    }

    @Test
    void propriedadesDoHibernatePreservamPontoEUnderline() throws Exception {
        Map<String, String> props = binder("application.yml")
                .bind("spring.jpa.properties", Bindable.mapOf(String.class, String.class)).get();
        assertThat(props).containsEntry("hibernate.jdbc.time_zone", "America/Sao_Paulo")
                .containsEntry("hibernate.format_sql", "true");
    }

    @Test
    void perfilDevSobrescreveAsMesmasChavesDoPrincipal() throws Exception {
        var dev = binder("application-dev.yml");
        for (String chave : new String[]{"app.jwt.secret", "app.biometria.chave", "app.admin.senha", "app.cors.allowed-origins"})
            assertThat(dev.bind(chave, String.class).isBound()).as(chave).isTrue();
    }
}
