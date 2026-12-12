package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.PlanilhaDTO.ErroLinha;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import br.com.transjobes.epi.repository.frota.VeiculoRepository;
import br.com.transjobes.epi.service.frota.VeiculoService;
import jakarta.validation.Validation;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ImportacaoPlanilhaServiceTest {

    EpiRepository epiRepo = mock(EpiRepository.class);
    FuncionarioRepository funcRepo = mock(FuncionarioRepository.class);
    MovimentacaoRepository movRepo = mock(MovimentacaoRepository.class);
    UsuarioRepository usuarioRepo = mock(UsuarioRepository.class);
    EpiService epiService = mock(EpiService.class);
    FuncionarioService funcionarioService = mock(FuncionarioService.class);
    MovimentacaoService movService = mock(MovimentacaoService.class);
    VeiculoRepository veiculoRepo = mock(VeiculoRepository.class);
    VeiculoService veiculoService = mock(VeiculoService.class);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    ImportacaoPlanilhaService service;

    Epi luva;

    @BeforeEach
    void setUp() {
        when(txManager.getTransaction(any())).thenReturn(new SimpleTransactionStatus());
        service = new ImportacaoPlanilhaService(epiRepo, funcRepo, movRepo, usuarioRepo, epiService, funcionarioService,
                movService, veiculoRepo, veiculoService, Validation.buildDefaultValidatorFactory().getValidator(), txManager, 5, 5000);
        luva = new Epi();
        luva.setId(1L);
        luva.setCodigo("EPI-01");
        luva.setDescricao("Luva");
        luva.setAtivo(true);
        when(epiRepo.findByCodigoIgnoreCase(anyString())).thenReturn(List.of());
        when(epiRepo.findByCodigoIgnoreCase(argThat(s -> s != null && s.equalsIgnoreCase("EPI-01")))).thenReturn(List.of(luva));
        when(usuarioRepo.setoresDeEncarregados()).thenReturn(List.of("Equipe Inocência - MS"));
        when(funcRepo.findByMatricula(anyString())).thenReturn(Optional.empty());
    }

    /** Monta um .xlsx: a 1ª linha é o cabeçalho; valores String, Double, Boolean, LocalDate ou "=FÓRMULA". */
    static byte[] xlsx(Object[]... linhas) throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            Sheet s = wb.createSheet("Dados");
            java.util.Set<Cell> semValor = new java.util.HashSet<>();
            CellStyle data = wb.createCellStyle();
            data.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
            for (int i = 0; i < linhas.length; i++) {
                Row r = s.createRow(i);
                for (int j = 0; j < linhas[i].length; j++) {
                    Object v = linhas[i][j];
                    if (v == null) continue;
                    Cell c = r.createCell(j);
                    if (v instanceof Double d) c.setCellValue(d);
                    else if (v instanceof Boolean b) c.setCellValue(b);
                    else if (v instanceof LocalDate d) { c.setCellValue(d); c.setCellStyle(data); }
                    else if (v instanceof String str && str.startsWith("=FORMULA:")) c.setCellFormula(str.substring(9));
                    else if (v instanceof String str && str.startsWith("=RAW:")) { c.setCellFormula(str.substring(5)); semValor.add(c); }
                    else c.setCellValue(v.toString());
                }
            }
            // calcula e grava o valor das fórmulas (como o Excel faz ao salvar)
            for (Row r : s) for (Cell c : r) {
                if (c.getCellType() == CellType.FORMULA && !semValor.contains(c))
                    wb.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(c);
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    static Object[] l(Object... v) { return v; }

    static List<String> textos(List<ErroLinha> erros) { return erros.stream().map(ErroLinha::texto).toList(); }

    // ------------------------------------------------------------------ entradas

    @Test
    void entradasGravaValidasEListaErrosPorLinha() throws Exception {
        String hoje = LocalDate.now().format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String amanha = LocalDate.now().plusDays(1).format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        byte[] arq = xlsx(
                l("Data *", "Código do item *", "Quantidade *", "Valor unitário (R$)", "Nota fiscal / documento *", "Fornecedor", "Observações"),
                l(LocalDate.now(), "EPI-01", 10d, "12,90", "NF 100", "=Fornecedor malicioso", null),   // 2: ok (texto neutralizado)
                l(hoje, "epi-01", "abc", null, "NF 101", null, null),                                  // 3: quantidade inválida
                l(hoje, "NAO-EXISTE", 5d, null, "NF 102", null, null),                                 // 4: item inexistente
                l(amanha, "EPI-01", 5d, null, "NF 103", null, null),                                   // 5: data futura
                l(null, null, null, null, null, null, null),                                           // 6: vazia (ignorada)
                l(hoje, "EPI-01", 3d, "-1", "NF 100", null, null),                                     // 7: duplicada + valor negativo
                l(hoje, "EPI-01", "=FORMULA:2*3", null, "NF 104", null, null));                        // 8: ok (valor da fórmula)

        var r = service.importar(ModeloPlanilha.ENTRADAS, "entradas.xlsx", arq);

        assertThat(r.totalLinhas()).isEqualTo(6);
        assertThat(r.importadas()).isEqualTo(2);
        assertThat(textos(r.erros())).containsExactly(
                "Linha 3: Quantidade inválida: \"abc\" (use um número inteiro)",
                "Linha 4: item com código NAO-EXISTE não encontrado no estoque (cadastre o item antes)",
                "Linha 5: Data " + amanha + " está no futuro",
                "Linha 7: Valor unitário (R$) inválido: -1 (não pode ser negativo)",
                "Linha 7: Entrada do item EPI-01 com o documento NF 100 repetido no arquivo (já aparece na linha 2)");
        var cap = ArgumentCaptor.forClass(MovimentacaoDTO.Request.class);
        verify(movService, times(2)).criar(cap.capture());
        assertThat(cap.getAllValues().get(0).fornecedor()).isEqualTo("Fornecedor malicioso");
        assertThat(cap.getAllValues().get(0).valorUnitario()).isEqualByComparingTo("12.90");
        assertThat(cap.getAllValues().get(1).quantidade()).isEqualTo(6);
        assertThat(r.avisos()).anyMatch(a -> a.startsWith("1 valor(es) de texto"));
    }

    @Test
    void entradaJaLancadaNoBancoEhRecusada() throws Exception {
        when(movRepo.existsByTipoAndEpiIdAndDocumentoIgnoreCase(any(), eq(1L), eq("NF 9"))).thenReturn(true);
        byte[] arq = xlsx(l("Data", "Código do item", "Quantidade", "Nota fiscal / documento"),
                l(LocalDate.now(), "EPI-01", 1d, "NF 9"));
        var r = service.importar(ModeloPlanilha.ENTRADAS, "e.xlsx", arq);
        assertThat(r.importadas()).isZero();
        assertThat(textos(r.erros())).containsExactly("Linha 2: a entrada do documento NF 9 para o item EPI-01 já foi lançada");
        verifyNoInteractions(movService);
    }

    @Test
    void formulaSemValorCalculadoNaoViraZero() throws Exception {
        byte[] arq = xlsx(l("Data", "Código do item", "Quantidade", "Nota fiscal / documento"),
                l(LocalDate.now(), "EPI-01", "=RAW:1+1", "NF 1"));
        var r = service.importar(ModeloPlanilha.ENTRADAS, "e.xlsx", arq);
        assertThat(r.importadas()).isZero();
        assertThat(r.erros().get(0).mensagem()).contains("Quantidade: a célula tem fórmula");
    }

    @Test
    void falhaNaGravacaoDesfazTudo() throws Exception {
        when(movService.criar(any())).thenReturn(null).thenThrow(new RegraNegocioException("saldo travado"));
        byte[] arq = xlsx(l("Data", "Código do item", "Quantidade", "Nota fiscal / documento"),
                l(LocalDate.now(), "EPI-01", 1d, "NF 1"), l(LocalDate.now(), "EPI-01", 1d, "NF 2"));
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ENTRADAS, "e.xlsx", arq))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Nenhuma linha foi gravada. Linha 3: saldo travado");
        verify(txManager).rollback(any());
    }

    // ------------------------------------------------------------------ estoque

    @Test
    void estoqueCriaAtualizaEValida() throws Exception {
        when(epiRepo.existsByDescricaoIgnoreCaseAndIdNot(eq("Bota"), anyLong())).thenReturn(true);
        byte[] arq = xlsx(
                l("Código *", "Descrição *", "Categoria *", "CA", "Validade do CA", "Estoque mínimo *", "Estoque máximo *", "Valor unitário (R$) *", "Coluna extra"),
                l("EPI-01", "Luva", "Proteção das Mãos", "123", "31/12/2027", 5d, 20d, 10d, "x"),  // atualiza (id 1)
                l("EPI-02", "Capacete", "Proteção da Cabeça", null, null, 2d, 10d, "R$ 45,00", null), // cria
                l("EPI-03", "Óculos", "Proteção dos Olhos", null, null, 10d, 5d, 8d, null),         // máx < mín
                l("EPI-04", "Bota", "Calçado", null, null, -1d, 5d, 8d, null),                     // negativo + descrição existente
                l("EPI-02", "Outro", "Calçado", null, "99/99/2027", 1d, 2d, null, null));           // código repetido, data e valor
        var r = service.importar(ModeloPlanilha.ESTOQUE, "estoque.xlsx", arq);

        assertThat(r.criadas()).isEqualTo(1);
        assertThat(r.atualizadas()).isEqualTo(1);
        verify(epiService).atualizar(eq(1L), any(EpiDTO.Request.class));
        verify(epiService).criar(argThat(q -> q.codigo().equals("EPI-02") && q.valorUnitario().compareTo(new BigDecimal("45.00")) == 0));
        assertThat(textos(r.erros())).containsExactly(
                "Linha 4: estoque máximo (5) menor que o estoque mínimo (10)",
                "Linha 5: Estoque mínimo inválido: -1 (não pode ser negativo)",
                "Linha 5: já existe outro item com a descrição \"Bota\"",
                "Linha 6: Validade do CA inválida: \"99/99/2027\" (use dd/mm/aaaa)",
                "Linha 6: Valor unitário (R$) é obrigatório",
                "Linha 6: Código EPI-02 repetido no arquivo (já aparece na linha 3)");
        assertThat(r.avisos()).anyMatch(a -> a.contains("Coluna extra"));
    }

    // ------------------------------------------------------------------ estoque: planilha operacional

    /** .xlsx com várias abas (nome → linhas), na ordem dada. */
    static byte[] xlsxAbas(Object... abaELinhas) throws Exception {
        try (Workbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            CellStyle formatoData = wb.createCellStyle();
            formatoData.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));
            for (int a = 0; a < abaELinhas.length; a += 2) {
                Sheet s = wb.createSheet((String) abaELinhas[a]);
                Object[][] linhas = (Object[][]) abaELinhas[a + 1];
                for (int i = 0; i < linhas.length; i++) {
                    Row r = s.createRow(i);
                    for (int j = 0; j < linhas[i].length; j++) {
                        Object v = linhas[i][j];
                        if (v == null) continue;
                        if (v instanceof Double d) r.createCell(j).setCellValue(d);
                        else if (v instanceof LocalDate d) {
                            Cell c = r.createCell(j);
                            c.setCellValue(d);
                            c.setCellStyle(formatoData); // como o Excel grava uma data digitada
                        }
                        else r.createCell(j).setCellValue(v.toString());
                    }
                }
            }
            wb.write(out);
            return out.toByteArray();
        }
    }

    static Object[][] linhas(Object[]... l) { return l; }

    Epi bota;

    /** Estrutura de um controle de expedição: painel, título na linha 1, cabeçalho na linha 2, valor total da NF. */
    byte[] expedicao() throws Exception {
        luva.setCategoria("Proteção das Mãos");
        luva.setValorUnitario(BigDecimal.ZERO);
        bota = new Epi();
        bota.setId(2L);
        bota.setCodigo("7");
        bota.setDescricao("Botina de Segurança");
        bota.setCategoria("Calçado");
        bota.setCa("999");
        bota.setValorUnitario(new BigDecimal("80.00"));
        bota.setObservacoes("cadastro manual");
        bota.setAtivo(true);
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(bota, luva));
        when(epiRepo.todosCodigos()).thenReturn(List.of("EPI-01", "7", "48", "ANTIGO"));
        return xlsxAbas(
                "Dashboard", linhas(l(null, "Transjobes – Indicadores"), l("SUM de Valor_NF", 823.87)),
                "Recebimentos", linhas(
                        l(null, null, "Controle Recebimento"),
                        l("Data_Recebimento", "Item", "Qtd_Solicitada", "Qtd_Recebida", "Numero_NF", "Valor_NF", "Observacoes", "Centro_Custo"),
                        l(LocalDate.of(2025, 11, 26), "Disco De Corte 20mm x 6mm", 100d, 40d, 288689d, 237.32, null, "Almoxarifado"),
                        l(LocalDate.of(2025, 11, 27), "  disco de corte  20MM X 6MM ", 50d, 10d, 288700d, 60d, "2ª remessa", "Almoxarifado"),
                        l(LocalDate.of(2025, 11, 28), "LUVA", 3d, 3d, null, 30d, "NF 1", "Torno"),
                        l(LocalDate.of(2025, 11, 28), "Silicone PU", 2d, "a confirmar", null, 40.68, null, null),
                        l(LocalDate.of(2025, 11, 29), "Botina de segurança", 1d, 1d, null, 95d, "outra obs", null),
                        l(LocalDate.of(2025, 11, 30), null, 1d, 1d, null, 10d, null, null)),
                "Compras Diretas", linhas(
                        l(null, "Controle de Compras Diretas"),
                        l("Data Compra", "Fornecedor", "Item/Descrição", "QTD", "Valor Total (R$)", "Observações"),
                        l(LocalDate.of(2025, 9, 24), "Auto peças", "Registro fêmea 1/4", 2d, 38d, "Torno")));
    }

    @Test
    void estoqueFlexivelDetectaAbaCabecalhoEConsolida() throws Exception {
        byte[] arq = expedicao();
        var v = service.validar(ModeloPlanilha.ESTOQUE, "Expedicao.xlsx", arq);
        assertThat(v.aba()).isEqualTo("Recebimentos");
        assertThat(v.abas()).containsExactly("Dashboard", "Recebimentos", "Compras Diretas");
        assertThat(v.totalLinhas()).isEqualTo(6);
        assertThat(v.novas()).isEqualTo(2);           // disco e silicone
        assertThat(v.complementacoes()).isEqualTo(1); // luva: valor zerado
        assertThat(v.consolidadas()).isEqualTo(1);    // disco repetido
        assertThat(v.semAlteracao()).isEqualTo(1);    // botina: tudo preenchido à mão
        assertThat(v.atualizacoes()).isZero();
        assertThat(textos(v.erros())).containsExactly("Linha 8: Descrição é obrigatório");
        verifyNoInteractions(epiService);

        var r = service.importar(ModeloPlanilha.ESTOQUE, "Expedicao.xlsx", arq);
        assertThat(r.criadas()).isEqualTo(2);
        assertThat(r.complementadas()).isEqualTo(1);
        assertThat(r.consolidadas()).isEqualTo(1);
        assertThat(r.importadas()).isEqualTo(3);

        var novos = ArgumentCaptor.forClass(EpiDTO.Request.class);
        verify(epiService, times(2)).criar(novos.capture());
        var disco = novos.getAllValues().get(0);
        assertThat(disco.codigo()).isEqualTo("49"); // próximo número depois do maior código numérico
        assertThat(disco.descricao()).isEqualTo("Disco De Corte 20mm x 6mm");
        assertThat(disco.categoria()).isEqualTo("Geral");
        assertThat(disco.valorUnitario()).isEqualByComparingTo("5.93"); // 237,32 ÷ 40 recebidas (não as 100 pedidas)
        assertThat(disco.observacoes()).isEqualTo("2ª remessa");         // veio da linha repetida
        assertThat(disco.estoqueMinimo()).isZero();
        assertThat(disco.estoqueMaximo()).isZero();
        var silicone = novos.getAllValues().get(1);
        assertThat(silicone.codigo()).isEqualTo("50");
        assertThat(silicone.valorUnitario()).isEqualByComparingTo("0"); // quantidade não numérica: sem divisão

        // existente: só os campos vazios/zerados; categoria, código e descrição do cadastro ficam
        var compl = ArgumentCaptor.forClass(EpiDTO.Request.class);
        verify(epiService).atualizar(eq(1L), compl.capture());
        assertThat(compl.getValue().codigo()).isEqualTo("EPI-01");
        assertThat(compl.getValue().descricao()).isEqualTo("Luva");
        assertThat(compl.getValue().categoria()).isEqualTo("Proteção das Mãos");
        assertThat(compl.getValue().valorUnitario()).isEqualByComparingTo("10.00");
        assertThat(compl.getValue().observacoes()).isEqualTo("NF 1");
        assertThat(compl.getValue().codigoBarras()).isNull(); // null = mantém
        assertThat(compl.getValue().catalogoId()).isNull();
        verify(epiService, never()).atualizar(eq(2L), any());

        assertThat(r.avisos()).anyMatch(a -> a.contains("aba \"Recebimentos\" (cabeçalho na linha 2)"))
                .anyMatch(a -> a.contains("2 item(ns) sem código receberam código automático (49 a 50)"))
                .anyMatch(a -> a.contains("não muda o saldo"));
    }

    @Test
    void estoqueFlexivelLeAAbaEscolhida() throws Exception {
        byte[] arq = expedicao();
        var r = service.importar(ModeloPlanilha.ESTOQUE, "Expedicao.xlsx", arq, "compras diretas");
        assertThat(r.aba()).isEqualTo("Compras Diretas");
        verify(epiService).criar(argThat(q -> q.descricao().equals("Registro fêmea 1/4")
                && q.valorUnitario().compareTo(new BigDecimal("19.00")) == 0 && q.observacoes().equals("Torno")));

        assertThatThrownBy(() -> service.validar(ModeloPlanilha.ESTOQUE, "Expedicao.xlsx", arq, "Inexistente"))
                .hasMessageContaining("A aba \"Inexistente\" não existe no arquivo");
        assertThatThrownBy(() -> service.validar(ModeloPlanilha.ESTOQUE, "Expedicao.xlsx", arq, "Dashboard"))
                .hasMessageContaining("Coluna obrigatória não encontrada no cabeçalho: Descrição (aceita também Item, Produto, Item/Descrição)");
    }

    @Test
    void estoqueFlexivelCodigoDaPlanilhaECodigoConflitante() throws Exception {
        when(epiRepo.findByAtivoTrueOrderByDescricaoAsc()).thenReturn(List.of(luva));
        byte[] arq = xlsx(
                l("Código", "Produto", "Valor unitário (R$)", "Categoria"),
                l("EPI-01", "Luva nova descrição", 12d, "Outra"),  // pelo código: existente, valor zerado → completa
                l("X-1", "Capacete", 30d, "Proteção da Cabeça"),
                l("X-2", "capacete", 31d, null),                    // mesma descrição com outro código
                l(null, "Capacete", 29d, null));                    // repetida sem código → consolida
        var r = service.importar(ModeloPlanilha.ESTOQUE, "e.xlsx", arq);
        assertThat(r.criadas()).isEqualTo(1);
        assertThat(r.complementadas()).isEqualTo(1);
        assertThat(r.consolidadas()).isEqualTo(1);
        verify(epiService).criar(argThat(q -> q.codigo().equals("X-1") && q.valorUnitario().compareTo(new BigDecimal("30.00")) == 0
                && q.categoria().equals("Proteção da Cabeça")));
        verify(epiService).atualizar(eq(1L), argThat(q -> q.descricao().equals("Luva") && q.valorUnitario().compareTo(new BigDecimal("12.00")) == 0));
        assertThat(textos(r.erros())).containsExactly("Linha 4: a descrição \"capacete\" já aparece na linha 3 com o código X-1");
    }

    @Test
    void cabecalhoSemDescricaoRecusaOArquivo() throws Exception {
        byte[] arq = xlsx(l("Código", "Quantidade"), l("1", 2d));
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "e.xlsx", arq))
                .isInstanceOfSatisfying(RegraNegocioException.class, e ->
                        assertThat(e.getCampos()).containsEntry("colunasFaltando", "Descrição"));
    }

    // ------------------------------------------------------------------ colaboradores (CSV)

    @Test
    void colaboradoresViaCsvComCpfEEquipe() {
        when(funcRepo.cpfEmUso(eq("111.444.777-35"), any(), anyLong())).thenReturn(true);
        String csv = """
                Matrícula;Nome;CPF;Cargo;Setor / equipe;Data de admissão;Ativo
                1001;Maria;529.982.247-25;Operadora;equipe inocencia - ms;15/03/2024;Sim
                1002;José;123.456.789-00;Ajudante;;;
                1003;Ana;111.444.777-35;Ajudante;;;talvez
                "1004";"Silva; João";;Motorista;Escritório;01/01/2020;Não
                """;
        var r = service.importar(ModeloPlanilha.COLABORADORES, "colab.csv", csv.getBytes(StandardCharsets.UTF_8));

        assertThat(r.criadas()).isEqualTo(2);
        var cap = ArgumentCaptor.forClass(FuncionarioDTO.Request.class);
        verify(funcionarioService, times(2)).criar(cap.capture());
        assertThat(cap.getAllValues().get(0).setor()).isEqualTo("Equipe Inocência - MS"); // vínculo com a equipe oficial
        assertThat(cap.getAllValues().get(0).cpf()).isEqualTo("529.982.247-25");
        assertThat(cap.getAllValues().get(1).nome()).isEqualTo("Silva; João");
        assertThat(cap.getAllValues().get(1).ativo()).isFalse();
        assertThat(textos(r.erros())).containsExactly(
                "Linha 3: CPF inválido: \"123.456.789-00\"",
                "Linha 4: Ativo inválido: \"talvez\" (use Sim ou Não)",
                "Linha 4: CPF 111.444.777-35 já cadastrado para outro colaborador");
    }

    // ------------------------------------------------------------------ validação do arquivo

    @Test
    void recusaArquivoComExtensaoFalsaOuBinario() {
        byte[] html = "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "planilha.xlsx", html))
                .hasMessageContaining("não é uma planilha .xlsx válida");
        byte[] pdf = "%PDF-1.7 ...".getBytes(StandardCharsets.UTF_8);
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "planilha.csv", pdf))
                .hasMessageContaining("não é um CSV");
        byte[] ole = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, 0, 0, 0, 0};
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "antigo.xlsx", ole))
                .hasMessageContaining("formato antigo (.xls) ou protegido por senha");
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "x.exe", new byte[]{1, 2}))
                .hasMessageContaining("Envie um arquivo .xlsx ou .csv");
        byte[] zipQualquer = {0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4, 5, 6};
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "x.xlsx", zipQualquer))
                .hasMessageContaining("inválido, corrompido");
        assertThatThrownBy(() -> service.importar(ModeloPlanilha.ESTOQUE, "x.xlsx", new byte[6 * 1024 * 1024]))
                .hasMessageContaining("limite de 5 MB");
    }

    // ------------------------------------------------------------------ conferência antes de importar

    @Test
    void validarContaNovosEAtualizadosSemGravarNada() {
        var existente = new br.com.transjobes.epi.model.Funcionario();
        existente.setId(7L);
        existente.setAtivo(true);
        when(funcRepo.findByMatricula("1002")).thenReturn(Optional.of(existente));
        String csv = """
                Matrícula;Nome;Cargo;Setor / equipe
                1001;Maria;Operadora;equipe inocencia - ms
                1002;José;Ajudante;
                1003;Ana;;Escritório
                1004;Pedro;Motorista;Escritorio
                1005;Rui;Motorista;Equipe Nova
                """;
        var r = service.validar(ModeloPlanilha.COLABORADORES, "colab.csv", csv.getBytes(StandardCharsets.UTF_8));

        assertThat(r.totalLinhas()).isEqualTo(5);
        assertThat(r.validas()).isEqualTo(4);
        assertThat(r.novas()).isEqualTo(3);
        assertThat(r.atualizacoes()).isEqualTo(1);
        assertThat(textos(r.erros())).singleElement().asString().startsWith("Linha 4: Cargo");
        // equipe com grafia diferente é corrigida; as que não existem viram aviso (linhas com erro não contam)
        assertThat(r.avisos()).anySatisfy(a -> assertThat(a)
                .startsWith("2 colaborador(es) com equipe que não corresponde a nenhum encarregado")
                .contains("\"Escritorio\" (1)", "\"Equipe Nova\" (1)"));
        verifyNoInteractions(funcionarioService);
        verify(txManager, never()).getTransaction(any());
    }

    @Test
    void validarApontaColunasObrigatoriasFaltando() throws Exception {
        byte[] arq = xlsx(l("Matrícula", "Pessoa"), l("1", "x"));
        assertThatThrownBy(() -> service.validar(ModeloPlanilha.COLABORADORES, "c.xlsx", arq))
                .isInstanceOfSatisfying(RegraNegocioException.class, e ->
                        assertThat(e.getCampos()).containsEntry("colunasFaltando", "Nome|Cargo"));
    }

    @Test
    void semEncarregadosCadastradosNaoAvisaEquipe() {
        when(usuarioRepo.setoresDeEncarregados()).thenReturn(List.of());
        String csv = "Matrícula;Nome;Cargo;Setor / equipe" + System.lineSeparator() + "1;Ana;Motorista;Qualquer";
        var r = service.validar(ModeloPlanilha.COLABORADORES, "c.csv", csv.getBytes(StandardCharsets.UTF_8));
        assertThat(r.avisos()).noneMatch(a -> a.contains("encarregado"));
    }
}
