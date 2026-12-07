package br.com.transjobes.epi.model.biometria;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Trilha de auditoria das operações biométricas e das retiradas (inclusive falhas e contingências).
 * Guarda só IDs (sem FK mapeada) para que o log nunca impeça a exclusão/anonimização de cadastros.
 */
@Entity
@Table(name = "biometria_log")
@Getter @Setter @NoArgsConstructor
public class BiometriaLog {

    public enum Evento { CADASTRO, REVOGACAO, RETIRADA_FACIAL, RETIRADA_CONTINGENCIA }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "data_hora", nullable = false)
    private LocalDateTime dataHora = LocalDateTime.now();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private Evento evento;

    @Column(nullable = false)
    private Boolean sucesso;

    @Column(name = "funcionario_id")
    private Long funcionarioId;

    @Column(name = "requisicao_id")
    private Long requisicaoId;

    @Column(name = "usuario_id")
    private Long usuarioId;

    @Column(name = "supervisor_id")
    private Long supervisorId;

    @Column(precision = 5, scale = 4)
    private BigDecimal score;

    @Column(precision = 6, scale = 4)
    private BigDecimal distancia;

    @Column(length = 255)
    private String motivo;

    @Column(length = 45)
    private String ip;
}
