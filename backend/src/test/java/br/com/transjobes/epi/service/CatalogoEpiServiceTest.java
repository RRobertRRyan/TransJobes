package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.CatalogoEpiDTO.Item;
import br.com.transjobes.epi.dto.CatalogoEpiDTO.ResultadoImportacao;
import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.CatalogoEpi;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.repository.CatalogoEpiRepository;
import br.com.transjobes.epi.repository.EpiRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Book Rumo: busca, importação do epis.json (sem perder códigos de barras) e unicidade do código. */
@ExtendWith(MockitoExtension.class)
class CatalogoEpiServiceTest {

    @Mock CatalogoEpiRepository repo;
    @Mock EpiRepository epiRepo;
    CatalogoEpiService service;

    CatalogoEpi abafador, luva, luvaG, uniforme;

    private static CatalogoEpi item(long id, String epi, String nomeSap, String cas, LocalDate validade, String sap) {
        CatalogoEpi c = new CatalogoEpi();
        c.setId(id); c.setTipo("Auditiva"); c.setEpi(epi); c.setNomeSap(nomeSap);
        c.setCas(cas); c.setCa(cas == null ? null : cas.split("/")[0]); c.setExigeCa(cas != null);
        c.setValidadeCa(validade); c.setSapFerrovia(sap);
        return c;
    }

    @BeforeEach
    void setUp() {
        service = new CatalogoEpiService(repo, epiRepo, new ObjectMapper().findAndRegisterModules(), 5, 5000);
        abafador = item(621, "Abafador Honeywell Verishield VS110D Dielétrico", "PROTETOR AURIC TP CONCH NOTIFIER/VS110D",
                "43580", LocalDate.now().plusYears(2), "148399");
        luva = item(73, "Luva de vaqueta tam M", "LUVA VAQUETA M", "13801/21572", LocalDate.now().minusDays(1), "120307/144992");
        luvaG = item(74, "Luva de vaqueta tam G", "LUVA VAQUETA G", "13801/21572", LocalDate.now().plusDays(30), "120308");
        uniforme = item(339, "Calça operacional 44", "CALCA OPERACIONAL 44", null, null, null);
        luva.setCodigoBarras("7891234567890");
    }

    @Test
    void buscaPorCodigoDeBarrasCaSapEDescricao() {
        when(repo.findByAtivoTrue()).thenReturn(List.of(abafador, luva, luvaG, uniforme));
        when(epiRepo.findByCatalogoIdInAndAtivoTrue(anyCollection())).thenReturn(List.of());

        assertThat(service.buscar("7891234567890")).extracting(Item::id).containsExactly(73L);
        assertThat(service.buscar("43580")).extracting(Item::id).containsExactly(621L);
        // CA secundário acha os dois tamanhos; CA válido vem antes do vencido
        assertThat(service.buscar("21572")).extracting(Item::id).containsExactly(74L, 73L);
        assertThat(service.buscar("144992")).extracting(Item::id).containsExactly(73L);
        // palavras em qualquer ordem, sem acento/caixa
        assertThat(service.buscar("dieletrico abafador")).extracting(Item::id).containsExactly(621L);
        assertThat(service.buscar("4358")).extracting(Item::id).containsExactly(621L); // início do CA
        assertThat(service.buscar("x")).isEmpty();
        assertThat(service.buscar("43580").get(0).caVencido()).isFalse();
        assertThat(service.buscar("7891234567890").get(0).caVencido()).isTrue();
    }

    @Test
    void codigoDeBarrasNormalizaEValida() {
        assertThat(CatalogoEpiService.normalizarCodigoBarras(" 789 1234 567890 ")).isEqualTo("7891234567890");
        assertThat(CatalogoEpiService.normalizarCodigoBarras("  ")).isNull();
        assertThatThrownBy(() -> CatalogoEpiService.normalizarCodigoBarras("=cmd|x")).isInstanceOf(RegraNegocioException.class);
    }

    @Test
    void codigoDeBarrasNaoPodeSerDeOutroItemDoBook() {
        when(repo.findById(621L)).thenReturn(Optional.of(abafador));
        when(repo.findByCodigoBarras("7891234567890")).thenReturn(Optional.of(luva));
        assertThatThrownBy(() -> service.definirCodigoBarras(621L, "7891234567890"))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Luva de vaqueta");
    }

