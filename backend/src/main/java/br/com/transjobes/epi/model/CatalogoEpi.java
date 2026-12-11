package br.com.transjobes.epi.model;

import jakarta.persistence.*;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

/**
 * Item do "Book de EPIs" da Rumo: referência de CA, validade e códigos SAP para o cadastro do estoque.
 * O id é o ID do item no book (não é gerado aqui), o que permite reimportar o book sem duplicar itens.
 */
@Entity
@Table(name = "catalogo_epi")
@Getter @Setter @NoArgsConstructor
public class CatalogoEpi {

    @Id
    private Long id;

    @Column(nullable = false, length = 60)
    private String tipo;

    @Column(nullable = false, length = 255)
    private String epi;

    @Column(name = "nome_sap", nullable = false, length = 255)
    private String nomeSap;

    @Column(length = 20)
    private String ca;

    /** Todos os CAs, separados por "/". */
    @Column(length = 120)
    private String cas;

    @Column(name = "exige_ca", nullable = false)
    private Boolean exigeCa = true;

    @Column(name = "validade_ca")
    private LocalDate validadeCa;

    /** Códigos SAP Ferrovia, separados por "/". */
    @Column(name = "sap_ferrovia", length = 120)
    private String sapFerrovia;

    @Column(name = "fabricante_ref", length = 255)
    private String fabricanteRef;

    @Column(name = "periodicidade_troca_dias")
    private Integer periodicidadeTrocaDias;

    @Column(name = "codigo_barras", unique = true, length = 64)
    private String codigoBarras;

    @Column(nullable = false)
    private Boolean ativo = true;

    @Column(name = "atualizado_em", nullable = false)
    private LocalDateTime atualizadoEm;

    @PrePersist
    @PreUpdate
    void carimbar() {
        atualizadoEm = LocalDateTime.now();
    }

    public List<String> listaCas() {
        return separar(cas);
    }

    public List<String> listaSap() {
        return separar(sapFerrovia);
    }

    public static List<String> separar(String s) {
        return s == null || s.isBlank() ? List.of() : Arrays.stream(s.split("/")).map(String::trim).filter(x -> !x.isEmpty()).toList();
    }

    public boolean caVencido(LocalDate hoje) {
        return validadeCa != null && validadeCa.isBefore(hoje);
    }
}
