package br.com.transjobes.epi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

/**
 * Módulo de Controle de EPIs e Uniformes do ERP Transjobes.
 * Arquitetura MVC: model (entidades JPA) -> service (regras) -> controller (API REST),
 * sendo a camada de visão (View) a aplicação React em /frontend.
 *
 * <p>UserDetailsServiceAutoConfiguration fica de fora: a autenticação é só por JWT (JwtAuthFilter + tabela usuario).
 * Sem a exclusão, o Spring cria um usuário "user" em memória e escreve a senha gerada no log a cada inicialização.
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class TransjobesEpiApplication {
    public static void main(String[] args) {
        SpringApplication.run(TransjobesEpiApplication.class, args);
    }
}
