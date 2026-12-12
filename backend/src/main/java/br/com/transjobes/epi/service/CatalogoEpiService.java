package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.CatalogoEpiDTO.*;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.CatalogoEpi;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.repository.CatalogoEpiRepository;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.service.planilha.LeitorBookRumo;
import br.com.transjobes.epi.service.planilha.PlanilhaUtil;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Catálogo de EPIs do Book Rumo: busca por código de barras/CA/SAP/descrição, importação do epis.json e
 * vínculo do código de barras. Os dados ficam no banco (não no front-end): o book é documento interno da Rumo.
 */
@Service
public class CatalogoEpiService {

    /** Código de barras: EAN/UPC (só dígitos) ou Code 128/39 (letras, dígitos e . _ / -). */
    private static final Pattern CODIGO_BARRAS = Pattern.compile("[0-9A-Za-z._/\\-]{3,64}");
    private static final int LIMITE_BUSCA = 20;
    private static final int MAX_ITENS = 5000;
    private static final int MAX_AVISOS = 50;
    /** Marcadores de "sem CA" no book (NA, N/A, Na...), comparados com PlanilhaUtil.normalizar. */
    private static final Set<String> SEM_CA = Set.of("", "na", "nan", "none", "semca", "naoaplica", "naoseaplica");

    private final CatalogoEpiRepository repo;
    private final EpiRepository epiRepo;
    private final ObjectMapper json;
    private final long maxBytes;
    private final int maxLinhas;

    public CatalogoEpiService(CatalogoEpiRepository repo, EpiRepository epiRepo, ObjectMapper json,
                              @Value("${app.planilhas.tamanho-max-mb:20}") int tamanhoMaxMb,
                              @Value("${app.planilhas.max-linhas:20000}") int maxLinhas) {
        this.repo = repo;
        this.epiRepo = epiRepo;
        this.json = json;
        this.maxBytes = tamanhoMaxMb * 1024L * 1024L;
        this.maxLinhas = maxLinhas;
    }

    // ================================================================== código de barras

    /** Tira espaços (o leitor às vezes manda) e valida o formato. Vazio -> null. */
    public static String normalizarCodigoBarras(String s) {
        if (s == null) return null;
        String cb = s.replaceAll("\\s+", "");
        if (cb.isEmpty()) return null;
        if (!CODIGO_BARRAS.matcher(cb).matches())
            throw new RegraNegocioException("Código de barras inválido: use de 3 a 64 letras, números ou . _ / -");
        return cb;
    }

    @Transactional
    public Item definirCodigoBarras(Long id, String codigo) {
        CatalogoEpi c = obter(id);
        String cb = normalizarCodigoBarras(codigo);
        if (cb != null) {
            repo.findByCodigoBarras(cb).filter(o -> !o.getId().equals(id)).ifPresent(o -> {
                throw new RegraNegocioException("Código de barras já usado no item do book: " + o.getEpi() + rotuloCa(o));
            });
            epiRepo.findFirstByCodigoBarrasAndIdNot(cb, 0L).filter(e -> !id.equals(e.getCatalogoId())).ifPresent(e -> {
                throw new RegraNegocioException("Código de barras já usado no EPI do estoque: " + e.getDescricao() + " (código " + e.getCodigo() + ")");
            });
        }
        c.setCodigoBarras(cb);
        return Item.of(c, LocalDate.now(), vinculados(List.of(id)).getOrDefault(id, List.of()));
    }

    // ================================================================== busca

