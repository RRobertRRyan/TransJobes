package br.com.transjobes.epi.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/** Usuário que acessa o sistema (RBAC – RNF.008). */
@Entity
@Table(name = "usuario")
@Getter @Setter @NoArgsConstructor
public class Usuario {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 120)
    private String nome;

    @Column(nullable = false, unique = true, length = 120)
    private String email;

    @Column(name = "senha_hash", nullable = false, length = 100)
    private String senhaHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Perfil perfil = Perfil.ALMOXARIFE;

    @Column(nullable = false)
    private Boolean ativo = true;

    @Column(name = "ultimo_acesso")
    private LocalDateTime ultimoAcesso;

    /**
     * ADMIN: gestor/planejador (tudo, inclusive autorizar contingência) · ALMOXARIFE: estoque e retiradas ·
     * MANUTENCAO: técnico/planejador (OS e reservas) · SOLICITANTE: abre OS e solicita materiais sem reservar ·
     * CONSULTA: somente leitura.
     */
    public enum Perfil {
        ADMIN, ALMOXARIFE, MANUTENCAO, SOLICITANTE, CONSULTA;

        /** Pode gerar reserva de estoque diretamente (sem aprovação). */
        public boolean podeReservar() { return this == ADMIN || this == ALMOXARIFE || this == MANUTENCAO; }
    }
}
