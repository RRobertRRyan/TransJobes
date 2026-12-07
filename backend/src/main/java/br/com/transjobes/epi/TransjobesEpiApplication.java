package br.com.transjobes.epi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Módulo de Controle de EPIs e Uniformes do ERP Transjobes.
 * Arquitetura MVC: model (entidades JPA) -> service (regras) -> controller (API REST),
 * sendo a camada de visão (View) a aplicação React em /frontend.
 */
@SpringBootApplication
public class TransjobesEpiApplication {
    public static void main(String[] args) {
        SpringApplication.run(TransjobesEpiApplication.class, args);
    }
}