    /**
     * Busca instantânea (autocomplete / leitor de código de barras). Ordem: código de barras exato, CA exato,
     * SAP exato, todas as palavras na descrição/nome SAP/fabricante, início de CA/SAP. CA válido antes de vencido.
     */
    @Transactional(readOnly = true)
    public List<Item> buscar(String busca) {
        String t = busca == null ? "" : busca.trim();
        if (t.length() < 2) return List.of();
        LocalDate hoje = LocalDate.now();
        String n = PlanilhaUtil.normalizar(t);
        List<String> palavras = Arrays.stream(t.split("\\s+")).map(PlanilhaUtil::normalizar).filter(p -> !p.isEmpty()).toList();

        record Achado(CatalogoEpi c, int peso) {}
        List<CatalogoEpi> achados = repo.findByAtivoTrue().stream()
                .map(c -> new Achado(c, peso(c, t, n, palavras)))
                .filter(a -> a.peso() >= 0)
                .sorted(Comparator.comparingInt(Achado::peso)
                        .thenComparing(a -> a.c().caVencido(hoje))
                        .thenComparing(a -> a.c().getEpi(), String.CASE_INSENSITIVE_ORDER))
                .limit(LIMITE_BUSCA)
                .map(Achado::c)
                .toList();
        var estoque = vinculados(achados.stream().map(CatalogoEpi::getId).toList());
        return achados.stream().map(c -> Item.of(c, hoje, estoque.getOrDefault(c.getId(), List.of()))).toList();
    }

    /** Peso da relevância (menor = melhor); -1 = não combina. */
    static int peso(CatalogoEpi c, String exato, String normalizado, List<String> palavras) {
        if (c.getCodigoBarras() != null && c.getCodigoBarras().equalsIgnoreCase(exato.replaceAll("\\s+", ""))) return 0;
        if (c.listaCas().stream().anyMatch(ca -> PlanilhaUtil.normalizar(ca).equals(normalizado))) return 1;
        if (c.listaSap().stream().anyMatch(s -> PlanilhaUtil.normalizar(s).equals(normalizado))) return 2;
        String texto = PlanilhaUtil.normalizar(c.getEpi() + " " + c.getNomeSap() + " " + c.getTipo() + " "
                + Objects.toString(c.getFabricanteRef(), ""));
        if (!palavras.isEmpty() && palavras.stream().allMatch(texto::contains)) return 3;
        if (normalizado.length() >= 3 && (c.listaCas().stream().anyMatch(ca -> PlanilhaUtil.normalizar(ca).startsWith(normalizado))
                || c.listaSap().stream().anyMatch(s -> PlanilhaUtil.normalizar(s).startsWith(normalizado)))) return 4;
        return -1;
    }

    @Transactional(readOnly = true)
    public Resumo resumo() {
        var ativos = repo.findByAtivoTrue();
        return new Resumo(ativos.size(), ativos.stream().filter(c -> c.getCodigoBarras() != null).count());
    }

    // ================================================================== importação do epis.json

