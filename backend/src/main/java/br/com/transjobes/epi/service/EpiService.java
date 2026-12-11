package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.CatalogoEpi;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.repository.CatalogoEpiRepository;
import br.com.transjobes.epi.repository.EpiRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@RequiredArgsConstructor
public class EpiService {

    private final EpiRepository repo;
    private final CatalogoEpiRepository catalogoRepo;

    @Transactional(readOnly = true)
    public List<EpiDTO.Response> listar(String busca, String categoria, StatusEstoque status) {
        return repo.buscar(vazioParaNull(busca), vazioParaNull(categoria)).stream()
                .filter(e -> status == null || e.getStatus() == status)
                .map(EpiDTO.Response::of)
                .toList();
    }

    @Transactional(readOnly = true)
    public EpiDTO.Response buscar(Long id) {
        return EpiDTO.Response.of(obter(id));
    }

    @Transactional
    public EpiDTO.Response criar(EpiDTO.Request req) {
        validar(req, 0L);
        Epi e = new Epi();
        aplicar(e, req);
        aplicarCodigoBarras(e, req, 0L);
        return EpiDTO.Response.of(repo.save(e));
    }

    @Transactional
    public EpiDTO.Response atualizar(Long id, EpiDTO.Request req) {
        Epi e = obter(id);
        validar(req, id);
        aplicar(e, req);
        aplicarCodigoBarras(e, req, id);
        return EpiDTO.Response.of(e);
    }

    /** Exclusão lógica: o histórico de movimentações é preservado (RF.001). */
    @Transactional
    public void excluir(Long id) {
        Epi e = obter(id);
        if (e.getSaldoReservado() > 0)
            throw new RegraNegocioException("O EPI \"" + e.getDescricao() + "\" tem " + e.getSaldoReservado()
                    + " unidade(s) reservada(s) para ordens de serviço. Cancele as requisições antes de excluir.");
        e.setAtivo(false);
        e.setCodigoBarras(null); // libera o código para outro item (o histórico usa o id, não o código)
    }

    Epi obter(Long id) {
        return repo.findById(id).filter(Epi::getAtivo)
                .orElseThrow(() -> new RecursoNaoEncontradoException("EPI", id));
    }

    private void validar(EpiDTO.Request req, Long id) {
        if (req.estoqueMaximo() < req.estoqueMinimo())
            throw new RegraNegocioException("Estoque máximo deve ser maior ou igual ao mínimo");
        if (repo.existsByCodigoIgnoreCaseAndIdNot(req.codigo().trim(), id))
            throw new RegraNegocioException("Já existe um EPI com o código " + req.codigo());
        if (repo.existsByDescricaoIgnoreCaseAndIdNot(req.descricao().trim(), id))
            throw new RegraNegocioException("Já existe um EPI com a descrição " + req.descricao());
    }

    private void aplicar(Epi e, EpiDTO.Request r) {
        e.setCodigo(r.codigo().trim());
        e.setDescricao(r.descricao().trim());
        e.setCategoria(r.categoria());
        e.setCa(vazioParaNull(r.ca()));
        e.setValidadeCa(r.validadeCa());
        e.setEstoqueMinimo(r.estoqueMinimo());
        e.setEstoqueMaximo(r.estoqueMaximo());
        e.setValorUnitario(r.valorUnitario());
        e.setObservacoes(vazioParaNull(r.observacoes()));
    }

    /**
     * Código de barras e vínculo com o Book Rumo. null na requisição = mantém o atual (a importação de planilha
     * não conhece esses campos); "" / 0 = remove. O código é único entre os EPIs e não pode ser de OUTRO item do
     * book; se o item do book vinculado ainda não tem código, recebe este (o leitor passa a achar pelo book também).
     */
    private void aplicarCodigoBarras(Epi e, EpiDTO.Request r, Long id) {
        if (r.catalogoId() != null) {
            if (r.catalogoId() == 0L) e.setCatalogoId(null);
            else {
                catalogoRepo.findById(r.catalogoId())
                        .orElseThrow(() -> new RegraNegocioException("Item do Book Rumo " + r.catalogoId() + " não encontrado"));
                e.setCatalogoId(r.catalogoId());
            }
        }
        if (r.codigoBarras() != null) e.setCodigoBarras(CatalogoEpiService.normalizarCodigoBarras(r.codigoBarras()));
        String cb = e.getCodigoBarras();
        if (cb == null) return;

        repo.findFirstByCodigoBarrasAndIdNot(cb, id).ifPresent(o -> {
            throw new RegraNegocioException("Código de barras já usado no EPI: " + o.getDescricao() + " (código " + o.getCodigo() + ")");
        });
        var doBook = catalogoRepo.findByCodigoBarras(cb);
        if (doBook.isPresent() && !doBook.get().getId().equals(e.getCatalogoId())) {
            CatalogoEpi c = doBook.get();
            throw new RegraNegocioException("Este código de barras é do item do Book Rumo \"" + c.getEpi() + "\""
                    + CatalogoEpiService.rotuloCa(c) + ". Selecione esse item no catálogo para vincular.");
        }
        if (doBook.isEmpty() && e.getCatalogoId() != null)
            catalogoRepo.findById(e.getCatalogoId()).filter(c -> c.getCodigoBarras() == null).ifPresent(c -> c.setCodigoBarras(cb));
    }

    static String vazioParaNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
