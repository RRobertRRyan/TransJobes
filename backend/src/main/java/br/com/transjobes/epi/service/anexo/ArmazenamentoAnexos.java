package br.com.transjobes.epi.service.anexo;

import br.com.transjobes.epi.exception.RegraNegocioException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Armazenamento PRIVADO das fotos anexadas (fora de qualquer pasta pública do servidor web).
 * <ul>
 *   <li>Diretório definido por {@code ANEXOS_DIR} (no Railway, um Volume; o disco do contêiner é apagado a cada deploy).</li>
 *   <li>O tipo é decidido pelo CONTEÚDO (assinatura JPEG/PNG/WEBP), não pela extensão nem pelo Content-Type enviado.</li>
 *   <li>O arquivo recebe um nome aleatório (UUID): o nome original nunca entra no caminho (sem path traversal).</li>
 *   <li>Só é lido por endpoint autenticado que confere o escopo (RequisicaoService.lerAnexo).</li>
 * </ul>
 */
@Slf4j
@Component
public class ArmazenamentoAnexos {

    /** Tipos aceitos → extensão gravada. */
    private static final Map<String, String> TIPOS = Map.of("image/jpeg", "jpg", "image/png", "png", "image/webp", "webp");
    /** Content-Type declarado pelo navegador que aceitamos (alguns celulares enviam octet-stream). */
    private static final Set<String> DECLARADOS_ACEITOS = Set.of("image/jpeg", "image/jpg", "image/pjpeg", "image/png",
            "image/webp", "application/octet-stream");
    private static final Pattern CHAVE = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\\.(jpg|png|webp)$");

    private final Path base;
    private final long tamanhoMaximo;
    private final int maximoPorRequisicao;

    public ArmazenamentoAnexos(@Value("${app.anexos.diretorio}") String diretorio,
                               @Value("${app.anexos.tamanho-max-mb:5}") int tamanhoMaxMb,
                               @Value("${app.anexos.max-por-requisicao:5}") int maximoPorRequisicao) {
        this.base = Paths.get(diretorio).toAbsolutePath().normalize();
        this.tamanhoMaximo = tamanhoMaxMb * 1024L * 1024L;
        this.maximoPorRequisicao = maximoPorRequisicao;
        log.info("Anexos: armazenamento em {}", base);
    }

    public record Arquivo(String chave, String contentType, long tamanho, String sha256) {}

    public int getMaximoPorRequisicao() { return maximoPorRequisicao; }

    /** Valida e grava. Lança RegraNegocioException (422) com mensagem amigável quando o arquivo é recusado. */
    public Arquivo salvar(MultipartFile f) {
        if (f == null || f.isEmpty()) throw new RegraNegocioException("Foto vazia");
        if (f.getSize() > tamanhoMaximo)
            throw new RegraNegocioException("Foto \"" + nomeSeguro(f.getOriginalFilename()) + "\" passa de "
                    + (tamanhoMaximo / 1024 / 1024) + " MB");
        String tipoInformado = f.getContentType();
        String declarado = tipoInformado == null ? "application/octet-stream" : tipoInformado.toLowerCase(java.util.Locale.ROOT);
        if (!DECLARADOS_ACEITOS.contains(declarado))
            throw new RegraNegocioException("Formato não aceito: envie JPG, PNG ou WEBP");

        byte[] dados;
        try (InputStream in = f.getInputStream()) {
            dados = in.readNBytes((int) tamanhoMaximo + 1);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (dados.length > tamanhoMaximo) throw new RegraNegocioException("Foto passa do tamanho máximo");
        String tipo = detectarTipo(dados);
        if (tipo == null) throw new RegraNegocioException("O arquivo não é uma imagem JPG, PNG ou WEBP válida");

        String chave = UUID.randomUUID() + "." + TIPOS.get(tipo);
        try {
            Files.createDirectories(base);
            Path tmp = Files.createTempFile(base, ".up-", ".tmp");
            Files.write(tmp, dados);
            Files.move(tmp, resolver(chave), StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            log.error("Falha ao gravar anexo em {}", base, e);
            throw new IllegalStateException("Falha ao gravar o anexo");
        }
        return new Arquivo(chave, tipo, dados.length, sha256(dados));
    }

    public byte[] ler(String chave) {
        try {
            return Files.readAllBytes(resolver(chave));
        } catch (NoSuchFileException e) {
            return null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public void apagar(String chave) {
        try {
            Files.deleteIfExists(resolver(chave));
        } catch (IOException | RuntimeException e) {
            log.warn("Não foi possível apagar o anexo {}", chave);
        }
    }

    /** Só aceita chaves geradas por nós e garante que o caminho final fica dentro do diretório base. */
    private Path resolver(String chave) {
        if (chave == null || !CHAVE.matcher(chave).matches()) throw new IllegalArgumentException("chave de anexo inválida");
        Path p = base.resolve(chave).normalize();
        if (!p.startsWith(base)) throw new IllegalArgumentException("chave de anexo inválida");
        return p;
    }

    /** Assinatura ("magic bytes") do arquivo. */
    static String detectarTipo(byte[] d) {
        if (d.length >= 3 && (d[0] & 0xFF) == 0xFF && (d[1] & 0xFF) == 0xD8 && (d[2] & 0xFF) == 0xFF) return "image/jpeg";
        if (d.length >= 8 && (d[0] & 0xFF) == 0x89 && d[1] == 'P' && d[2] == 'N' && d[3] == 'G'
                && d[4] == 0x0D && d[5] == 0x0A && d[6] == 0x1A && d[7] == 0x0A) return "image/png";
        if (d.length >= 12 && d[0] == 'R' && d[1] == 'I' && d[2] == 'F' && d[3] == 'F'
                && d[8] == 'W' && d[9] == 'E' && d[10] == 'B' && d[11] == 'P') return "image/webp";
        return null;
    }

    /** Nome original só para exibição: sem caminho, sem caracteres de controle, até 150 caracteres. */
    public static String nomeSeguro(String original) {
        if (original == null || original.isBlank()) return "foto";
        String n = original.replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}\"<>|*?:]", "_").trim();
        if (n.isEmpty()) n = "foto";
        return n.length() > 150 ? n.substring(n.length() - 150) : n;
    }

    private static String sha256(byte[] d) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(d));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
