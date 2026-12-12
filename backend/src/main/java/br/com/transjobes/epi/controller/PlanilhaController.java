package br.com.transjobes.epi.controller;

import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.dto.PlanilhaDTO;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.service.planilha.ExportacaoPlanilhaService;
import br.com.transjobes.epi.service.planilha.ExportacaoVisaoGeralService;
import br.com.transjobes.epi.service.planilha.ImportacaoMultiplaService;
import br.com.transjobes.epi.service.planilha.ImportacaoPlanilhaService;
import br.com.transjobes.epi.service.planilha.ModeloPlanilha;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Importação e exportação de planilhas (.xlsx) de estoque, colaboradores e movimentações.
 *
 * <pre>
 * GET  /api/planilhas/{estoque|colaboradores|entradas}/modelo     planilha modelo
 * POST /api/planilhas/{estoque|colaboradores|entradas}/importar   multipart, parte "arquivo" (.xlsx ou .csv) e "aba" opcional
 * GET  /api/planilhas/estoque/exportar?busca&categoria&status
 * GET  /api/planilhas/colaboradores/exportar?busca&cargo&ativo&setor
 * GET  /api/planilhas/movimentacoes/exportar?inicio&fim&tipos&epiId&funcionarioId&categoria&busca&setor&encarregadoId
 * GET  /api/planilhas/visao-geral/exportar?inicio&fim&categoria&setor&formato=xlsx|csv
 * GET  /api/planilhas/encarregados                                 opções do filtro "encarregado"
 * </pre>
 *
 * <b>Autorização (dupla):</b> somente o almoxarifado (ADMIN ou ALMOXARIFE, o "admin/almoxarifado"). A regra está aqui
 * no {@code @PreAuthorize} de toda a classe E na {@code SecurityConfig} (/api/planilhas/**). O ENCARREGADO recebe 403
 * em todos estes endpoints: os relatórios têm valores (R$), fornecedores e CPF.
 */
@RestController
@RequestMapping("/api/planilhas")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('ADMIN','ALMOXARIFE')")
public class PlanilhaController {

    static final MediaType XLSX = MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final ImportacaoPlanilhaService importacao;
    private final ImportacaoMultiplaService importacaoMultipla;
    private final ObjectMapper json;
    private final ExportacaoPlanilhaService exportacao;
    private final ExportacaoVisaoGeralService exportacaoVisaoGeral;

    static final MediaType CSV = MediaType.parseMediaType("text/csv;charset=UTF-8");

    /**
     * Prévia da importação com vários destinos: cada aba vai para Funcionários, Estoque, Entradas ou Veículos pelas
     * colunas. {@code destinos}: JSON com a lista de destinos marcados (ausente = padrão); {@code rotas}: JSON
     * {"aba": ["estoque", ...]} com a escolha do usuário para cada aba (lista vazia = ignorar).
     */
    @PostMapping(value = "/analisar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PlanilhaDTO.AnaliseMultipla analisar(@RequestPart("arquivo") MultipartFile arquivo,
                                                @RequestParam(required = false) String destinos,
                                                @RequestParam(required = false) String rotas,
                                                @RequestParam(required = false) String origem) {
        return importacaoMultipla.analisar(arquivo, lista(destinos), mapa(rotas), origem);
    }

    /** Grava os destinos marcados numa transação só (mesmos parâmetros da prévia). */
    @PostMapping(value = "/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PlanilhaDTO.AnaliseMultipla importarVarios(@RequestPart("arquivo") MultipartFile arquivo,
                                                      @RequestParam(required = false) String destinos,
                                                      @RequestParam(required = false) String rotas,
                                                      @RequestParam(required = false) String origem) {
        return importacaoMultipla.importar(arquivo, lista(destinos), mapa(rotas), origem);
    }

    private List<String> lista(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return json.readValue(valor, new TypeReference<List<String>>() {});
        } catch (Exception e) {
            throw new RegraNegocioException("Parâmetro \"destinos\" inválido.");
        }
    }

    private Map<String, List<String>> mapa(String valor) {
        if (valor == null || valor.isBlank()) return null;
        try {
            return json.readValue(valor, new TypeReference<Map<String, List<String>>>() {});
        } catch (Exception e) {
            throw new RegraNegocioException("Parâmetro \"rotas\" inválido.");
        }
    }

    @GetMapping("/{modulo}/modelo")
    public ResponseEntity<byte[]> modelo(@PathVariable String modulo) {
        ModeloPlanilha m = modelo(modulo, true);
        return arquivo(exportacao.modelo(m), m.arquivoModelo() + ".xlsx");
    }

    @PostMapping(value = "/{modulo}/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PlanilhaDTO.ResultadoImportacao importar(@PathVariable String modulo, @RequestPart("arquivo") MultipartFile arquivo,
                                                    @RequestParam(required = false) String aba) {
        return importacao.importar(modelo(modulo, true), arquivo, aba);
    }

    /** Confere o arquivo como a importação faria, sem gravar nada. */
    @PostMapping(value = "/{modulo}/validar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public PlanilhaDTO.ResultadoValidacao validar(@PathVariable String modulo, @RequestPart("arquivo") MultipartFile arquivo,
                                                  @RequestParam(required = false) String aba) {
        return importacao.validar(modelo(modulo, true), arquivo, aba);
    }

    @GetMapping("/estoque/exportar")
    public ResponseEntity<byte[]> exportarEstoque(@RequestParam(required = false) String busca,
                                                  @RequestParam(required = false) String categoria,
                                                  @RequestParam(required = false) StatusEstoque status) {
        return arquivo(exportacao.estoque(busca, categoria, status), "estoque-" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/colaboradores/exportar")
    public ResponseEntity<byte[]> exportarColaboradores(@RequestParam(required = false) String busca,
                                                        @RequestParam(required = false) String cargo,
                                                        @RequestParam(required = false) Boolean ativo,
                                                        @RequestParam(required = false) String setor) {
        return arquivo(exportacao.colaboradores(busca, cargo, ativo, setor), "colaboradores-" + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/movimentacoes/exportar")
    public ResponseEntity<byte[]> exportarMovimentacoes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) List<TipoMovimentacao> tipos,
            @RequestParam(required = false) Long epiId,
            @RequestParam(required = false) Long funcionarioId,
            @RequestParam(required = false) String categoria,
            @RequestParam(required = false) String busca,
            @RequestParam(required = false) String setor,
            @RequestParam(required = false) Long encarregadoId) {
        var filtro = new MovimentacaoFiltro(inicio, fim, tipos, epiId, funcionarioId, categoria, busca);
        boolean entradas = tipos != null && tipos.size() == 1 && tipos.get(0) == TipoMovimentacao.ENTRADA;
        return arquivo(exportacao.movimentacoes(filtro, setor, encarregadoId),
                (entradas ? "entradas-" : "movimentacoes-") + LocalDate.now() + ".xlsx");
    }

    @GetMapping("/visao-geral/exportar")
    public ResponseEntity<byte[]> exportarVisaoGeral(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate inicio,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fim,
            @RequestParam(required = false) String categoria,
            @RequestParam(required = false) String setor,
            @RequestParam(defaultValue = "xlsx") String formato) {
        var a = exportacaoVisaoGeral.exportar(inicio, fim, categoria, setor, formato);
        return arquivo(a.bytes(), "visao-geral-" + LocalDate.now() + "." + a.extensao(), a.extensao().equals("csv") ? CSV : XLSX);
    }

    @GetMapping("/encarregados")
    public List<PlanilhaDTO.EncarregadoResumo> encarregados() {
        return exportacao.encarregados();
    }

    private static ModeloPlanilha modelo(String slug, boolean obrigatorio) {
        ModeloPlanilha m = ModeloPlanilha.doSlug(slug);
        // OS, diário, revisões e entregas só entram pela importação com vários destinos (/api/planilhas/importar)
        if (m != null && m.soImportacaoGeral()) m = null;
        if (m == null && obrigatorio) throw new RecursoNaoEncontradoException("Modelo de planilha", slug);
        return m;
    }

    private static ResponseEntity<byte[]> arquivo(byte[] bytes, String nome) {
        return arquivo(bytes, nome, XLSX);
    }

    private static ResponseEntity<byte[]> arquivo(byte[] bytes, String nome, MediaType tipo) {
        return ResponseEntity.ok()
                .contentType(tipo)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(nome, StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(bytes);
    }
}