    /**
     * Importa o book: a planilha original (.xlsx, lida por {@link LeitorBookRumo}) ou o epis.json do script.
     *
     * <p>Chave: o ID do item no book (upsert). Atualiza tipo, nomes, CA, validade e SAP; NUNCA apaga nem troca um
     * código de barras já cadastrado (o do arquivo só entra se o item ainda não tiver). Itens que saíram do book são
     * desativados, não apagados (podem estar vinculados a EPIs do estoque).
     *
     * <p>Chave reserva: se um item com ID NOVO tem o mesmo nome SAP + CA de UM item que saiu do book, é o mesmo
     * produto renumerado — o código de barras passa para o ID novo e os EPIs do estoque são revinculados a ele.
     */
    @Transactional
    public ResultadoImportacao importar(String nomeArquivo, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new RegraNegocioException("O arquivo está vazio.");
        String nome = nomeArquivo == null ? "" : nomeArquivo.toLowerCase(Locale.ROOT).trim();
        List<String> avisos = new ArrayList<>();
        List<Importado> lista;
        String origem;
        int descartadas = 0;
        if (nome.endsWith(".xlsx")) {
            var leitura = LeitorBookRumo.ler(nomeArquivo, bytes, maxBytes, maxLinhas);
            lista = leitura.itens();
            origem = "planilha, aba \"" + leitura.aba() + "\"";
            descartadas = leitura.descartadas();
            leitura.avisos().forEach(a -> avisar(avisos, a));
        } else if (nome.endsWith(".json")) {
            lista = lerJson(nomeArquivo, bytes);
            origem = "epis.json";
        } else {
            throw new RegraNegocioException("Envie a planilha do Book de EPIs (.xlsx) ou o epis.json.");
        }

        Map<Long, CatalogoEpi> atuais = repo.findAll().stream().collect(Collectors.toMap(CatalogoEpi::getId, c -> c));
        Map<String, Long> codigos = new HashMap<>();
        atuais.values().stream().filter(c -> c.getCodigoBarras() != null).forEach(c -> codigos.put(c.getCodigoBarras(), c.getId()));
        Set<Long> tinhamCodigo = new HashSet<>(codigos.values());

        Set<Long> noArquivo = new HashSet<>();
        int novos = 0, atualizados = 0, mantidos = 0;
        List<CatalogoEpi> gravar = new ArrayList<>(), criados = new ArrayList<>();

        for (int i = 0; i < lista.size(); i++) {
            Importado im = lista.get(i);
            String onde = "Item " + (i + 1) + (im != null && im.id() != null ? " (ID " + im.id() + ")" : "");
            String problema = problema(im);
            if (problema != null) { descartadas++; avisar(avisos, onde + ": " + problema + " — ignorado"); continue; }
            if (!noArquivo.add(im.id())) { descartadas++; avisar(avisos, onde + ": ID repetido no arquivo — mantida a primeira ocorrência"); continue; }

            CatalogoEpi c = atuais.get(im.id());
            if (c == null) { c = new CatalogoEpi(); c.setId(im.id()); novos++; criados.add(c); } else atualizados++;
            aplicar(c, im, onde, avisos);

            String cb = null;
            try { cb = normalizarCodigoBarras(im.codigoBarras()); }
            catch (RegraNegocioException ex) { avisar(avisos, onde + ": código de barras inválido no arquivo — não gravado"); }
            if (cb != null) {
                if (c.getCodigoBarras() != null) {
                    if (!c.getCodigoBarras().equals(cb)) mantidos++;
                } else if (codigos.containsKey(cb) && !codigos.get(cb).equals(c.getId())) {
                    avisar(avisos, onde + ": código de barras " + cb + " já pertence ao item ID " + codigos.get(cb) + " — não gravado");
                } else {
                    c.setCodigoBarras(cb);
                    codigos.put(cb, c.getId());
                }
            }
            gravar.add(c);
        }
        if (gravar.isEmpty()) throw new RegraNegocioException("Nenhum item válido no arquivo. " + String.join(" · ", avisos));

        // chave reserva: ID novo com o mesmo nome SAP + CA de exatamente um item que saiu do book
        Map<String, List<CatalogoEpi>> saindo = atuais.values().stream().filter(c -> !noArquivo.contains(c.getId()))
                .collect(Collectors.groupingBy(CatalogoEpiService::chaveProduto));
        Map<String, List<CatalogoEpi>> chegando = criados.stream().collect(Collectors.groupingBy(CatalogoEpiService::chaveProduto));
        List<CatalogoEpi> liberados = new ArrayList<>();
        Map<Long, Long> revincular = new HashMap<>();
        int transferidos = 0;
        for (var en : chegando.entrySet()) {
            List<CatalogoEpi> antigos = saindo.getOrDefault(en.getKey(), List.of());
            if (en.getKey().isEmpty() || en.getValue().size() != 1 || antigos.size() != 1) continue;
            CatalogoEpi novo = en.getValue().get(0), antigo = antigos.get(0);
            revincular.put(antigo.getId(), novo.getId());
            if (antigo.getCodigoBarras() != null && novo.getCodigoBarras() == null) {
                novo.setCodigoBarras(antigo.getCodigoBarras());
                antigo.setCodigoBarras(null);
                liberados.add(antigo);
                transferidos++;
                avisar(avisos, "ID " + novo.getId() + " assumiu o código de barras " + novo.getCodigoBarras() + " do ID "
                        + antigo.getId() + " (mesmo nome SAP e CA; o ID antigo saiu do book)");
            }
        }

        int desativados = 0;
        for (CatalogoEpi c : atuais.values()) {
            if (!noArquivo.contains(c.getId()) && Boolean.TRUE.equals(c.getAtivo())) {
                c.setAtivo(false);
                desativados++;
            }
        }
        // libera o código do item antigo ANTES de inserir o novo (o código de barras é único no banco)
        if (!liberados.isEmpty()) { repo.saveAll(liberados); repo.flush(); }
        repo.saveAll(gravar);
        int revinculados = 0;
        if (!revincular.isEmpty()) {
            repo.flush(); // o item novo precisa existir antes de o EPI apontar para ele
            for (Epi e : epiRepo.findByCatalogoIdInAndAtivoTrue(revincular.keySet())) {
                e.setCatalogoId(revincular.get(e.getCatalogoId()));
                revinculados++;
            }
            if (revinculados > 0) avisar(avisos, revinculados + " EPI(s) do estoque revinculado(s) ao novo ID do book");
        }

        // situação dos CAs do book importado
        LocalDate hoje = LocalDate.now(), limite = hoje.plusDays(90);
        int valido = 0, vencendo = 0, vencido = 0, semValidade = 0, semCa = 0;
        Map<String, Set<LocalDate>> validadesPorCa = new TreeMap<>();
        for (CatalogoEpi c : gravar) {
            if (!Boolean.TRUE.equals(c.getExigeCa())) { semCa++; continue; }
            LocalDate v = c.getValidadeCa();
            if (v == null) semValidade++;
            else if (v.isBefore(hoje)) vencido++;
            else { valido++; if (v.isBefore(limite)) vencendo++; }
            for (String ca : c.listaCas()) validadesPorCa.computeIfAbsent(ca, k -> new HashSet<>()).add(v);
        }
        validadesPorCa.forEach((ca, vs) -> {
            if (vs.size() > 1) avisar(avisos, "CA " + ca + " aparece com validades diferentes no book — confira na Rumo");
        });
        int preservados = (int) gravar.stream().filter(c -> c.getCodigoBarras() != null && tinhamCodigo.contains(c.getId())).count();

        return new ResultadoImportacao(origem, gravar.size(), novos, atualizados, desativados, descartadas,
                valido, vencendo, vencido, semValidade, semCa, preservados, transferidos, mantidos, revinculados, avisos);
    }

