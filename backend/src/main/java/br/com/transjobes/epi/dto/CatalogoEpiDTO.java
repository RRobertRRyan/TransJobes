package br.com.transjobes.epi.dto;

import br.com.transjobes.epi.model.CatalogoEpi;
import br.com.transjobes.epi.model.Epi;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.List;

/** Catálogo de EPIs do Book Rumo: busca, importação do epis.json e código de barras. */
public final class CatalogoEpiDTO {

    private CatalogoEpiDTO() {}

    /** EPI do estoque já vinculado ao item do book. */
    public record EpiVinculado(Long id, String codigo, String descricao) {
        public static EpiVinculado of(Epi e) {
            return new EpiVinculado(e.getId(), e.getCodigo(), e.getDescricao());
        }
    }

    public record Item(
            Long id, String tipo, String epi, String nomeSap, String ca, List<String> cas, boolean exigeCa,
            LocalDate validadeCa, boolean caVencido, List<String> sapFerrovia, String fabricanteRef,
            Integer periodicidadeTrocaDias, String codigoBarras, List<EpiVinculado> estoque) {

        public static Item of(CatalogoEpi c, LocalDate hoje, List<EpiVinculado> estoque) {
            return new Item(c.getId(), c.getTipo(), c.getEpi(), c.getNomeSap(), c.getCa(), c.listaCas(),
                    Boolean.TRUE.equals(c.getExigeCa()), c.getValidadeCa(), c.caVencido(hoje), c.listaSap(),
                    c.getFabricanteRef(), c.getPeriodicidadeTrocaDias(), c.getCodigoBarras(), estoque);
        }
    }

    /** Um item do epis.json gerado por scripts/book-epis/converter_book.py (campos extras são ignorados). */
    public record Importado(
            Long id, String tipo, String epi, String nomeSap, String ca, List<String> cas, Boolean exigeCa,
            String validadeCa, List<String> sapFerrovia, String fabricanteRef, Integer periodicidadeTrocaDias,
            String codigoBarras) {}

    /**
     * Resumo da importação do book.
     * @param origem             "planilha, aba \"query (34)\"" ou "epis.json"
     * @param descartadas        linhas sem ID/nome do EPI ou com ID repetido
     * @param caVencendo         dentro de caValido: vence em até 90 dias
     * @param codigosPreservados itens que já tinham código de barras e continuam com ele
     * @param codigosTransferidos códigos passados de um ID que saiu do book para o ID novo do mesmo produto (chave reserva)
     * @param codigosBarrasMantidos códigos do sistema mantidos no lugar de um código diferente vindo do arquivo
     * @param estoqueRevinculado EPIs do estoque revinculados ao ID novo (chave reserva)
     */
    public record ResultadoImportacao(String origem, int total, int novos, int atualizados, int desativados, int descartadas,
                                      int caValido, int caVencendo, int caVencido, int caSemValidade, int semCa,
                                      int codigosPreservados, int codigosTransferidos, int codigosBarrasMantidos,
                                      int estoqueRevinculado, List<String> avisos) {}

    public record CodigoBarrasRequest(@Size(max = 64) String codigoBarras) {}

    public record Resumo(long itens, long comCodigoBarras) {}
}
