package br.com.transjobes.epi.service.frota;

import br.com.transjobes.epi.dto.FrotaDTO.OrdemRequest;
import br.com.transjobes.epi.dto.FrotaDTO.OrdemResponse;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.frota.OrdemServico;
import br.com.transjobes.epi.model.frota.OrdemServico.Status;
import br.com.transjobes.epi.model.frota.Veiculo;
import br.com.transjobes.epi.repository.frota.OrdemServicoRepository;
import br.com.transjobes.epi.repository.requisicao.RequisicaoMaterialRepository;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.service.requisicao.RequisicaoService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

import static br.com.transjobes.epi.service.frota.VeiculoService.vazio;

/** Ciclo de vida das OS: abertura → em andamento → concluída/cancelada (RF.008). */
@Service
@RequiredArgsConstructor
public class OrdemServicoService {

    private final OrdemServicoRepository repo;
    private final VeiculoService veiculoService;
    private final RequisicaoService requisicaoService;
    private final RequisicaoMaterialRepository requisicaoRepo;
    private final br.com.transjobes.epi.security.UsuarioLogado usuarioLogado;

    @Transactional(readOnly = true)
    public List<OrdemResponse> listar(Status status, Long veiculoId, LocalDate inicio, LocalDate fim, String busca) {
        String b = busca == null ? null : busca.toLowerCase();
        var resumo = requisicaoService.resumoPorOs();
        return buscar(inicio, fim).stream()
                .filter(o -> status == null || o.getStatus() == status)
                .filter(o -> veiculoId == null || o.getVeiculo().getId().equals(veiculoId))
                .filter(o -> b == null || (o.getNumero() + " " + o.getDescricao() + " " + o.getSolicitante())
                        .toLowerCase().contains(b))
                .map(o -> OrdemResponse.of(o, resumo.getOrDefault(o.getId(), OrdemResponse.Resumo.VAZIO))).toList();
    }

    @Transactional(readOnly = true)
    public List<OrdemServico> buscar(LocalDate inicio, LocalDate fim) {
        return repo.findAll().stream()
                .filter(o -> inicio == null || !o.getDataAbertura().isBefore(inicio))
                .filter(o -> fim == null || !o.getDataAbertura().isAfter(fim))
                .sorted(Comparator.comparing(OrdemServico::getNumero).reversed())
                .toList();
    }

    /**
     * Abertura. A requisição de materiais é OPCIONAL (OS corretiva pode aguardar diagnóstico sem peças).
     * O SOLICITANTE só relata o problema: a OS nasce PENDENTE, sem custos, e os materiais pedidos ficam
     * como SOLICITADA (sem reserva) até a manutenção/almoxarifado aprovar.
     */
    @Transactional
    public OrdemResponse criar(OrdemRequest req) {
        OrdemServico o = new OrdemServico();
        aplicar(o, req);
        if (solicitante()) {
            o.setStatus(Status.PENDENTE);
            o.setDataConclusao(null);
            o.setCustoPecasExterno(BigDecimal.ZERO);
            o.setCustoMaoObra(BigDecimal.ZERO);
        }
        o.recalcularCustoPecas(BigDecimal.ZERO);
        repo.save(o);
        return depoisDeSalvar(o, req);
    }

    @Transactional
    public OrdemResponse atualizar(Long id, OrdemRequest req) {
        if (solicitante())
            throw new RegraNegocioException("Seu perfil pode abrir OS e solicitar materiais, mas não alterar uma OS existente");
        OrdemServico o = obter(id);
        aplicar(o, req);
        o.recalcularCustoPecas(requisicaoRepo.somarRetirado(o.getId()));
        return depoisDeSalvar(o, req);
    }

    /** Cria a requisição de materiais enviada junto e libera reservas se a OS foi encerrada. */
    private OrdemResponse depoisDeSalvar(OrdemServico o, OrdemRequest req) {
        if (req.requisicao() != null && req.requisicao().itens() != null && !req.requisicao().itens().isEmpty())
            requisicaoService.criar(o, req.requisicao());
        if (!o.isAberta()) requisicaoService.cancelarPendentesDaOs(o.getId());
        return OrdemResponse.of(o, requisicaoService.resumo(o.getId()));
    }

    private boolean solicitante() {
        var u = usuarioLogado.atual();
        return u != null && u.getPerfil() == br.com.transjobes.epi.model.Usuario.Perfil.SOLICITANTE;
    }

    @Transactional
    public void excluir(Long id) {
        OrdemServico o = obter(id);
        if (requisicaoRepo.existsByOrdemServicoIdAndStatus(id, RequisicaoMaterial.Status.RETIRADO))
            throw new RegraNegocioException("A OS " + o.getNumero() + " tem materiais retirados (saídas vinculadas). "
                    + "Cancele a OS em vez de excluí-la para preservar a rastreabilidade.");
        requisicaoService.cancelarPendentesDaOs(id);
        requisicaoRepo.deleteAll(requisicaoRepo.buscar(null, id));
        repo.delete(o);
    }

    private OrdemServico obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Ordem de serviço", id));
    }

    private void aplicar(OrdemServico o, OrdemRequest r) {
        Veiculo v = veiculoService.obter(r.veiculoId());
        Integer numero = r.numero() != null ? r.numero() : (o.getNumero() != null ? o.getNumero() : repo.maiorNumero() + 1);
        if (repo.existsByNumeroAndIdNot(numero, o.getId() == null ? 0L : o.getId()))
            throw new RegraNegocioException("Já existe a OS nº " + numero);

        Status status = r.status() != null ? r.status() : Status.PENDENTE;
        LocalDate conclusao = r.dataConclusao();
        if (status == Status.CONCLUIDA && conclusao == null) conclusao = LocalDate.now();
        if (status != Status.CONCLUIDA && status != Status.CANCELADA) conclusao = null;
        if (conclusao != null && conclusao.isBefore(r.dataAbertura()))
            throw new RegraNegocioException("A data de conclusão não pode ser anterior à abertura");

        o.setNumero(numero);
        o.setDataAbertura(r.dataAbertura());
        o.setSolicitante(r.solicitante().trim());
        o.setDescricao(r.descricao().trim());
        o.setVeiculo(v);
        o.setTipo(r.tipo() != null ? r.tipo() : OrdemServico.Tipo.CORRETIVA);
        o.setStatus(status);
        o.setPrioridade(r.prioridade());
        o.setDataConclusao(conclusao);
        o.setCustoPecasExterno(r.custoPecasExterno() != null ? r.custoPecasExterno() : BigDecimal.ZERO);
        o.setCustoMaoObra(r.custoMaoObra() != null ? r.custoMaoObra() : BigDecimal.ZERO);
        o.setObservacoes(vazio(r.observacoes()));

        // OS preventiva concluída registra a revisão no veículo
        if (o.getTipo() == OrdemServico.Tipo.PREVENTIVA && status == Status.CONCLUIDA && v.getMedidorAtual() != null) {
            v.setDataUltimaRevisao(conclusao);
            v.setMedidorUltimaRevisao(v.getMedidorAtual());
        }
    }
}