    /** Chave reserva do produto: nome SAP + CA principal (sem acento/caixa). Vazia = não usa a chave reserva. */
    static String chaveProduto(CatalogoEpi c) {
        String sap = PlanilhaUtil.normalizar(c.getNomeSap());
        return sap.isEmpty() ? "" : sap + "|" + PlanilhaUtil.normalizar(c.getCa());
    }

    private List<Importado> lerJson(String nomeArquivo, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw new RegraNegocioException("O arquivo está vazio.");
        if (bytes.length > maxBytes)
            throw new RegraNegocioException("Arquivo maior que o limite de " + (maxBytes / (1024 * 1024)) + " MB.");
        String nome = nomeArquivo == null ? "" : nomeArquivo.toLowerCase(Locale.ROOT).trim();
        String inicio = new String(bytes, 0, Math.min(bytes.length, 64), StandardCharsets.UTF_8).replace("﻿", "").stripLeading();
        if (!nome.endsWith(".json") || !inicio.startsWith("["))
            throw new RegraNegocioException("O arquivo .json não é o epis.json do Book de EPIs (deve ser uma lista de itens).");
        try {
            List<Importado> lista = json.readerFor(new TypeReference<List<Importado>>() {})
                    .without(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES) // colunas extras do book não atrapalham
                    .readValue(bytes);
            if (lista.size() > MAX_ITENS) throw new RegraNegocioException("O arquivo tem mais de " + MAX_ITENS + " itens.");
            return lista;
        } catch (JacksonException ex) {
            throw new RegraNegocioException("O epis.json não é um JSON válido: gere de novo com o script converter_book.py.");
        } catch (java.io.IOException ex) {
            throw new RegraNegocioException("Não foi possível ler o arquivo.");
        }
    }

