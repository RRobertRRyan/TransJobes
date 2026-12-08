package br.com.transjobes.epi.model.requisicao;

import br.com.transjobes.epi.model.Usuario;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Foto anexada a uma requisição (ex.: estado do EPI a ser trocado). Aqui ficam só os metadados; o arquivo fica no
 * armazenamento privado (ArmazenamentoAnexos), sob um nome aleatório, e só é servido por endpoint autenticado.
 */
@Entity
@Table(name = "requisicao_anexo")
@Getter @Setter @NoArgsConstructor
public class RequisicaoAnexo {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "requisicao_id")
    private RequisicaoMaterial requisicao;

    @Column(name = "nome_original", nullable = false, length = 150)
    private String nomeOriginal;

    @Column(name = "content_type", nullable = false, length = 30)
    private String contentType;

    @Column(name = "chave_armazenamento", nullable = false, unique = true, length = 80)
    private String chaveArmazenamento;

    @Column(name = "tamanho_bytes", nullable = false)
    private Long tamanhoBytes;

    @Column(nullable = false, length = 64, columnDefinition = "char(64)")
    private String sha256;

    @Column(name = "enviado_em", nullable = false)
    private LocalDateTime enviadoEm;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "enviado_por_id")
    private Usuario enviadoPor;
}