    @Test
    void reimportarAtualizaCaENaoApagaCodigoDeBarras() {
        luva.setValidadeCa(LocalDate.of(2020, 1, 1));
        when(repo.findAll()).thenReturn(new ArrayList<>(List.of(luva, uniforme)));
        String json = """
                [ {"id": 73, "tipo": "Membros superiores", "epi": "  Luva  de vaqueta tam M ", "nomeSap": "LUVA VAQUETA M",
                   "ca": "13801", "cas": ["13801","21572"], "exigeCa": true, "validadeCa": "2029-06-03",
                   "sapFerrovia": ["120307","144992"], "codigoBarras": "1111111111111", "extra": 1},
                  {"id": 900, "tipo": "Auditiva", "epi": "Novo abafador", "ca": "NA", "cas": [], "exigeCa": false,
                   "validadeCa": "2029-01-01", "codigoBarras": ""},
                  {"id": 901, "epi": "Validade errada", "cas": ["1"], "validadeCa": "31/02/2029"},
                  {"id": null, "epi": "Sem ID"} ]
                """;
        ResultadoImportacao r = service.importar("epis.json", json.getBytes(StandardCharsets.UTF_8));

        assertThat(r.novos()).isEqualTo(2);
        assertThat(r.atualizados()).isEqualTo(1);
        assertThat(r.desativados()).isEqualTo(1);           // uniforme saiu do book
        assertThat(r.codigosBarrasMantidos()).isEqualTo(1); // o do arquivo não substitui o cadastrado
        assertThat(uniforme.getAtivo()).isFalse();
        assertThat(luva.getCodigoBarras()).isEqualTo("7891234567890");
        assertThat(luva.getValidadeCa()).isEqualTo(LocalDate.of(2029, 6, 3));
        assertThat(luva.getEpi()).isEqualTo("Luva de vaqueta tam M");
        assertThat(r.avisos()).anyMatch(a -> a.contains("sem ID")).anyMatch(a -> a.contains("31/02/2029"));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CatalogoEpi>> salvos = ArgumentCaptor.forClass(List.class);
        verify(repo).saveAll(salvos.capture());
        CatalogoEpi novo = salvos.getValue().stream().filter(c -> c.getId() == 900L).findFirst().orElseThrow();
        assertThat(novo.getExigeCa()).isFalse();
        assertThat(novo.getValidadeCa()).isNull(); // sem CA não há validade
        assertThat(novo.getCodigoBarras()).isNull();
    }

