package br.com.transjobes.epi.service.anexo;

import br.com.transjobes.epi.exception.RegraNegocioException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArmazenamentoAnexosTest {

    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10, 'J', 'F', 'I', 'F'};
    static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0};
    static final byte[] WEBP = {'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P', 'V', 'P'};

    @TempDir Path dir;

    ArmazenamentoAnexos arm(int mb) { return new ArmazenamentoAnexos(dir.toString(), mb, 5); }

    @Test
    void detectaTipoPeloConteudo() {
        assertThat(ArmazenamentoAnexos.detectarTipo(JPEG)).isEqualTo("image/jpeg");
        assertThat(ArmazenamentoAnexos.detectarTipo(PNG)).isEqualTo("image/png");
        assertThat(ArmazenamentoAnexos.detectarTipo(WEBP)).isEqualTo("image/webp");
        assertThat(ArmazenamentoAnexos.detectarTipo("<html><script>".getBytes())).isNull();
    }

    @Test
    void gravaComNomeAleatorioEIntegridade() throws Exception {
        var a = arm(5).salvar(new MockMultipartFile("fotos", "../../etc/luva.jpg", "image/jpeg", JPEG));
        assertThat(a.chave()).matches("[0-9a-f-]{36}\\.jpg").doesNotContain("luva");
        assertThat(a.contentType()).isEqualTo("image/jpeg");
        assertThat(a.sha256()).hasSize(64);
        assertThat(Files.readAllBytes(dir.resolve(a.chave()))).isEqualTo(JPEG);
        assertThat(arm(5).ler(a.chave())).isEqualTo(JPEG);
    }

    @Test
    void recusaHtmlDisfarcadoDeImagem() {
        var f = new MockMultipartFile("fotos", "foto.jpg", "image/jpeg", "<svg onload=alert(1)>".getBytes());
        assertThatThrownBy(() -> arm(5).salvar(f)).isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void recusaTipoDeclaradoNaoPermitido() {
        var f = new MockMultipartFile("fotos", "x.svg", "image/svg+xml", JPEG);
        assertThatThrownBy(() -> arm(5).salvar(f)).isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void recusaArquivoAcimaDoLimite() {
        byte[] grande = new byte[1024 * 1024 + 10];
        System.arraycopy(JPEG, 0, grande, 0, JPEG.length);
        var f = new MockMultipartFile("fotos", "g.jpg", "image/jpeg", grande);
        assertThatThrownBy(() -> arm(1).salvar(f)).isInstanceOf(RegraNegocioException.class).hasMessageContaining("MB");
    }

    @Test
    void naoLeChaveForjada() {
        assertThatThrownBy(() -> arm(5).ler("../application.yml")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> arm(5).ler("x.jpg")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void nomeOriginalSoParaExibicao() {
        assertThat(ArmazenamentoAnexos.nomeSeguro("C:\\fotos\\luva rasgada.jpg")).isEqualTo("luva rasgada.jpg");
        assertThat(ArmazenamentoAnexos.nomeSeguro("../../a\"<b>.png")).isEqualTo("a__b_.png");
        assertThat(ArmazenamentoAnexos.nomeSeguro(null)).isEqualTo("foto");
    }
}
