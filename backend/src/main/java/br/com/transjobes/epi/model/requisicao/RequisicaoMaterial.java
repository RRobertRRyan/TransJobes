package br.com.transjobes.epi.model.requisicao;

import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.model.frota.OrdemServico;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Requisição de materiais/peças/EPIs feita pelo gestor dentro de uma OS.
 * Enquanto AGUARDANDO_RETIRADA, as quantidades ficam reservadas no estoque (epi.saldo_reservado).
 * Na retirada, o colaborador se autentica (facial ou contingência) e as saídas são geradas.
 */
@Entity
@Table(name = "requisicao_material")
@Getter @Setter @NoArgsConstructor
public class RequisicaoMaterial {

    /**
     * SOLICITADA: pedida por um SOLICITANTE, aguarda aprovação (sem reserva) ·
     * AGUARDANDO_RETIRADA: aprovada, itens reservados · RETIRADO: baixado no almoxarifado (imutável) ·
     * CANCELADA: reserva liberada · REJEITADA: solicitação recusada na análise.
     */
    public enum Status { SOLICITADA, AGUARDANDO_RETIRADA, RETIRADO, CANCELADA, REJEITADA }

    /** ENTREGA: primeira entrega/necessidade nova · TROCA: substituição de EPI desgastado/danificado. */
    public enum Tipo { ENTREGA, TROCA }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** NULL = solicitação de equipe feita por um encarregado (sem OS da frota). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ordem_servico_id")
    private OrdemServico ordemServico;

    /** Equipe/setor do pedido: escopo do encarregado e base da justificativa de saídas por equipe. */
    @Column(length = 80)
    private String setor;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Tipo tipo = Tipo.ENTREGA;

    /** Fotos do estado do EPI (evidência da troca). */
    @OneToMany(mappedBy = "requisicao", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<RequisicaoAnexo> anexos = new ArrayList<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.AGUARDANDO_RETIRADA;

    /** Colaborador autorizado a retirar. NULL = qualquer funcionário ativo com biometria cadastrada. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "funcionario_autorizado_id")
    private Funcionario funcionarioAutorizado;

    @Column(length = 255)
    private String observacoes;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "criado_por_id")
    private Usuario criadoPor;

    @Column(name = "criado_em", nullable = false, updatable = false)
    private LocalDateTime criadoEm;

    @OneToMany(mappedBy = "requisicao", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id")
    private List<RequisicaoItem> itens = new ArrayList<>();

    // ------------------------------------------------ retirada
    @Column(name = "retirado_em")
    private LocalDateTime retiradoEm;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "retirado_por_id")
    private Funcionario retiradoPor;

    @Enumerated(EnumType.STRING)
    @Column(name = "metodo_validacao", length = 15)
    private MetodoValidacao metodoValidacao;

    @Column(name = "score_biometrico", precision = 5, scale = 4)
    private BigDecimal scoreBiometrico;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "atendido_por_id")
    private Usuario atendidoPor;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "autorizado_por_id")
    private Usuario autorizadoPor;

    @Column(length = 255)
    private String justificativa;

    @Column(name = "valor_total", precision = 14, scale = 2)
    private BigDecimal valorTotal;

    @Column(name = "cancelado_em")
    private LocalDateTime canceladoEm;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancelado_por_id")
    private Usuario canceladoPor;

    /** Motivo do cancelamento ou da rejeição. */
    @Column(name = "motivo_cancelamento", length = 255)
    private String motivoCancelamento;

    // ------------------------------------------------ análise (solicitações de perfil SOLICITANTE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "analisado_por_id")
    private Usuario analisadoPor;

    @Column(name = "analisado_em")
    private LocalDateTime analisadoEm;

    // ------------------------------------------------ última alteração de itens
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "atualizado_por_id")
    private Usuario atualizadoPor;

    @Column(name = "atualizado_em")
    private LocalDateTime atualizadoEm;

    @PrePersist
    void prePersist() { criadoEm = LocalDateTime.now(); }

    public void adicionarItem(RequisicaoItem item) {
        item.setRequisicao(this);
        itens.add(item);
    }

    public void adicionarAnexo(RequisicaoAnexo a) {
        a.setRequisicao(this);
        anexos.add(a);
    }

    /** OS ausente (pedido de equipe) ou ainda aberta. */
    public boolean isOsAbertaOuSemOs() { return ordemServico == null || ordemServico.isAberta(); }

    public boolean isPendente() { return status == Status.AGUARDANDO_RETIRADA; }

    /** Itens ainda podem ser alterados (nada foi baixado do estoque). */
    public boolean isEditavel() { return status == Status.SOLICITADA || status == Status.AGUARDANDO_RETIRADA; }
}
