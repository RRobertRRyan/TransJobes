package br.com.transjobes.epi.service.requisicao;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class EscopoEquipeTest {

    @Test
    void equipesDoMesmoMunicipioSaoDistintas() {
        assertThat(RequisicaoService.mesmoSetor("Equipe Itiquira - MT (Thiago Castro)", "Equipe Itiquira - MT (Francineuto)")).isFalse();
        assertThat(RequisicaoService.mesmoSetor("Equipe Inocência - MS", " equipe inocência - ms ")).isTrue();
        assertThat(RequisicaoService.mesmoSetor("Equipe Inocência - MS", null)).isFalse();
        assertThat(RequisicaoService.mesmoSetor(null, null)).isFalse();
    }
}
