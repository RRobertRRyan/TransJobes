package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.MovimentacaoDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.MovimentacaoSpecs;
import br.com.transjobes.epi.repository.UsuarioRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static br.com.transjobes.epi.service.EpiService.vazioParaNull;

/**
 * Regras de entrada e saída de estoque (UC.001):
 * valida saldo, mantém o saldo do EPI sempre consistente e registra quem fez a operação.
 */
@Service
@RequiredArgsConstructor
public class MovimentacaoService {

    private final MovimentacaoRepository repo;
    private final EpiService epiService;
    private final FuncionarioService funcionarioService;
    private final UsuarioRepository usuarioRepo;

    @Transactional(readOnly = true)
    public List<MovimentacaoDTO.Response> listar(MovimentacaoFiltro filtro) {
        return buscarEntidades(filtro).stream().map(MovimentacaoDTO.Response::of).toList();
    }

    @Transactional(readOnly = true)
    public List<Movimentacao> buscarEntidades(MovimentacaoFiltro filtro) {
        return repo.findAll(MovimentacaoSpecs.comFiltro(filtro),
                Sort.by(Sort.Order.desc("data"), Sort.Order.desc("id")));
    }

    @Transactional
    public MovimentacaoDTO.Response criar(MovimentacaoDTO.Request req) {
        Movimentacao m = new Movimentacao();
        aplicar(m, req);
        aplicarEfeito(m.getEpi(), m.getTipo(), m.getQuantidade());
        m.setRegistradoPor(usuarioLogado());
        return MovimentacaoDTO.Response.of(repo.save(m));
    }

    @Transactional
    public MovimentacaoDTO.Response atualizar(Long id, MovimentacaoDTO.Request req) {
        Movimentacao m = obter(id);
        protegerSaidaDeOs(m);
        // estorna o efeito anterior e aplica o novo dentro da mesma transação
        estornarEfeito(m.getEpi(), m.getTipo(), m.getQuantidade());
        aplicar(m, req);
        aplicarEfeito(m.getEpi(), m.getTipo(), m.getQuantidade());
        m.calcularTotal();
        return MovimentacaoDTO.Response.of(m);
    }

    @Transactional
    public void excluir(Long id) {
        Movimentacao m = obter(id);
        protegerSaidaDeOs(m);
        estornarEfeito(m.getEpi(), m.getTipo(), m.getQuantidade());
        repo.delete(m);
    }

    /** Saídas geradas por retirada de OS são registros de auditoria (biometria/contingência): não se editam. */
    private void protegerSaidaDeOs(Movimentacao m) {
        if (m.getRequisicao() != null)
            throw new RegraNegocioException("Esta saída foi gerada pela retirada da OS nº "
                    + (m.getOrdemServico() != null ? m.getOrdemServico().getNumero() : "?")
                    + " e não pode ser alterada. Registre uma devolução se necessário.");
    }

    private Movimentacao obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Movimentação", id));
    }

    private void aplicar(Movimentacao m, MovimentacaoDTO.Request r) {
        Epi epi = epiService.obter(r.epiId());
        TipoMovimentacao tipo = r.tipo();

        if (tipo.exigeFuncionario() && r.funcionarioId() == null)
            throw new RegraNegocioException("Informe o funcionário requisitante para " + tipo.name().toLowerCase());
        if (tipo == TipoMovimentacao.ENTRADA && vazioParaNull(r.documento()) == null)
            throw new RegraNegocioException("Informe o número da nota fiscal/pedido da entrada");

        var funcionario = r.funcionarioId() != null ? funcionarioService.obter(r.funcionarioId()) : null;
        if (tipo == TipoMovimentacao.ENTREGA && funcionario != null && !funcionario.getAtivo())
            throw new RegraNegocioException("Funcionário " + funcionario.getNome() + " está inativo");

        m.setData(r.data());
        m.setTipo(tipo);
        m.setEpi(epi);
        m.setFuncionario(tipo == TipoMovimentacao.ENTRADA ? null : funcionario);
        m.setQuantidade(r.quantidade());
        m.setValorUnitario(r.valorUnitario() != null ? r.valorUnitario() : epi.getValorUnitario());
        m.setDocumento(vazioParaNull(r.documento()));
        m.setFornecedor(vazioParaNull(r.fornecedor()));
        m.setObservacoes(vazioParaNull(r.observacoes()));

        // a última compra atualiza o preço de referência do item
        if (tipo == TipoMovimentacao.ENTRADA && r.valorUnitario() != null) {
            epi.setValorUnitario(r.valorUnitario());
        }
    }

    private void aplicarEfeito(Epi epi, TipoMovimentacao tipo, int qtd) {
        int novo = epi.getSaldoAtual() + tipo.getSinal() * qtd;
        if (novo < 0) {
            throw new RegraNegocioException(String.format(
                    "Saldo insuficiente de \"%s\": disponível %d, solicitado %d. Gere uma requisição de compra.",
                    epi.getDescricao(), epi.getSaldoAtual(), qtd));
        }
        // entregas avulsas não podem consumir unidades reservadas para OS
        if (tipo.getSinal() < 0 && novo < epi.getSaldoReservado()) {
            throw new RegraNegocioException(String.format(
                    "Saldo disponível insuficiente de \"%s\": %d em estoque, mas %d reservados para ordens de serviço.",
                    epi.getDescricao(), epi.getSaldoAtual(), epi.getSaldoReservado()));
        }
        epi.setSaldoAtual(novo);
    }

    private void estornarEfeito(Epi epi, TipoMovimentacao tipo, int qtd) {
        int novo = epi.getSaldoAtual() - tipo.getSinal() * qtd;
        if (novo < 0) {
            throw new RegraNegocioException("Não é possível estornar: o saldo de \"" + epi.getDescricao()
                    + "\" ficaria negativo (itens já entregues).");
        }
        epi.setSaldoAtual(novo);
    }

    private Usuario usuarioLogado() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null) return null;
        return usuarioRepo.findByEmailIgnoreCase(auth.getName()).orElse(null);
    }
}
