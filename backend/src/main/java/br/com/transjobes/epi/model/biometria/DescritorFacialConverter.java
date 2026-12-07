package br.com.transjobes.epi.model.biometria;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * Cifra o descritor facial em repouso com AES-256-GCM (confidencialidade + integridade).
 * Formato gravado: Base64( IV[12] || ciphertext+tag ), em que o texto claro são os floats em big-endian.
 * A chave vem de {@code app.biometria.chave} (variável BIOMETRIA_CHAVE em produção).
 * O Spring Boot registra este bean como conversor do Hibernate (SpringBeanContainer).
 */
@Component
@Converter
public class DescritorFacialConverter implements AttributeConverter<float[], String> {

    private static final int IV_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec chave;

    public DescritorFacialConverter(@Value("${app.biometria.chave}") String chaveBase64) {
        byte[] bytes = Base64.getDecoder().decode(chaveBase64);
        if (bytes.length != 32) throw new IllegalStateException("app.biometria.chave deve ter 32 bytes (AES-256) em Base64");
        this.chave = new SecretKeySpec(bytes, "AES");
    }

    @Override
    public String convertToDatabaseColumn(float[] descritor) {
        if (descritor == null) return null;
        try {
            ByteBuffer claro = ByteBuffer.allocate(descritor.length * Float.BYTES);
            for (float f : descritor) claro.putFloat(f);

            byte[] iv = new byte[IV_BYTES];
            RANDOM.nextBytes(iv);
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.ENCRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, iv));
            byte[] cifrado = c.doFinal(claro.array());

            return Base64.getEncoder().encodeToString(ByteBuffer.allocate(iv.length + cifrado.length)
                    .put(iv).put(cifrado).array());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Falha ao cifrar o descritor facial", e);
        }
    }

    @Override
    public float[] convertToEntityAttribute(String coluna) {
        if (coluna == null) return null;
        try {
            ByteBuffer buf = ByteBuffer.wrap(Base64.getDecoder().decode(coluna));
            byte[] iv = new byte[IV_BYTES];
            buf.get(iv);
            byte[] cifrado = new byte[buf.remaining()];
            buf.get(cifrado);

            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(Cipher.DECRYPT_MODE, chave, new GCMParameterSpec(TAG_BITS, iv));
            ByteBuffer claro = ByteBuffer.wrap(c.doFinal(cifrado));

            float[] out = new float[claro.remaining() / Float.BYTES];
            for (int i = 0; i < out.length; i++) out[i] = claro.getFloat();
            return out;
        } catch (GeneralSecurityException e) {
            // chave trocada ou dado adulterado: a tag GCM não confere
            throw new IllegalStateException("Descritor facial ilegível (chave incorreta ou dado adulterado)", e);
        }
    }
}
