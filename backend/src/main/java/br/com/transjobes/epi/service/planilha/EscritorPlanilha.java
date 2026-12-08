package br.com.transjobes.epi.service.planilha;

import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.streaming.SXSSFSheet;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Gera .xlsx formatado (streaming, para relatórios grandes): cabeçalho destacado e congelado, filtro automático,
 * largura das colunas pelo conteúdo e formatos de número, moeda (R$) e data. Todo texto passa por
 * {@link PlanilhaUtil#sanitizarExportacao(String)} (proteção contra formula injection).
 */
public final class EscritorPlanilha implements AutoCloseable {

    public enum Tipo { TEXTO, INTEIRO, DECIMAL, MOEDA, DATA, DATA_HORA }

    public record Col(String titulo, Tipo tipo, boolean destaque) {
        public Col(String titulo, Tipo tipo) { this(titulo, tipo, false); }
    }

    private final SXSSFWorkbook wb = new SXSSFWorkbook(200);
    private final CellStyle cab, cabDestaque, texto, inteiro, decimal, moeda, data, dataHora, total, totalMoeda, totalInteiro, titulo;

    public EscritorPlanilha() {
        wb.setCompressTempFiles(true);
        DataFormat f = wb.createDataFormat();
        Font negrito = wb.createFont();
        negrito.setBold(true);
        Font branco = wb.createFont();
        branco.setBold(true);
        branco.setColor(IndexedColors.WHITE.getIndex());

        cab = wb.createCellStyle();
        cab.setFont(branco);
        cab.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
        cab.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        cab.setAlignment(HorizontalAlignment.CENTER);
        cab.setVerticalAlignment(VerticalAlignment.CENTER);
        cab.setWrapText(true);
        cab.setBorderBottom(BorderStyle.THIN);

        cabDestaque = wb.createCellStyle();
        cabDestaque.cloneStyleFrom(cab);
        cabDestaque.setFillForegroundColor(IndexedColors.DARK_RED.getIndex());

        texto = wb.createCellStyle();
        texto.setVerticalAlignment(VerticalAlignment.TOP);
        inteiro = estilo(f, "0");
        decimal = estilo(f, "#,##0.00");
        moeda = estilo(f, "\"R$\" #,##0.00");
        data = estilo(f, "dd/mm/yyyy");
        dataHora = estilo(f, "dd/mm/yyyy hh:mm");

        total = wb.createCellStyle();
        total.setFont(negrito);
        total.setBorderTop(BorderStyle.THIN);
        totalMoeda = wb.createCellStyle();
        totalMoeda.cloneStyleFrom(total);
        totalMoeda.setDataFormat(f.getFormat("\"R$\" #,##0.00"));
        totalInteiro = wb.createCellStyle();
        totalInteiro.cloneStyleFrom(total);
        totalInteiro.setDataFormat(f.getFormat("#,##0"));

        titulo = wb.createCellStyle();
        Font grande = wb.createFont();
        grande.setBold(true);
        grande.setFontHeightInPoints((short) 13);
        titulo.setFont(grande);
    }

    private CellStyle estilo(DataFormat f, String formato) {
        CellStyle s = wb.createCellStyle();
        s.setDataFormat(f.getFormat(formato));
        s.setVerticalAlignment(VerticalAlignment.TOP);
        return s;
    }

    public Aba aba(String nome, List<Col> colunas) {
        return new Aba(nome, colunas);
    }

    public byte[] bytes() {
        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void close() {
        try {
            wb.close(); // também apaga os arquivos temporários do streaming
        } catch (IOException ignored) {
            // nada a fazer
        }
    }

    public final class Aba {
        private final SXSSFSheet sheet;
        private final List<Col> colunas;
        private final int[] larguras;
        private int proxima = 0;
        private int primeiraDados;
        private int ultimaDados = -1;

        private Aba(String nome, List<Col> colunas) {
            this.sheet = wb.createSheet(org.apache.poi.ss.util.WorkbookUtil.createSafeSheetName(nome));
            this.colunas = colunas;
            this.larguras = new int[colunas.size()];
        }

        /** Linha de título acima do cabeçalho (ex.: "Período: 01/12/2026 a 31/12/2026"). Chamar antes de {@link #cabecalho()}. */
        public Aba titulo(String texto) {
            Row r = sheet.createRow(proxima++);
            Cell c = r.createCell(0);
            c.setCellValue(PlanilhaUtil.sanitizarExportacao(texto));
            c.setCellStyle(titulo);
            return this;
        }

        public Aba cabecalho() {
            Row r = sheet.createRow(proxima);
            r.setHeightInPoints(30);
            for (int i = 0; i < colunas.size(); i++) {
                Cell c = r.createCell(i);
                c.setCellValue(colunas.get(i).titulo());
                c.setCellStyle(colunas.get(i).destaque() ? cabDestaque : cab);
                larguras[i] = Math.max(larguras[i], Math.min(colunas.get(i).titulo().length(), 24));
            }
            sheet.createFreezePane(0, proxima + 1);
            proxima++;
            primeiraDados = proxima;
            return this;
        }

        public void linha(Object... valores) {
            ultimaDados = proxima;
            Row r = sheet.createRow(proxima++);
            for (int i = 0; i < colunas.size() && i < valores.length; i++) escrever(r.createCell(i), colunas.get(i).tipo(), valores[i], i);
        }

        private void escrever(Cell c, Tipo tipo, Object v, int i) {
            if (v == null) return;
            if (v instanceof Number n && tipo != Tipo.TEXTO) {
                c.setCellValue(n instanceof BigDecimal b ? b.doubleValue() : n.doubleValue());
                c.setCellStyle(tipo == Tipo.MOEDA ? moeda : tipo == Tipo.DECIMAL ? decimal : inteiro);
                larguras[i] = Math.max(larguras[i], tipo == Tipo.MOEDA ? 14 : 8);
            } else if (v instanceof LocalDate d) {
                c.setCellValue(d);
                c.setCellStyle(data);
                larguras[i] = Math.max(larguras[i], 11);
            } else if (v instanceof LocalDateTime d) {
                c.setCellValue(d);
                c.setCellStyle(dataHora);
                larguras[i] = Math.max(larguras[i], 16);
            } else if (v instanceof Boolean b) {
                c.setCellValue(b ? "Sim" : "Não");
                larguras[i] = Math.max(larguras[i], 4);
            } else {
                String s = PlanilhaUtil.sanitizarExportacao(v.toString());
                c.setCellValue(s);
                c.setCellStyle(texto);
                larguras[i] = Math.max(larguras[i], s.length());
            }
        }

        /** Linha de total com SOMA nas colunas indicadas (fórmulas geradas pelo próprio sistema). */
        public void total(String rotulo, int... colunasSomadas) {
            if (proxima == primeiraDados) return;
            Row r = sheet.createRow(proxima);
            for (int i = 0; i < colunas.size(); i++) r.createCell(i).setCellStyle(total);
            r.getCell(0).setCellValue(rotulo);
            for (int col : colunasSomadas) {
                String letra = CellReference.convertNumToColString(col);
                Cell c = r.getCell(col);
                c.setCellFormula("SUM(" + letra + (primeiraDados + 1) + ":" + letra + proxima + ")");
                c.setCellStyle(colunas.get(col).tipo() == Tipo.MOEDA ? totalMoeda : totalInteiro);
            }
            proxima++;
        }

        /** Modelo: formata a coluna como texto (código, matrícula e CPF não perdem zeros à esquerda). */
        public Aba colunaTexto(int col) {
            CellStyle st = wb.createCellStyle();
            st.setDataFormat(wb.createDataFormat().getFormat("@"));
            sheet.setDefaultColumnStyle(col, st);
            return this;
        }

        /** Modelo: lista suspensa na coluna (linhas 2 a 5001). {@code estrita} recusa valores fora da lista. */
        public Aba lista(int col, List<String> valores, boolean estrita) {
            if (valores.isEmpty()) return this;
            DataValidationHelper h = sheet.getDataValidationHelper();
            DataValidation dv = h.createValidation(h.createExplicitListConstraint(valores.toArray(String[]::new)),
                    new org.apache.poi.ss.util.CellRangeAddressList(primeiraDados, primeiraDados + 4999, col, col));
            dv.setShowErrorBox(estrita);
            dv.setSuppressDropDownArrow(true);
            sheet.addValidationData(dv);
            return this;
        }

        /** Ajusta larguras e liga o filtro automático no cabeçalho. Chamar no fim. */
        public void finalizar() {
            for (int i = 0; i < colunas.size(); i++) sheet.setColumnWidth(i, Math.min(60, Math.max(9, larguras[i] + 3)) * 256);
            if (primeiraDados > 0 && colunas.size() > 0) {
                sheet.setAutoFilter(new CellRangeAddress(primeiraDados - 1, Math.max(primeiraDados, ultimaDados), 0, colunas.size() - 1));
            }
        }
    }
}
