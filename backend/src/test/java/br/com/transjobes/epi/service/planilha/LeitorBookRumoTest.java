package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.CatalogoEpiDTO.Importado;
import br.com.transjobes.epi.exception.RegraNegocioException;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Leitura direta do "BOOK DE EPIS - RUMO x TRANSJOBES.xlsx". Os casos de conversão são os MESMOS de
 * scripts/book-epis/test_converter_book.py (as regras dos dois lados precisam continuar iguais).
 */
class LeitorBookRumoTest {

    private static final String[] CABECALHO = {"ID", "Tipo", "EPI", "NÚMERO DO CA", "NOME NO SAP", "INDICAÇÃO",
            "FABRICANTE: REF", "SAP FERROVIA", "VALIDADE CA", "DIAS PARA VENCER", "Periodicidade de Troca (Dias)"};

    /** Monta um .xlsx em memória: cada linha é um array de valores (String, Double, LocalDateTime ou null). */
    private static byte[] xlsx(String aba, String[] cabecalho, Object[]... linhas) throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            if (!aba.equals("Planilha1")) wb.createSheet("Instruções").createRow(0).createCell(0).setCellValue("leia-me");
            Sheet s = wb.createSheet(aba);
            CellStyle data = wb.createCellStyle();
            data.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
            Row h = s.createRow(0);
            for (int i = 0; i < cabecalho.length; i++) h.createCell(i).setCellValue(cabecalho[i]);
            for (int r = 0; r < linhas.length; r++) {
                Row row = s.createRow(r + 1);
                for (int c = 0; c < linhas[r].length; c++) {
                    Object v = linhas[r][c];
                    if (v == null) continue;
                    Cell cell = row.createCell(c);
                    if (v instanceof Number n) cell.setCellValue(n.doubleValue());
                    else if (v instanceof LocalDateTime dt) { cell.setCellValue(dt); cell.setCellStyle(data); }
                    else cell.setCellValue(String.valueOf(v));
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    private static Object[] linha(Object id, String tipo, String epi, Object ca, String sap, Object sapFerrovia, Object validade) {
        return new Object[]{id, tipo, epi, ca, sap, "indicação", "FAB: REF  1", sapFerrovia, validade, null, 30.0};
    }

    @Test
    void leAAbaDoBookEConverteComoOScript() throws Exception {
        byte[] b = xlsx(LeitorBookRumo.ABA_PADRAO, CABECALHO,
                linha(621.0, "Auditiva", "Abafador  VS110D\nDielétrico", "43580", "PROTETOR AURIC/VS110D", "148399", "07/05/2029"),
                linha(73.0, "Membros Superiores", "Luva tam M", "13801 - 21572", "LUVA M", "120307/144992", "45951"),
                linha(10.0, "Auditiva", " Espuma ", "NA", null, 121529.0, "36526"),
                linha(11.0, "Olhos e Face", "Óculos", 43581.0, "OCULOS", "Em elaboração", LocalDateTime.of(2027, 3, 1, 0, 0)),
                linha(12.0, "Corpo", "Data inválida", "1", "X", "1", "31/02/2027"),
                linha(null, "Corpo", "Sem ID", "1", "X", "1", null),
                linha(621.0, "Auditiva", "ID repetido", "1", "X", "1", null));
        var leitura = LeitorBookRumo.ler("BOOK DE EPIS - RUMO x TRANSJOBES.xlsx", b, 5 << 20, 5000);
        assertThat(leitura.aba()).isEqualTo("query (34)");
        assertThat(leitura.descartadas()).isEqualTo(2);
        assertThat(leitura.avisos()).anyMatch(a -> a.contains("ID 621 repetido"));

        List<Importado> itens = leitura.itens();
        Importado abafador = itens.get(0);
        assertThat(abafador.id()).isEqualTo(621L);
        assertThat(abafador.epi()).isEqualTo("Abafador VS110D Dielétrico");
        assertThat(abafador.ca()).isEqualTo("43580");
        assertThat(abafador.validadeCa()).isEqualTo("2029-05-07");
        assertThat(abafador.fabricanteRef()).isEqualTo("FAB: REF 1");
        assertThat(abafador.periodicidadeTrocaDias()).isEqualTo(30);
        assertThat(abafador.codigoBarras()).isEmpty();

        Importado luva = itens.get(1);
        assertThat(luva.tipo()).isEqualTo("Membros superiores");
        assertThat(luva.cas()).containsExactly("13801", "21572");
        assertThat(luva.sapFerrovia()).containsExactly("120307", "144992");
        assertThat(luva.validadeCa()).isEqualTo("2025-10-21");            // série do Excel em texto

        Importado espuma = itens.get(2);
        assertThat(espuma.epi()).isEqualTo("Espuma");
        assertThat(espuma.nomeSap()).isEqualTo("Espuma");
        assertThat(espuma.exigeCa()).isFalse();
        assertThat(espuma.validadeCa()).isNull();                           // sem CA não tem validade (e 36526 é marcador)
        assertThat(espuma.sapFerrovia()).containsExactly("121529");         // número sem ",0"

        Importado oculos = itens.get(3);
        assertThat(oculos.tipo()).isEqualTo("Olhos e face");
        assertThat(oculos.ca()).isEqualTo("43581");                         // CA numérico vira texto sem ",0"
        assertThat(oculos.sapFerrovia()).isEmpty();                         // "Em elaboração"
        assertThat(oculos.validadeCa()).isEqualTo("2027-03-01");            // célula de data

        assertThat(itens.get(4).validadeCa()).isNull();                     // 31/02/2027
    }

    @Test
    void usaAPrimeiraAbaComAsColunasQuandoNaoHaQuery34() throws Exception {
        byte[] b = xlsx("Book atualizado", CABECALHO, linha(1.0, "Auditiva", "Protetor", "1", "P", "1", "01/01/2030"));
        var leitura = LeitorBookRumo.ler("book.xlsx", b, 5 << 20, 5000);
        assertThat(leitura.aba()).isEqualTo("Book atualizado");
        assertThat(leitura.itens()).hasSize(1);
    }

    @Test
    void recusaPlanilhaSemAsColunasDoBook() throws Exception {
        byte[] b = xlsx("Planilha1", new String[]{"Código", "Descrição", "Saldo"}, new Object[]{"1", "Luva", 3.0});
        assertThatThrownBy(() -> LeitorBookRumo.ler("estoque.xlsx", b, 5 << 20, 5000))
                .isInstanceOf(RegraNegocioException.class)
                .hasMessageContaining("faltam as colunas ID, EPI, NÚMERO DO CA");
    }

    @Test
    void recusaArquivoQueNaoEXlsxDeVerdade() {
        assertThatThrownBy(() -> LeitorBookRumo.ler("book.xlsx", "ID;EPI\n1;Luva".getBytes(), 5 << 20, 5000))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining(".xlsx");
        assertThatThrownBy(() -> LeitorBookRumo.ler("book.csv", "ID;EPI".getBytes(), 5 << 20, 5000))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining(".xlsx");
    }

    @Test
    void regrasDeTextoEDataIguaisAoScript() {
        assertThat(LeitorBookRumo.texto("  Luva   de\nraspa ")).isEqualTo("Luva de raspa");
        // espaço não separável (U+00A0) do SharePoint: no book real, o CA " 9992" de 7 itens
        assertThat(LeitorBookRumo.listaCodigos(" 9992")).containsExactly("9992");
        assertThat(LeitorBookRumo.texto("BOLSA PARA BRIGADISTA ")).isEqualTo("BOLSA PARA BRIGADISTA");
        for (Object v : new Object[]{null, Double.NaN, "", "NA", "N/A", "Na", " n/a ", "Em elaboração", "-"})
            assertThat(LeitorBookRumo.texto(v)).as(String.valueOf(v)).isNull();
        assertThat(LeitorBookRumo.dataValidade("07/05/2029")).isEqualTo(LocalDate.of(2029, 5, 7));
        assertThat(LeitorBookRumo.dataValidade(45951.0)).isEqualTo(LocalDate.of(2025, 10, 21));
        assertThat(LeitorBookRumo.dataValidade("36526")).isNull();
        assertThat(LeitorBookRumo.dataValidade("NA")).isNull();
        assertThat(LeitorBookRumo.listaCodigos("32069 / 26098")).containsExactly("32069", "26098");
        assertThat(LeitorBookRumo.listaCodigos("41100/41101/41100")).containsExactly("41100", "41101");
        assertThat(LeitorBookRumo.listaCodigos("15140/34598")).containsExactly("15140", "34598");
        assertThat(LeitorBookRumo.tipoPadrao("Respiratória")).isEqualTo("Respiratória");
    }
}
