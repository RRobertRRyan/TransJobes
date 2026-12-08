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

    /** Equipe sob responsabilidade do ENCARREGADO (ex.: "Equipe Inocência - MS"); filtra o que ele vê. */
    @Column(length = 80)
    private String setor;

    @Column(name = "ultimo_acesso")
    private LocalDateTime ultimoAcesso;

    /**
     * ADMIN: gestor/planejador (tudo, inclusive autorizar contingência) · ALMOXARIFE: estoque e retiradas ·
     * MANUTENCAO: técnico/planejador (OS e reservas) · SOLICITANTE: abre OS e solicita materiais sem reservar ·
     * CONSULTA: somente leitura · ENCARREGADO: solicita EPIs/materiais para a própria equipe (com foto do EPI a
     * trocar), sem acesso a valores, fornecedores, auditoria ou dados de outras equipes.
     */
    public enum Perfil {
        ADMIN, ALMOXARIFE, MANUTENCAO, SOLICITANTE, CONSULTA, ENCARREGADO;

        /** Pode gerar reserva de estoque diretamente (sem aprovação). */
        public boolean podeReservar() { return this == ADMIN || this == ALMOXARIFE || this == MANUTENCAO; }
    }
}
