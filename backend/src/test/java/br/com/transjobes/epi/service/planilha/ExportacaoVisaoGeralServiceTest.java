package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.DashboardDTO.Alerta;
import br.com.transjobes.epi.dto.DashboardDTO.ItemRanking;
import br.com.transjobes.epi.dto.DashboardDTO.SerieMensal;
import br.com.transjobes.epi.dto.DashboardDTO.VisaoGeral;
import br.com.transjobes.epi.service.DashboardService;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class ExportacaoVisaoGeralServiceTest {

    DashboardService dashboard = mock(DashboardService.class);
    ExportacaoVisaoGeralService service = new ExportacaoVisaoGeralService(dashboard);

    static final LocalDate INI = LocalDate.of(2026, 1, 1), FIM = LocalDate.of(2026, 2, 28);

    VisaoGeral dados() {
        var cats = List.of(new ItemRanking(null, "=HYPERLINK(\"http://x\")", 3, new BigDecimal("75.50")),
                new ItemRanking(null, "Luvas; nitrílicas", 1, new BigDecimal("24.50")));
        return new VisaoGeral(new BigDecimal("1000.00"), new BigDecimal("100.00"), new BigDecimal("25.0"), 4, 1, 2, 1,
                List.of(new SerieMensal("2026-01", BigDecimal.TEN, new BigDecimal("60.00"), BigDecimal.ZERO, 2, 1),
                        new SerieMensal("2026-02", BigDecimal.ZERO, new BigDecimal("40.00"), BigDecimal.ONE, 0, 2)),
                List.of(new ItemRanking(1L, "Bota", 2, new BigDecimal("60.00"))),
                cats,
                List.of(new Alerta("CA", "CA 123 de Bota vence em 2026-03-01", "B-1", 1L, "@Bota", "ALTA", 3, 2,
                        "123", LocalDate.of(2026, 3, 1))),
                List.of(new SerieMensal("2025-11", BigDecimal.ZERO, new BigDecimal("30.00"), BigDecimal.ZERO, 0, 1),
                        new SerieMensal("2025-12", BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0, 0)),
                List.of(new ItemRanking(null, "Luvas; nitrílicas", 1, new BigDecimal("49.00"))));
    }

    @Test
    void xlsxTemUmaAbaPorBlocoComFiltrosENeutralizaFormulas() throws Exception {
        when(dashboard.visaoGeral(INI, FIM, "Luvas", null)).thenReturn(dados());

        var a = service.exportar(INI, FIM, "Luvas", null, "xlsx");

        assertThat(a.extensao()).isEqualTo("xlsx");
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(a.bytes()))) {
            assertThat(wb.getSheetName(0)).isEqualTo("Resumo");
            assertThat(wb.getSheet("Tendência")).isNotNull();
            assertThat(wb.getSheet("Top EPIs")).isNotNull();
            Sheet resumo = wb.getSheet("Resumo");
            assertThat(resumo.getRow(0).getCell(0).getStringCellValue())
                    .contains("Período: 01/01/2026 a 28/02/2026").contains("Categoria: Luvas");
            Sheet tend = wb.getSheet("Tendência");
            assertThat(tend.getRow(2).getCell(0).getStringCellValue()).isEqualTo("01/2026");
            assertThat(tend.getRow(2).getCell(6).getStringCellValue()).isEqualTo("11/2025");
            assertThat(tend.getRow(2).getCell(7).getNumericCellValue()).isEqualTo(30.0);
            Sheet cats = wb.getSheet("Categorias");
            assertThat(cats.getRow(2).getCell(0).getCellType()).isEqualTo(CellType.STRING);
            assertThat(cats.getRow(2).getCell(0).getStringCellValue()).startsWith("'=HYPERLINK");
            assertThat(cats.getRow(2).getCell(3).getNumericCellValue()).isEqualTo(75.5); // % do total
            assertThat(cats.getRow(3).getCell(5).getNumericCellValue()).isEqualTo(-50.0); // 24,50 vs 49,00
            Sheet alertas = wb.getSheet("Alertas");
            assertThat(alertas.getRow(2).getCell(0).getStringCellValue()).isEqualTo("Alto");
            assertThat(alertas.getRow(2).getCell(3).getStringCellValue()).isEqualTo("'@Bota");
        }
    }

    @Test
    void csvParaExcelPtBrComSecoesSeparadorPontoEVirgulaESemFormulas() {
        when(dashboard.visaoGeral(any(), any(), any(), any())).thenReturn(dados());

        var a = service.exportar(INI, FIM, null, "Equipe X", "CSV");
        String csv = new String(a.bytes(), StandardCharsets.UTF_8);

        assertThat(a.extensao()).isEqualTo("csv");
        assertThat(csv).startsWith("﻿");
        assertThat(csv).contains("Equipe: Equipe X");
        assertThat(csv).contains("Custo de EPIs entregues (R$);100;");
        assertThat(csv).contains("01/2026;60;10;0;1;2;11/2025;30");
        // texto com ";" vai entre aspas; fórmula sai com apóstrofo
        assertThat(csv).contains("\"Luvas; nitrílicas\";24,5;1;24,5;49;-50");
        assertThat(csv).contains("\"'=HYPERLINK(\"\"http://x\"\")\"");
        assertThat(csv).contains("Alto;CA;B-1;'@Bota;3;2;123;01/03/2026;");
        assertThat(csv).doesNotContain("\n=").doesNotContain(";=").doesNotContain(";@");
        verify(dashboard).visaoGeral(INI, FIM, null, "Equipe X");
    }
}
