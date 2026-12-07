package br.com.transjobes.epi.model.biometria;

import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Usuario;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * Template biométrico facial do funcionário (dado pessoal sensível – LGPD art. 5º, II e art. 11).
 * <ul>
 *   <li>Guarda apenas o descritor numérico (128 floats), nunca a imagem do rosto.</li>
 *   <li>O descritor é cifrado em repouso (AES-256-GCM) por {@link DescritorFacialConverter}.</li>
 *   <li>Fica em tabela própria, sem relacionamento mapeado a partir de {@link Funcionario},
 *       para não ser carregado por acidente nem serializado em respostas da API.</li>
 * </ul>
 */
@Entity
@Table(name = "funcionario_biometria")
@Getter @Setter @NoArgsConstructor
public class FuncionarioBiometria {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "funcionario_id", unique = true)
    private Funcionario funcionario;

    @Convert(converter = DescritorFacialConverter.class)
    @Column(name = "descritor_cifrado", nullable = false, columnDefinition = "TEXT")
    private float[] descritor;

    @Column(nullable = false, length = 40)
    private String modelo;

    @Column(nullable = false)
    private Integer amostras;

    @Column(name = "pin_hash", length = 100)
    private String pinHash;

    @Column(name = "consentimento_em", nullable = false)
    private LocalDateTime consentimentoEm;

    @Column(name = "consentimento_versao", nullable = false, length = 20)
    private String consentimentoVersao;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "registrado_por_id")
    private Usuario registradoPor;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    @PreUpdate
    void preUpdate() { atualizadoEm = LocalDateTime.now(); }
}