    @Test
    void importacaoRecusaArquivoQueNaoEJson() {
        assertThatThrownBy(() -> service.importar("book.pdf", "%PDF-1.7".getBytes(StandardCharsets.ISO_8859_1)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining(".xlsx").hasMessageContaining("epis.json");
        assertThatThrownBy(() -> service.importar("book.xlsx", "texto qualquer".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("planilha");
        assertThatThrownBy(() -> service.importar("epis.json", "[ {\"id\": ".getBytes(StandardCharsets.UTF_8)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("JSON válido");
    }

    @Test
    void chaveReservaPassaCodigoEEstoqueParaOIdNovoDoMesmoProduto() {
        // o item 73 (com código de barras e um EPI vinculado) sai do book e volta como ID 800, mesmo nome SAP + CA
        Epi vinculado = new Epi(); vinculado.setId(5L); vinculado.setCatalogoId(73L); vinculado.setAtivo(true);
        when(repo.findAll()).thenReturn(new ArrayList<>(List.of(luva)));
        when(epiRepo.findByCatalogoIdInAndAtivoTrue(anyCollection())).thenReturn(List.of(vinculado));
        String json = """
                [ {"id": 800, "tipo": "Membros superiores", "epi": "Luva de vaqueta M (novo ID)", "nomeSap": "luva  vaqueta m",
                   "ca": "13801", "cas": ["13801","21572"], "validadeCa": "2030-01-01"} ]
                """;
        ResultadoImportacao r = service.importar("epis.json", json.getBytes(StandardCharsets.UTF_8));

        assertThat(r.codigosTransferidos()).isEqualTo(1);
        assertThat(r.estoqueRevinculado()).isEqualTo(1);
        assertThat(r.desativados()).isEqualTo(1);
        assertThat(luva.getCodigoBarras()).isNull();
        assertThat(luva.getAtivo()).isFalse();
        assertThat(vinculado.getCatalogoId()).isEqualTo(800L);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<CatalogoEpi>> salvos = ArgumentCaptor.forClass(List.class);
        verify(repo, times(2)).saveAll(salvos.capture());
        // 1º grava o antigo sem o código (libera a chave única), depois insere o novo com ele
        assertThat(salvos.getAllValues().get(0)).containsExactly(luva);
        assertThat(salvos.getAllValues().get(1).get(0).getCodigoBarras()).isEqualTo("7891234567890");
    }

    @Test
    void chaveReservaNaoAdivinhaQuandoHaMaisDeUmCandidato() {
        CatalogoEpi gemea = item(75, "Luva de vaqueta tam M (2)", "LUVA VAQUETA M", "13801/21572", null, null);
        gemea.setCodigoBarras("7890000000099");
        when(repo.findAll()).thenReturn(new ArrayList<>(List.of(luva, gemea)));
        String json = """
                [ {"id": 800, "epi": "Luva", "nomeSap": "LUVA VAQUETA M", "cas": ["13801"]} ]
                """;
        ResultadoImportacao r = service.importar("epis.json", json.getBytes(StandardCharsets.UTF_8));
        assertThat(r.codigosTransferidos()).isZero();
        assertThat(luva.getCodigoBarras()).isEqualTo("7891234567890");
        verify(epiRepo, never()).findByCatalogoIdInAndAtivoTrue(anyCollection());
    }

    @Test
    void resumoContaSituacaoDosCas() {
        when(repo.findAll()).thenReturn(new ArrayList<>());
        String json = """
                [ {"id": 1, "epi": "A", "cas": ["1"], "validadeCa": "2099-01-01"},
                  {"id": 2, "epi": "B", "cas": ["2"], "validadeCa": "%s"},
                  {"id": 3, "epi": "C", "cas": ["3"], "validadeCa": "2001-01-01"},
                  {"id": 4, "epi": "D", "cas": ["4"]},
                  {"id": 5, "epi": "E", "cas": []} ]
                """.formatted(LocalDate.now().plusDays(10));
        ResultadoImportacao r = service.importar("epis.json", json.getBytes(StandardCharsets.UTF_8));
        assertThat(r.caValido()).isEqualTo(2);
        assertThat(r.caVencendo()).isEqualTo(1);
        assertThat(r.caVencido()).isEqualTo(1);
        assertThat(r.caSemValidade()).isEqualTo(1);
        assertThat(r.semCa()).isEqualTo(1);
        assertThat(r.origem()).isEqualTo("epis.json");
    }

    // ------------------------------------------------------------ cadastro do EPI do estoque

    @Test
    void epiComCodigoDeBarrasDeOutroItemDoBookERecusado() {
        EpiService epis = new EpiService(epiRepo, repo);
        when(repo.findById(621L)).thenReturn(Optional.of(abafador));
        when(epiRepo.findFirstByCodigoBarrasAndIdNot("7891234567890", 0L)).thenReturn(Optional.empty());
        when(repo.findByCodigoBarras("7891234567890")).thenReturn(Optional.of(luva));
        assertThatThrownBy(() -> epis.criar(request("7891234567890", 621L)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Book Rumo");
    }

    @Test
    void epiVinculadoPassaOCodigoParaOItemDoBookSemCodigo() {
        EpiService epis = new EpiService(epiRepo, repo);
        when(repo.findById(621L)).thenReturn(Optional.of(abafador));
        when(epiRepo.findFirstByCodigoBarrasAndIdNot("7890000000001", 0L)).thenReturn(Optional.empty());
        when(repo.findByCodigoBarras("7890000000001")).thenReturn(Optional.empty());
        when(epiRepo.save(any(Epi.class))).thenAnswer(i -> i.getArgument(0));

        var r = epis.criar(request("7890000000001", 621L));
        assertThat(r.codigoBarras()).isEqualTo("7890000000001");
        assertThat(r.catalogoId()).isEqualTo(621L);
        assertThat(abafador.getCodigoBarras()).isEqualTo("7890000000001");
    }

    @Test
    void codigoRepetidoEntreEpisDoEstoqueERecusado() {
        EpiService epis = new EpiService(epiRepo, repo);
        Epi outro = new Epi(); outro.setDescricao("Luva antiga"); outro.setCodigo("14");
        when(epiRepo.findFirstByCodigoBarrasAndIdNot("7890000000001", 0L)).thenReturn(Optional.of(outro));
        assertThatThrownBy(() -> epis.criar(request("7890000000001", null)))
                .isInstanceOf(RegraNegocioException.class).hasMessageContaining("Luva antiga");
    }

    private static EpiDTO.Request request(String codigoBarras, Long catalogoId) {
        return new EpiDTO.Request("500", "Abafador VS110D", "Proteção Auditiva", "43580", LocalDate.now().plusYears(1),
                1, 10, BigDecimal.TEN, null, codigoBarras, catalogoId);
    }
}
