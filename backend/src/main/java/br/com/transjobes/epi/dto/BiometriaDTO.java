package br.com.transjobes.epi.dto;

import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.List;

/** Cadastro facial do funcionário. Nenhuma resposta da API devolve o descritor. */
public final class BiometriaDTO {

    private BiometriaDTO() {}

    /**
     * @param amostras        descritores (128 floats cada) capturados ao vivo em poses ligeiramente diferentes;
     *                        o servidor gera o template pela média normalizada
     * @param scoreDeteccao   menor confiança de detecção entre as amostras (0..1)
     * @param consentimento   aceite expresso do termo de tratamento de dado biométrico (LGPD art. 11, I)
     * @param versaoTermo     versão do termo exibido ao colaborador
     * @param pin             PIN numérico de 4 a 6 dígitos para a retirada em contingência (opcional na atualização)
     */
    public record CadastroRequest(
            @NotNull @Size(min = 3, max = 8) List<float[]> amostras,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") Double scoreDeteccao,
            @NotNull @AssertTrue(message = "é obrigatório registrar o consentimento do colaborador") Boolean consentimento,
            @NotBlank @Size(max = 20) String versaoTermo,
            @Pattern(regexp = "^$|\\d{4,6}", message = "deve ter de 4 a 6 dígitos") String pin) {}

    public record StatusResponse(
            boolean cadastrada, boolean pinCadastrado, Integer amostras, String modelo,
            LocalDateTime consentimentoEm, String consentimentoVersao, LocalDateTime atualizadoEm) {

        public static StatusResponse vazio() {
            return new StatusResponse(false, false, null, null, null, null, null);
        }
    }
}
