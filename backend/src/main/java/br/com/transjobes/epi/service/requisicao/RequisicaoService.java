package br.com.transjobes.epi.service.requisicao;

import br.com.transjobes.epi.dto.RequisicaoDTO.*;
import br.com.transjobes.epi.dto.FrotaDTO.OrdemResponse.Resumo;
import br.com.transjobes.epi.exception.RecursoNaoEncontradoException;
import br.com.transjobes.epi.exception.RegraNegocioException;
import br.com.transjobes.epi.model.Epi;
import br.com.transjobes.epi.model.Funcionario;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.model.biometria.BiometriaLog.Evento;
import br.com.transjobes.epi.model.frota.OrdemServico;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import br.com.transjobes.epi.model.requisicao.RequisicaoItem;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial.Status;
import br.com.transjobes.epi.repository.EpiRepository;
import br.com.transjobes.epi.repository.FuncionarioRepository;
import br.com.transjobes.epi.repository.MovimentacaoRepository;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.repository.biometria.BiometriaLogRepository;
import br.com.transjobes.epi.repository.requisicao.RequisicaoMaterialRepository;
import br.com.transjobes.epi.security.UsuarioLogado;
import br.com.transjobes.epi.service.biometria.AuditoriaBiometricaService;
import br.com.transjobes.epi.service.biometria.AuditoriaBiometricaService.Registro;
import br.com.transjobes.epi.service.biometria.BiometriaService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Requisição de materiais de OS → reserva de estoque → retirada autenticada no almoxarifado.
 * <pre>
 *  SOLICITANTE pede itens ──► SOLICITADA (sem reserva) ──aprovar──┐   (rejeitar ──► REJEITADA)
 *  manutenção/almox. salva a OS com itens ──────────────────────────┴► AGUARDANDO_RETIRADA (saldo_reservado += qtd)
 *                                     │  (itens podem ser editados: reserva ajustada pela diferença)
 *                                     │
 *         ┌──── facial aprovada ──────┤──── contingência (PIN + supervisor + justificativa)
 *         ▼                           ▼
 *      RETIRADO: saída ENTREGA por item, baixa do saldo e da reserva, custo de peças da OS,
 *                OS PENDENTE → EM_ANDAMENTO
 *  cancelamento (ou OS concluída/cancelada) ──► CANCELADA (reserva liberada)
 * </pre>
 */
@Service
@RequiredArgsConstructor
public class RequisicaoService {

    private final RequisicaoMaterialRepository repo;
    private final EpiRepository epiRepo;
    private final FuncionarioRepository funcionarioRepo;
    private final MovimentacaoRepository movRepo;
    private final UsuarioRepository usuarioRepo;
    private final BiometriaLogRepository logRepo;
    private final BiometriaService biometria;
    private final AuditoriaBiometricaService auditoria;
    private final UsuarioLogado usuarioLogado;
    private final PasswordEncoder encoder;
    private final br.com.transjobes.epi.repository.frota.OrdemServicoRepository ordemRepo;

    /** Tentativas que falham dentro da janela antes de exigir a contingência. */
    @Value("${app.biometria.tentativas-maximas:5}")
    int tentativasMaximas = 5;

    @Value("${app.biometria.janela-tentativas-minutos:15}")
    int janelaMinutos = 15;

    // ================================================================== consulta
    @Transactional(readOnly = true)
    public List<Response> listar(Status status, Long ordemId) {
        return repo.buscar(status, ordemId).stream().map(Response::of).toList();
    }

    @Transactional(readOnly = true)
    public Response buscar(Long id) {
        return Response.of(obter(id));
    }

    @Transactional(readOnly = true)
    public List<LogResponse> auditoria(Long id) {
        obter(id);
        return logRepo.findByRequisicaoIdOrderByDataHoraDesc(id).stream().map(LogResponse::of).toList();
    }

