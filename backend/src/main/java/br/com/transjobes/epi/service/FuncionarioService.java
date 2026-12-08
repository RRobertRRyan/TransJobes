package br.com.transjobes.epi.service;

import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.MovimentacaoSpecs;
import br.com.transjobes.epi.service.biometria.BiometriaService;
import br.com.transjobes.epi.repository.requisicao.RequisicaoMaterialRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static br.com.transjobes.epi.service.EpiService.vazioParaNull;

@Service
@RequiredArgsConstructor
public class FuncionarioService {

    private final FuncionarioRepository repo;
    private final MovimentacaoRepository movRepo;
    private final BiometriaService biometriaService;
    private final RequisicaoMaterialRepository requisicaoRepo;
    private final br.com.transjobes.epi.security.UsuarioLogado usuarioLogado;

    @Transactional(readOnly = true)
    public List<FuncionarioDTO.Response> listar(String busca, String cargo, Boolean ativo) {
        // Agrega as entregas por funcionário para exibir custo e última retirada na listagem
        var entregas = movRepo.findAll(MovimentacaoSpecs.comFiltro(
                        new MovimentacaoFiltro(null, null, List.of(TipoMovimentacao.ENTREGA), null, null, null, null)),
                Sort.by("data"));
        Map<Long, List<Movimentacao>> porFunc = entregas.stream()
                .filter(m -> m.getFuncionario() != null)
                .collect(Collectors.groupingBy(m -> m.getFuncionario().getId()));
        var biometrias = biometriaService.resumo();

        // ENCARREGADO: só colaboradores ATIVOS da própria equipe (filtro imposto pelo servidor, contra IDOR)
        final String equipe;
        if (br.com.transjobes.epi.security.Visibilidade.ehEncarregado()) {
            var u = usuarioLogado.atual();
            equipe = u != null && u.getSetor() != null ? u.getSetor().trim() : "\u0000sem-equipe";
            ativo = true;
        } else {
            equipe = null;
        }
        return repo.buscar(vazioParaNull(busca), vazioParaNull(cargo), ativo).stream()
                .filter(f -> equipe == null || (f.getSetor() != null && f.getSetor().trim().equalsIgnoreCase(equipe)))
                .map(f -> {
                    var lista = porFunc.getOrDefault(f.getId(), List.of());
                    long itens = lista.stream().mapToLong(Movimentacao::getQuantidade).sum();
                    BigDecimal custo = lista.stream().map(Movimentacao::getValorTotal)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    LocalDate ultima = lista.isEmpty() ? null : lista.get(lista.size() - 1).getData();
                    return FuncionarioDTO.Response.of(f, itens, custo, ultima, biometrias.get(f.getId()));
                })
                .toList();
    }

    @Transactional(readOnly = true)
    public FuncionarioDTO.Response buscar(Long id) {
        return FuncionarioDTO.Response.of(obter(id), 0, BigDecimal.ZERO, null);
    }

    @Transactional
    public FuncionarioDTO.Response criar(FuncionarioDTO.Request req) {
        validar(req, 0L);
        Funcionario f = new Funcionario();
        aplicar(f, req);
        return FuncionarioDTO.Response.of(repo.save(f), 0, BigDecimal.ZERO, null);
    }

    @Transactional
    public FuncionarioDTO.Response atualizar(Long id, FuncionarioDTO.Request req) {
        Funcionario f = obter(id);
        validar(req, id);
        aplicar(f, req);
        if (!f.getAtivo()) apagarBiometria(id);
        return FuncionarioDTO.Response.of(f, 0, BigDecimal.ZERO, null);
    }

    /**
     * Funcionário com histórico de EPI é apenas desligado (inativado), pois a ficha de EPI
     * precisa ser preservada (NR-6). Sem histórico, é excluído fisicamente.
     */
    @Transactional
    public void excluir(Long id) {
        Funcionario f = obter(id);
        // LGPD: o template facial é eliminado no desligamento (finalidade encerrada)
        apagarBiometria(id);
        boolean temHistorico = movRepo.existsByFuncionarioId(id)
                || requisicaoRepo.existsByFuncionarioAutorizadoIdOrRetiradoPorId(id, id);
        if (temHistorico) {
            f.setAtivo(false);
        } else {
            repo.delete(f);
        }
    }

    private void apagarBiometria(Long funcionarioId) {
        biometriaService.revogar(funcionarioId, "Eliminação automática: funcionário desligado/inativado", null);
    }

    Funcionario obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Funcionário", id));
    }

    private void validar(FuncionarioDTO.Request req, Long id) {
        if (repo.existsByMatriculaAndIdNot(req.matricula().trim(), id))
            throw new RegraNegocioException("Matrícula " + req.matricula() + " já cadastrada");
        String cpf = vazioParaNull(req.cpf());
        if (cpf != null && repo.existsByCpfAndIdNot(cpf, id))
            throw new RegraNegocioException("CPF já cadastrado para outro funcionário");
    }

    private void aplicar(Funcionario f, FuncionarioDTO.Request r) {
        f.setMatricula(r.matricula().trim());
        f.setNome(r.nome().trim());
        f.setCpf(vazioParaNull(r.cpf()));
        f.setCargo(r.cargo().trim());
        f.setSetor(vazioParaNull(r.setor()));
        f.setDataAdmissao(r.dataAdmissao());
        f.setAtivo(r.ativo() == null || r.ativo());
        f.setObservacoes(vazioParaNull(r.observacoes()));
    }
}
