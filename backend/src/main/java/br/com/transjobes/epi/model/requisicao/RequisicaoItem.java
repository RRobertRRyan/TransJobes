package br.com.transjobes.epi.model.requisicao;

import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Movimentacao;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;

@Entity
@Table(name = "requisicao_item")
@Getter @Setter @NoArgsConstructor
public class RequisicaoItem {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "requisicao_id")
    private RequisicaoMaterial requisicao;

    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(name = "epi_id")
    private Epi epi;

    @Column(nullable = false)
    private Integer quantidade;

    /** Preço congelado no momento da retirada (o cadastro do EPI pode mudar depois). */
    @Column(name = "valor_unitario", precision = 12, scale = 2)
    private BigDecimal valorUnitario;

    /** Saída (ENTREGA) gerada na retirada. */
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "movimentacao_id")
    private Movimentacao movimentacao;

    public RequisicaoItem(Epi epi, int quantidade) {
        this.epi = epi;
        this.quantidade = quantidade;
    }
}