    private static String problema(Importado im) {
        if (im == null) return "item vazio";
        if (im.id() == null || im.id() <= 0) return "sem ID do book";
        if (vazio(im.epi())) return "sem nome do EPI";
        if (tamanho(im.epi()) > 255 || tamanho(im.nomeSap()) > 255) return "nome com mais de 255 caracteres";
        if (tamanho(im.tipo()) > 60) return "tipo com mais de 60 caracteres";
        return null;
    }

    private static void aplicar(CatalogoEpi c, Importado im, String onde, List<String> avisos) {
        List<String> cas = limpar(im.cas() != null && !im.cas().isEmpty() ? im.cas() : im.ca() == null ? List.of() : List.of(im.ca()))
                .stream().filter(ca -> !SEM_CA.contains(PlanilhaUtil.normalizar(ca))).toList();
        String juntaCas = String.join("/", cas), juntaSap = String.join("/", limpar(im.sapFerrovia()));
        if (juntaCas.length() > 120 || cas.stream().anyMatch(ca -> ca.length() > 20)) {
            avisar(avisos, onde + ": CA longo demais — gravado sem CA");
            cas = List.of(); juntaCas = "";
        }
        if (juntaSap.length() > 120) { avisar(avisos, onde + ": códigos SAP longos demais — cortados"); juntaSap = juntaSap.substring(0, 120); }

        c.setTipo(vazio(im.tipo()) ? "Outros" : limpar(im.tipo()));
        c.setEpi(limpar(im.epi()));
        c.setNomeSap(vazio(im.nomeSap()) ? limpar(im.epi()) : limpar(im.nomeSap()));
        c.setCa(cas.isEmpty() ? null : cas.get(0));
        c.setCas(juntaCas.isEmpty() ? null : juntaCas);
        c.setExigeCa(im.exigeCa() != null ? im.exigeCa() && !cas.isEmpty() : !cas.isEmpty());
        c.setValidadeCa(cas.isEmpty() ? null : data(im.validadeCa(), onde, avisos));
        c.setSapFerrovia(juntaSap.isEmpty() ? null : juntaSap);
        String fab = vazio(im.fabricanteRef()) ? null : limpar(im.fabricanteRef());
        c.setFabricanteRef(fab != null && fab.length() > 255 ? fab.substring(0, 255) : fab);
        c.setPeriodicidadeTrocaDias(im.periodicidadeTrocaDias() != null && im.periodicidadeTrocaDias() > 0 ? im.periodicidadeTrocaDias() : null);
        c.setAtivo(true);
    }

    private static LocalDate data(String s, String onde, List<String> avisos) {
        if (vazio(s)) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException ex) {
            avisar(avisos, onde + ": validade do CA \"" + s + "\" inválida (use aaaa-mm-dd) — gravada sem validade");
            return null;
        }
    }

    // ================================================================== utilitários

    CatalogoEpi obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Item do Book Rumo", id));
    }

    private Map<Long, List<EpiVinculado>> vinculados(Collection<Long> ids) {
        if (ids.isEmpty()) return Map.of();
        return epiRepo.findByCatalogoIdInAndAtivoTrue(ids).stream()
                .collect(Collectors.groupingBy(Epi::getCatalogoId, Collectors.mapping(EpiVinculado::of, Collectors.toList())));
    }

    static String rotuloCa(CatalogoEpi c) {
        return c.getCa() == null ? "" : " (CA " + c.getCa() + ")";
    }

    private static void avisar(List<String> avisos, String msg) {
        if (avisos.size() < MAX_AVISOS) avisos.add(msg);
        else if (avisos.size() == MAX_AVISOS) avisos.add("… e outros avisos.");
    }

    private static boolean vazio(String s) {
        return s == null || s.isBlank();
    }

    private static int tamanho(String s) {
        return s == null ? 0 : limpar(s).length();
    }

    private static String limpar(String s) {
        return LeitorBookRumo.limparEspacos(s); // inclui o espaço não separável (U+00A0)
    }

    private static List<String> limpar(List<String> l) {
        if (l == null) return List.of();
        return l.stream().filter(x -> !vazio(x)).map(CatalogoEpiService::limpar).distinct().toList();
    }
}