    /** Situação das requisições por OS: pendentes de retirada, aguardando aprovação e custo estimado. */
    @Transactional(readOnly = true)
    public Map<Long, Resumo> resumoPorOs() {
        Map<Long, Long> pend = new java.util.HashMap<>();
        Map<Long, Long> aprov = new java.util.HashMap<>();
        Map<Long, BigDecimal> est = new java.util.HashMap<>();
        repo.contarPorOs(Status.AGUARDANDO_RETIRADA).forEach(r -> pend.put((Long) r[0], (Long) r[1]));
        repo.contarPorOs(Status.SOLICITADA).forEach(r -> aprov.put((Long) r[0], (Long) r[1]));
        repo.estimadoPorOs(List.of(Status.SOLICITADA, Status.AGUARDANDO_RETIRADA))
                .forEach(r -> est.put((Long) r[0], r[1] == null ? BigDecimal.ZERO : new BigDecimal(r[1].toString())));
        Map<Long, Resumo> m = new java.util.HashMap<>();
        java.util.Set<Long> ids = new java.util.HashSet<>(pend.keySet());
        ids.addAll(aprov.keySet());
        ids.addAll(est.keySet());
        ids.forEach(id -> m.put(id, new Resumo(pend.getOrDefault(id, 0L), aprov.getOrDefault(id, 0L),
                est.getOrDefault(id, BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP))));
        return m;
    }

