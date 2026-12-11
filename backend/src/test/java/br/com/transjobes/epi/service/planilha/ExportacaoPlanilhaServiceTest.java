package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ExportacaoPlanilhaServiceTest {

    EpiService epiService = mock(EpiService.class);
    UsuarioRepository usuarioRepo = mock(UsuarioRepository.class);
    ExportacaoPlanilhaService service = new ExportacaoPlanilhaService(epiService, mock(FuncionarioService.class),
            mock(MovimentacaoService.class), usuarioRepo);

    @Test
    void estoqueFormatadoENeutralizaFormulas() throws Exception {
        when(epiService.listar(null, "Calçado", null)).thenReturn(List.of(new EpiDTO.Response(1L, "B-1",
                "=HYPERLINK(\"http://malicioso\",\"clique\")", "Calçado", "123", LocalDate.of(2027, 1, 31), 2, 10,
                new BigDecimal("59.90"), 4, 1, 3, new BigDecimal("239.60"), StatusEstoque.OK, false, "@obs", null, null)));

        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.estoque(null, "Calçado", null)))) {
            Sheet s = wb.getSheetAt(0);
            assertThat(s.getRow(0).getCell(0).getStringCellValue()).contains("Categoria: Calçado");
            Row cab = s.getRow(1);
            assertThat(cab.getCell(0).getStringCellValue()).isEqualTo("Código");
            assertThat(cab.getCell(0).getCellStyle().getFillForegroundColor()).isEqualTo(IndexedColors.DARK_TEAL.getIndex());
            Row r = s.getRow(2);
            // texto que viraria fórmula sai com apóstrofo e como TEXTO (nunca como fórmula)
            assertThat(r.getCell(1).getCellType()).isEqualTo(CellType.STRING);
            assertThat(r.getCell(1).getStringCellValue()).startsWith("'=HYPERLINK");
            assertThat(r.getCell(14).getStringCellValue()).isEqualTo("'@obs");
            // números, moeda e data com tipo e formato corretos
            assertThat(r.getCell(10).getNumericCellValue()).isEqualTo(59.90);
            assertThat(r.getCell(10).getCellStyle().getDataFormatString()).contains("R$");
            assertThat(DateUtil.isCellDateFormatted(r.getCell(4))).isTrue();
            assertThat(r.getCell(7).getCellType()).isEqualTo(CellType.NUMERIC);
            // linha de total com SOMA gerada pelo sistema
            assertThat(s.getRow(3).getCell(11).getCellFormula()).isEqualTo("SUM(L3:L3)");
            assertThat(s.getColumnWidth(1)).isGreaterThan(30 * 256);
            assertThat(s.getPaneInformation().isFreezePane()).isTrue();
        }
    }

    @Test
    void modeloTemCabecalhoObrigatorioEInstrucoes() throws Exception {
        when(usuarioRepo.setoresDeEncarregados()).thenReturn(List.of("Equipe Inocência - MS"));
        try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(service.modelo(ModeloPlanilha.COLABORADORES)))) {
            Row cab = wb.getSheetAt(0).getRow(0);
            assertThat(cab.getCell(0).getStringCellValue()).isEqualTo("Matrícula *");
            assertThat(cab.getCell(2).getStringCellValue()).isEqualTo("CPF");
            assertThat(cab.getCell(0).getCellStyle().getFillForegroundColor()).isEqualTo(IndexedColors.DARK_RED.getIndex());
            assertThat(wb.getSheetAt(0).getPhysicalNumberOfRows()).isEqualTo(1); // sem linha de exemplo (não seria importada por engano)
            assertThat(wb.getSheet("Instruções")).isNotNull();
            assertThat(wb.getSheetAt(0).getDataValidations()).hasSize(2); // listas de Setor/equipe e Ativo
        }
    }
}