    /** Resumo de uma OS (após salvar). */
    @Transactional(readOnly = true)
    public Resumo resumo(Long ordemId) {
        var l = repo.findByOrdemServicoIdAndStatusIn(ordemId, List.of(Status.SOLICITADA, Status.AGUARDANDO_RETIRADA));
        BigDecimal est = l.stream().flatMap(r -> r.getItens().stream())
                .map(i -> i.getEpi().getValorUnitario().multiply(BigDecimal.valueOf(i.getQuantidade())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new Resumo(l.stream().filter(RequisicaoMaterial::isPendente).count(),
                l.stream().filter(r -> r.getStatus() == Status.SOLICITADA).count(), est);
    }

    // ================================================================== criação
    /**
     * Cria a requisição de uma OS aberta. Quem tem perfil de manutenção/almoxarifado/admin gera a reserva na hora
     * (AGUARDANDO_RETIRADA). O SOLICITANTE só registra o pedido (SOLICITADA): nada é reservado até a aprovação.
     */
    @Transactional
    public RequisicaoMaterial criar(OrdemServico os, NovaRequest req) {
        if (!os.isAberta())
            throw new RegraNegocioException("Só é possível requisitar materiais para OS pendente ou em andamento");

        Usuario u = usuarioLogado.atual();
        RequisicaoMaterial r = new RequisicaoMaterial();
        r.setOrdemServico(os);
        r.setCriadoPor(u);
        aplicarCabecalho(r, req);

        boolean reservar = podeReservar(u);
        r.setStatus(reservar ? Status.AGUARDANDO_RETIRADA : Status.SOLICITADA);
        somarPorEpi(req).forEach((epiId, qtd) -> {
            Epi e = travar(epiId);
            if (!e.getAtivo()) throw new RecursoNaoEncontradoException("EPI", epiId);
            if (reservar) reservar(e, qtd);
            r.adicionarItem(new RequisicaoItem(e, qtd));
        });
        return repo.save(r);
    }

    /** Nova requisição para uma OS já aberta (tela de edição/materiais da OS). */
    @Transactional
    public Response criarParaOs(NovaParaOsRequest req) {
        OrdemServico os = ordemRepo.findById(req.ordemServicoId())
                .orElseThrow(() -> new RecursoNaoEncontradoException("Ordem de serviço", req.ordemServicoId()));
        return Response.of(criar(os, req.semOs()));
    }

    // ================================================================== edição (antes da baixa)
    /**
     * Substitui itens/quantidades/colaborador de uma requisição ainda não retirada. Se ela já reserva estoque,
     * só a DIFERENÇA é reservada ou liberada, com trava pessimista em ordem de id (evita deadlock).
     */
    @Transactional
    public Response atualizar(Long id, NovaRequest req) {
        RequisicaoMaterial r = obter(id);
        if (!r.isEditavel())
            throw new RegraNegocioException(r.getStatus() == Status.RETIRADO
                    ? "Esta requisição já foi retirada no almoxarifado: os itens não podem mais ser alterados."
                    : "Requisição " + r.getStatus().name().toLowerCase().replace('_', ' ') + " não pode ser alterada.");
        if (!r.getOrdemServico().isAberta())
            throw new RegraNegocioException("A OS " + r.getOrdemServico().getNumero() + " não está mais aberta");

        Map<Long, Integer> novo = somarPorEpi(req);
        Map<Long, Integer> atual = new java.util.HashMap<>();
        r.getItens().forEach(i -> atual.merge(i.getEpi().getId(), i.getQuantidade(), Integer::sum));

        java.util.TreeSet<Long> ids = new java.util.TreeSet<>(atual.keySet());
        ids.addAll(novo.keySet());
        Map<Long, Epi> epis = new LinkedHashMap<>();
        for (Long epiId : ids) epis.put(epiId, travar(epiId));

        // valida primeiro, aplica depois: ou tudo muda, ou nada
        for (var e : novo.entrySet()) {
            Epi epi = epis.get(e.getKey());
            if (!epi.getAtivo() && !atual.containsKey(e.getKey())) throw new RecursoNaoEncontradoException("EPI", e.getKey());
            int delta = e.getValue() - atual.getOrDefault(e.getKey(), 0);
            if (r.isPendente() && delta > 0 && epi.getSaldoDisponivel() < delta)
                throw new RegraNegocioException(String.format(
                        "Saldo disponível insuficiente de \"%s\": disponível %d, acréscimo solicitado %d.",
                        epi.getDescricao(), epi.getSaldoDisponivel(), delta));
        }
        if (r.isPendente()) for (Long epiId : ids) {
            int delta = novo.getOrDefault(epiId, 0) - atual.getOrDefault(epiId, 0);
            Epi epi = epis.get(epiId);
            epi.setSaldoReservado(Math.max(0, epi.getSaldoReservado() + delta));
        }

        // sincroniza as linhas (mantém o id das que continuam)
        r.getItens().removeIf(i -> !novo.containsKey(i.getEpi().getId()));
        Map<Long, RequisicaoItem> porEpi = new LinkedHashMap<>();
        for (RequisicaoItem i : List.copyOf(r.getItens())) {
            if (porEpi.containsKey(i.getEpi().getId())) r.getItens().remove(i); else porEpi.put(i.getEpi().getId(), i);
        }
        novo.forEach((epiId, qtd) -> {
            RequisicaoItem i = porEpi.get(epiId);
            if (i != null) i.setQuantidade(qtd); else r.adicionarItem(new RequisicaoItem(epis.get(epiId), qtd));
        });

        aplicarCabecalho(r, req);
        r.setAtualizadoPor(usuarioLogado.atual());
        r.setAtualizadoEm(LocalDateTime.now());
        return Response.of(r);
    }

    // ================================================================== aprovação (solicitações do SOLICITANTE)
    @Transactional
    public Response aprovar(Long id) {
        RequisicaoMaterial r = obter(id);
        if (r.getStatus() != Status.SOLICITADA)
            throw new RegraNegocioException("Só solicitações aguardando aprovação podem ser aprovadas");
        if (!r.getOrdemServico().isAberta())
            throw new RegraNegocioException("A OS " + r.getOrdemServico().getNumero() + " não está mais aberta");
        Map<Long, Integer> qtd = new java.util.TreeMap<>();
        r.getItens().forEach(i -> qtd.merge(i.getEpi().getId(), i.getQuantidade(), Integer::sum));
        Map<Long, Epi> epis = new LinkedHashMap<>();
        qtd.keySet().forEach(epiId -> epis.put(epiId, travar(epiId)));
        qtd.forEach((epiId, q) -> verificarDisponivel(epis.get(epiId), q));
        qtd.forEach((epiId, q) -> epis.get(epiId).setSaldoReservado(epis.get(epiId).getSaldoReservado() + q));
        r.setStatus(Status.AGUARDANDO_RETIRADA);
        r.setAnalisadoPor(usuarioLogado.atual());
        r.setAnalisadoEm(LocalDateTime.now());
        return Response.of(r);
    }

    @Transactional
    public Response rejeitar(Long id, String motivo) {
        RequisicaoMaterial r = obter(id);
        if (r.getStatus() != Status.SOLICITADA)
            throw new RegraNegocioException("Só solicitações aguardando aprovação podem ser rejeitadas");
        if (vazio(motivo) == null) throw new RegraNegocioException("Informe o motivo da rejeição");
        r.setStatus(Status.REJEITADA);
        r.setMotivoCancelamento(vazio(motivo));
        r.setAnalisadoPor(usuarioLogado.atual());
        r.setAnalisadoEm(LocalDateTime.now());
        return Response.of(r);
    }

    // ================================================================== cancelamento
    @Transactional
    public Response cancelar(Long id) {
        return cancelar(id, null);
    }

    @Transactional
    public Response cancelar(Long id, String motivo) {
        RequisicaoMaterial r = obter(id);
        cancelar(r, motivo);
        return Response.of(r);
    }

    /** Libera as reservas de todas as requisições ainda não retiradas da OS (OS concluída, cancelada ou excluída). */
    @Transactional
    public int cancelarPendentesDaOs(Long ordemId) {
        var pendentes = repo.findByOrdemServicoIdAndStatusIn(ordemId, List.of(Status.SOLICITADA, Status.AGUARDANDO_RETIRADA));
        pendentes.forEach(r -> cancelar(r, "OS encerrada"));
        return pendentes.size();
    }

    private void cancelar(RequisicaoMaterial r, String motivo) {
        if (!r.isEditavel())
            throw new RegraNegocioException("Só requisições ainda não retiradas podem ser canceladas");
        if (r.isPendente()) r.getItens().forEach(i -> {
            Epi e = travar(i.getEpi().getId());
            e.setSaldoReservado(Math.max(0, e.getSaldoReservado() - i.getQuantidade()));
        });
        r.setStatus(Status.CANCELADA);
        r.setCanceladoEm(LocalDateTime.now());
        r.setCanceladoPor(usuarioLogado.atual());
        r.setMotivoCancelamento(vazio(motivo));
    }

    // ================================================================== apoio da criação/edição
    private void aplicarCabecalho(RequisicaoMaterial r, NovaRequest req) {
        r.setObservacoes(vazio(req.observacoes()));
        if (req.funcionarioAutorizadoId() != null) {
            Funcionario f = funcionario(req.funcionarioAutorizadoId());
            if (!f.getAtivo()) throw new RegraNegocioException("Colaborador " + f.getNome() + " está inativo");
            r.setFuncionarioAutorizado(f);
        } else {
            r.setFuncionarioAutorizado(null);
        }
    }

    /** Soma linhas repetidas do mesmo item, em ordem de id (ordem fixa de travas). */
    private static Map<Long, Integer> somarPorEpi(NovaRequest req) {
        Map<Long, Integer> m = new java.util.TreeMap<>();
        req.itens().forEach(i -> m.merge(i.epiId(), i.quantidade(), Integer::sum));
        return m;
    }

    private void reservar(Epi e, int qtd) {
        verificarDisponivel(e, qtd);
        e.setSaldoReservado(e.getSaldoReservado() + qtd);
    }

    private static void verificarDisponivel(Epi e, int qtd) {
        if (e.getSaldoDisponivel() < qtd)
            throw new RegraNegocioException(String.format(
                    "Saldo disponível insuficiente de \"%s\": disponível %d (estoque %d, já reservado %d), solicitado %d.",
                    e.getDescricao(), e.getSaldoDisponivel(), e.getSaldoAtual(), e.getSaldoReservado(), qtd));
    }

    /** Sem usuário no contexto = chamada interna do sistema. */
    private static boolean podeReservar(Usuario u) {
        return u == null || u.getPerfil() == null || u.getPerfil().podeReservar();
    }

    // ================================================================== retirada biométrica
    /**
     * Não lança exceção quando o rosto não confere: devolve {@code aprovado=false} e registra a falha.
     * Erros de regra (requisição já retirada, colaborador não autorizado, limite de tentativas) são 422.
     */
    @Transactional
    public ResultadoRetirada retirarFacial(Long id, RetiradaFacialRequest req, String ip) {
        RequisicaoMaterial r = obterPendente(id);
        Funcionario f = colaboradorPermitido(r, req.funcionarioId());
        Usuario operador = usuarioLogado.atual();
        Long operadorId = operador != null ? operador.getId() : null;

        int restantes = tentativasRestantes(id);
        if (restantes <= 0)
            throw new RegraNegocioException("Limite de " + tentativasMaximas + " tentativas faciais em " + janelaMinutos
                    + " min atingido para esta requisição. Use a retirada por contingência.");

        String motivo = null;
        if (req.scoreDeteccao() < biometria.getScoreDeteccaoMinimo())
            motivo = String.format("Confiança de detecção baixa (%.2f < %.2f). Ajuste a iluminação e centralize o rosto.",
                    req.scoreDeteccao(), biometria.getScoreDeteccaoMinimo());
        else if (!Boolean.TRUE.equals(req.vivacidadeAprovada()))
            motivo = "Prova de vida não concluída: movimente levemente a cabeça quando solicitado.";

        BiometriaService.Verificacao v = motivo == null ? biometria.verificar(f.getId(), req.amostras()) : null;
        if (v != null && !v.aprovado()) motivo = v.motivo();

        if (motivo != null) {
            auditoria.registrar(new Registro(Evento.RETIRADA_FACIAL, false, f.getId(), id, operadorId, null,
                    v != null ? v.score() : req.scoreDeteccao(), v != null ? v.distancia() : null, motivo, ip));
            return new ResultadoRetirada(false, motivo, v != null ? escala(v.score()) : null, restantes - 1, Response.of(r));
        }

        efetivar(r, f, MetodoValidacao.FACIAL, escala(v.score()), operador, null, null);
        auditoria.registrar(new Registro(Evento.RETIRADA_FACIAL, true, f.getId(), id, operadorId, null,
                v.score(), v.distancia(), "Retirada aprovada · OS " + r.getOrdemServico().getNumero(), ip));
        return new ResultadoRetirada(true, "Identidade confirmada. Retirada registrada.", escala(v.score()), null, Response.of(r));
    }

    /** Fallback auditado: PIN do colaborador + credenciais de um supervisor (ADMIN) + justificativa. */
    @Transactional
    public ResultadoRetirada retirarContingencia(Long id, RetiradaContingenciaRequest req, String ip) {
        RequisicaoMaterial r = obterPendente(id);
        Funcionario f = colaboradorPermitido(r, req.funcionarioId());
        Usuario operador = usuarioLogado.atual();
        Long operadorId = operador != null ? operador.getId() : null;

        if (tentativasRestantes(id, Evento.RETIRADA_CONTINGENCIA) <= 0)
            throw new RegraNegocioException("Limite de tentativas de contingência atingido. Aguarde " + janelaMinutos + " minutos.");

        Usuario supervisor = usuarioRepo.findByEmailIgnoreCase(req.supervisorEmail().trim())
                .filter(u -> u.getAtivo() && u.getPerfil() == Usuario.Perfil.ADMIN
                        && encoder.matches(req.supervisorSenha(), u.getSenhaHash()))
                .orElse(null);

        String motivo = null;
        if (!biometria.possuiPin(f.getId()))
            motivo = "Colaborador sem PIN cadastrado. Cadastre a biometria/PIN em Funcionários.";
        else if (!biometria.pinConfere(f.getId(), req.pin()))
            motivo = "PIN do colaborador incorreto";
        else if (supervisor == null)
            motivo = "Autorização negada: e-mail/senha de supervisor (perfil Administrador) inválidos";

        if (motivo != null) {
            auditoria.registrar(new Registro(Evento.RETIRADA_CONTINGENCIA, false, f.getId(), id, operadorId,
                    supervisor != null ? supervisor.getId() : null, null, null, motivo, ip));
            throw new RegraNegocioException(motivo);
        }

        String just = req.justificativa().trim();
        efetivar(r, f, MetodoValidacao.CONTINGENCIA, null, operador, supervisor, just);
        auditoria.registrar(new Registro(Evento.RETIRADA_CONTINGENCIA, true, f.getId(), id, operadorId,
                supervisor.getId(), null, null, "Autorizado por " + supervisor.getNome() + ": " + just, ip));
        return new ResultadoRetirada(true, "Retirada registrada por contingência (autorizada por " + supervisor.getNome() + ").",
                null, null, Response.of(r));
    }

    /** Baixa definitiva: uma saída ENTREGA por item, vinculada à OS, e custo de peças atualizado. */
    private void efetivar(RequisicaoMaterial r, Funcionario f, MetodoValidacao metodo, BigDecimal score,
                          Usuario operador, Usuario supervisor, String justificativa) {
        OrdemServico os = r.getOrdemServico();
        if (!os.isAberta())
            throw new RegraNegocioException("A OS " + os.getNumero() + " não está mais aberta");

        String origem = "Retirada OS nº " + os.getNumero() + (metodo == MetodoValidacao.FACIAL
                ? " · biometria facial (score " + score + ")"
                : " · contingência autorizada por " + supervisor.getNome());
        BigDecimal total = BigDecimal.ZERO;

        for (RequisicaoItem i : r.getItens()) {
            Epi e = travar(i.getEpi().getId());
            int q = i.getQuantidade();
            if (e.getSaldoAtual() < q)
                throw new RegraNegocioException(String.format(
                        "Saldo físico de \"%s\" insuficiente (%d) para retirar %d. Verifique o inventário.",
                        e.getDescricao(), e.getSaldoAtual(), q));
            e.setSaldoAtual(e.getSaldoAtual() - q);
            e.setSaldoReservado(Math.max(0, e.getSaldoReservado() - q));

            Movimentacao m = new Movimentacao();
            m.setData(LocalDate.now());
            m.setTipo(TipoMovimentacao.ENTREGA);
            m.setEpi(e);
            m.setFuncionario(f);
            m.setQuantidade(q);
            m.setValorUnitario(e.getValorUnitario());
            m.setObservacoes(origem.length() > 255 ? origem.substring(0, 255) : origem);
            m.setRegistradoPor(operador);
            m.setOrdemServico(os);
            m.setRequisicao(r);
            m.setMetodoValidacao(metodo);
            m.setScoreBiometrico(score);
            m.calcularTotal();
            movRepo.save(m);

            i.setValorUnitario(e.getValorUnitario());
            i.setMovimentacao(m);
            total = total.add(m.getValorTotal());
        }

        os.setCustoPecas(os.getCustoPecas().add(total));
        if (os.getStatus() == OrdemServico.Status.PENDENTE) os.setStatus(OrdemServico.Status.EM_ANDAMENTO);

        r.setStatus(Status.RETIRADO);
        r.setRetiradoEm(LocalDateTime.now());
        r.setRetiradoPor(f);
        r.setMetodoValidacao(metodo);
        r.setScoreBiometrico(score);
        r.setAtendidoPor(operador);
        r.setAutorizadoPor(supervisor);
        r.setJustificativa(justificativa);
        r.setValorTotal(total);
    }

    // ================================================================== apoio
    private Funcionario colaboradorPermitido(RequisicaoMaterial r, Long funcionarioId) {
        Funcionario f = funcionario(funcionarioId);
        if (!f.getAtivo()) throw new RegraNegocioException("Colaborador " + f.getNome() + " está inativo");
        var autorizado = r.getFuncionarioAutorizado();
        if (autorizado != null && !autorizado.getId().equals(f.getId()))
            throw new RegraNegocioException("Esta requisição só pode ser retirada por " + autorizado.getNome()
                    + " (matrícula " + autorizado.getMatricula() + ")");
        return f;
    }

    private int tentativasRestantes(Long requisicaoId) {
        return tentativasRestantes(requisicaoId, Evento.RETIRADA_FACIAL);
    }

    private int tentativasRestantes(Long requisicaoId, Evento evento) {
        long falhas = logRepo.countByRequisicaoIdAndEventoAndSucessoFalseAndDataHoraAfter(
                requisicaoId, evento, LocalDateTime.now().minusMinutes(janelaMinutos));
        return (int) Math.max(0, tentativasMaximas - falhas);
    }

    private RequisicaoMaterial obter(Long id) {
        return repo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Requisição", id));
    }

    private RequisicaoMaterial obterPendente(Long id) {
        RequisicaoMaterial r = obter(id);
        if (r.getStatus() == Status.RETIRADO) throw new RegraNegocioException("Esta requisição já foi retirada");
        if (r.getStatus() == Status.CANCELADA) throw new RegraNegocioException("Esta requisição foi cancelada");
        if (r.getStatus() == Status.REJEITADA) throw new RegraNegocioException("Esta solicitação foi rejeitada");
        if (r.getStatus() == Status.SOLICITADA)
            throw new RegraNegocioException("Esta solicitação ainda aguarda aprovação da manutenção/almoxarifado");
        return r;
    }

    private Epi travar(Long epiId) {
        return epiRepo.travar(epiId).orElseThrow(() -> new RecursoNaoEncontradoException("EPI", epiId));
    }

    private Funcionario funcionario(Long id) {
        return funcionarioRepo.findById(id).orElseThrow(() -> new RecursoNaoEncontradoException("Funcionário", id));
    }

    private static BigDecimal escala(double v) {
        return BigDecimal.valueOf(v).setScale(4, RoundingMode.HALF_UP);
    }

    private static String vazio(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
