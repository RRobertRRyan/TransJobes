package br.com.transjobes.epi.service.planilha;

import br.com.transjobes.epi.dto.EpiDTO;
import br.com.transjobes.epi.dto.FuncionarioDTO;
import br.com.transjobes.epi.dto.MovimentacaoFiltro;
import br.com.transjobes.epi.dto.PlanilhaDTO.EncarregadoResumo;
import br.com.transjobes.epi.model.Movimentacao;
import br.com.transjobes.epi.model.StatusEstoque;
import br.com.transjobes.epi.model.TipoMovimentacao;
import br.com.transjobes.epi.model.Usuario;
import br.com.transjobes.epi.model.requisicao.MetodoValidacao;
import br.com.transjobes.epi.model.requisicao.RequisicaoMaterial;
import br.com.transjobes.epi.repository.UsuarioRepository;
import br.com.transjobes.epi.service.EpiService;
import br.com.transjobes.epi.service.FuncionarioService;
import br.com.transjobes.epi.service.MovimentacaoService;
import br.com.transjobes.epi.service.planilha.EscritorPlanilha.Col;
import br.com.transjobes.epi.service.planilha.EscritorPlanilha.Tipo;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Stream;

/**
 * Planilhas modelo e relatórios .xlsx (estoque, colaboradores, entradas/saídas). Os relatórios respeitam os mesmos
 * filtros das telas. O acesso é restrito ao almoxarifado no controller e na configuração de segurança: estes
 * arquivos têm custos (R$), fornecedores e dados pessoais (CPF) e não podem chegar ao perfil ENCARREGADO.
 */
@Service
@RequiredArgsConstructor
public class ExportacaoPlanilhaService {

    private final EpiService epiService;
    private final FuncionarioService funcionarioService;
    private final MovimentacaoService movService;
    private final UsuarioRepository usuarioRepo;

    private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");
    private static final Map<TipoMovimentacao, String> TIPO = Map.of(
            TipoMovimentacao.ENTRADA, "Entrada", TipoMovimentacao.ENTREGA, "Entrega",
            TipoMovimentacao.DEVOLUCAO, "Devolução", TipoMovimentacao.BAIXA, "Baixa");
    private static final Map<StatusEstoque, String> STATUS = Map.of(
            StatusEstoque.ABAIXO_MINIMO, "Abaixo do mínimo", StatusEstoque.OK, "OK", StatusEstoque.ACIMA_MAXIMO, "Acima do máximo");

    // ================================================================== planilha modelo

    public byte[] modelo(ModeloPlanilha m) {
        try (EscritorPlanilha xl = new EscritorPlanilha()) {
            List<Col> cols = m.colunasDoModelo().stream().map(c -> new Col(c.cabecalho(), Tipo.TEXTO, c.obrigatoria())).toList();
            var aba = xl.aba(m.aba(), cols).cabecalho();
            for (int i = 0; i < m.colunasDoModelo().size(); i++) {
                String campo = m.colunasDoModelo().get(i).campo();
                if (Set.of("codigo", "matricula", "cpf", "ca", "documento").contains(campo)) aba.colunaTexto(i);
                if (campo.equals("ativo")) aba.lista(i, List.of("Sim", "Não"), true);
                if (campo.equals("setor")) aba.lista(i, usuarioRepo.setoresDeEncarregados().stream().sorted().toList(), false);
            }
            aba.finalizar();

            var instr = xl.aba("Instruções", List.of(new Col("Coluna", Tipo.TEXTO), new Col("Obrigatória", Tipo.TEXTO),
                    new Col("Formato", Tipo.TEXTO), new Col("Exemplo", Tipo.TEXTO), new Col("Observação", Tipo.TEXTO)));
            instr.titulo("Importação de " + m.aba().toLowerCase(Locale.ROOT) + " — preencha a aba \"" + m.aba()
                    + "\" a partir da linha 2 (colunas em vermelho são obrigatórias). Não altere os nomes do cabeçalho.");
            instr.cabecalho();
            for (var c : m.colunasDoModelo())
                instr.linha(c.titulo(), c.obrigatoria() ? "Sim" : "Não", c.formato(), c.exemplo(), c.ajuda());
            instr.linha();
            instr.linha("Limites", "", "até 20.000 linhas por aba e 20 MB por arquivo (.xlsx ou .csv separado por ;)", "", "");
            instr.linha("Erros", "", "linhas com erro não são gravadas; o sistema lista \"Linha N: motivo\"", "",
                    "corrija só essas linhas e envie de novo");
            instr.finalizar();
            return xl.bytes();
        }
    }

    // ================================================================== estoque

    public byte[] estoque(String busca, String categoria, StatusEstoque status) {
        List<EpiDTO.Response> itens = epiService.listar(busca, categoria, status);
        try (EscritorPlanilha xl = new EscritorPlanilha()) {
            var aba = xl.aba("Estoque", List.of(
                    new Col("Código", Tipo.TEXTO), new Col("Descrição", Tipo.TEXTO), new Col("Categoria", Tipo.TEXTO),
                    new Col("CA", Tipo.TEXTO), new Col("Validade do CA", Tipo.DATA), new Col("Estoque mínimo", Tipo.INTEIRO),
                    new Col("Estoque máximo", Tipo.INTEIRO), new Col("Saldo", Tipo.INTEIRO), new Col("Reservado p/ OS", Tipo.INTEIRO),
                    new Col("Disponível", Tipo.INTEIRO), new Col("Valor unitário", Tipo.MOEDA), new Col("Valor em estoque", Tipo.MOEDA),
                    new Col("Situação", Tipo.TEXTO), new Col("CA vencido", Tipo.TEXTO), new Col("Observações", Tipo.TEXTO)));
            aba.titulo(titulo("Estoque de EPIs e uniformes", filtros("Busca", busca, "Categoria", categoria,
                    "Situação", status != null ? STATUS.get(status) : null)));
            aba.cabecalho();
            for (var e : itens)
                aba.linha(e.codigo(), e.descricao(), e.categoria(), e.ca(), e.validadeCa(), e.estoqueMinimo(), e.estoqueMaximo(),
                        e.saldoAtual(), e.saldoReservado(), e.saldoDisponivel(), e.valorUnitario(), e.valorEmEstoque(),
                        STATUS.get(e.status()), e.caVencido(), e.observacoes());
            aba.total("Total (" + itens.size() + " itens)", 7, 8, 9, 11);
            aba.finalizar();
            return xl.bytes();
        }
    }

    // ================================================================== colaboradores

    public byte[] colaboradores(String busca, String cargo, Boolean ativo, String setor) {
        List<FuncionarioDTO.Response> lista = funcionarioService.listar(busca, cargo, ativo).stream()
                .filter(f -> vazio(setor) || mesmoTexto(f.setor(), setor)).toList();
        try (EscritorPlanilha xl = new EscritorPlanilha()) {
            var aba = xl.aba("Colaboradores", List.of(
                    new Col("Matrícula", Tipo.TEXTO), new Col("Nome", Tipo.TEXTO), new Col("CPF", Tipo.TEXTO),
                    new Col("Cargo", Tipo.TEXTO), new Col("Setor / equipe", Tipo.TEXTO), new Col("Data de admissão", Tipo.DATA),
                    new Col("Ativo", Tipo.TEXTO), new Col("Itens recebidos", Tipo.INTEIRO), new Col("Custo total de EPI", Tipo.MOEDA),
                    new Col("Última retirada", Tipo.DATA), new Col("Biometria cadastrada", Tipo.TEXTO), new Col("Observações", Tipo.TEXTO)));
            aba.titulo(titulo("Colaboradores", filtros("Busca", busca, "Cargo", cargo, "Setor / equipe", setor,
                    "Situação", ativo == null ? null : ativo ? "Ativos" : "Inativos")));
            aba.cabecalho();
            for (var f : lista)
                aba.linha(f.matricula(), f.nome(), f.cpf(), f.cargo(), f.setor(), f.dataAdmissao(), f.ativo(),
                        f.itensRecebidos(), f.custoTotal(), f.ultimaRetirada(), f.biometriaCadastrada(), f.observacoes());
            aba.total("Total (" + lista.size() + " colaboradores)", 7, 8);
            aba.finalizar();
            return xl.bytes();
        }
    }

    // ================================================================== entradas e saídas

    /**
     * Relatório de movimentações (entradas ou saídas) pelo período e filtros da tela, mais setor/equipe e encarregado
     * solicitante. Cada saída traz o colaborador, a equipe, quem pediu e se a solicitação tinha foto do EPI.
     */
    @Transactional(readOnly = true)
    public byte[] movimentacoes(MovimentacaoFiltro filtro, String setor, Long encarregadoId) {
        String nomeEncarregado = encarregadoId == null ? null
                : usuarioRepo.findById(encarregadoId).map(Usuario::getNome).orElse("#" + encarregadoId);
        List<Movimentacao> movs = movService.buscarEntidades(filtro).stream()
                .filter(m -> vazio(setor) || mesmoTexto(setorDe(m), setor))
                .filter(m -> encarregadoId == null || (encarregadoDe(m) != null && encarregadoDe(m).getId().equals(encarregadoId)))
                .toList();
        boolean soEntradas = filtro.tipos() != null && filtro.tipos().size() == 1 && filtro.tipos().get(0) == TipoMovimentacao.ENTRADA;

        try (EscritorPlanilha xl = new EscritorPlanilha()) {
            var aba = xl.aba(soEntradas ? "Entradas" : "Movimentações", List.of(
                    new Col("Data", Tipo.DATA), new Col("Tipo", Tipo.TEXTO), new Col("Código", Tipo.TEXTO),
                    new Col("Item", Tipo.TEXTO), new Col("CA", Tipo.TEXTO), new Col("Categoria", Tipo.TEXTO),
                    new Col("Quantidade", Tipo.INTEIRO), new Col("Valor unitário", Tipo.MOEDA), new Col("Valor total", Tipo.MOEDA),
                    new Col("Colaborador", Tipo.TEXTO), new Col("Matrícula", Tipo.TEXTO), new Col("Setor / equipe", Tipo.TEXTO),
                    new Col("Encarregado solicitante", Tipo.TEXTO), new Col("Solicitação nº", Tipo.INTEIRO), new Col("OS nº", Tipo.INTEIRO),
                    new Col("Foto anexada", Tipo.TEXTO), new Col("Validação da retirada", Tipo.TEXTO),
                    new Col("Nota fiscal / documento", Tipo.TEXTO), new Col("Fornecedor", Tipo.TEXTO),
                    new Col("Registrado por", Tipo.TEXTO), new Col("Registrado em", Tipo.DATA_HORA), new Col("Observações", Tipo.TEXTO)));
            String tipos = filtro.tipos() == null || filtro.tipos().isEmpty() ? null
                    : String.join(", ", filtro.tipos().stream().map(TIPO::get).toList());
            aba.titulo(titulo(soEntradas ? "Entradas de estoque" : "Movimentações de EPIs", filtros(
                    "Período", periodo(filtro.inicio(), filtro.fim()), "Tipos", tipos, "Categoria", filtro.categoria(),
                    "Setor / equipe", setor, "Encarregado", nomeEncarregado, "Busca", filtro.busca(),
                    "Item", filtro.epiId() != null && !movs.isEmpty() && filtro.epiId().equals(movs.get(0).getEpi().getId())
                            ? movs.get(0).getEpi().getDescricao() : filtro.epiId() != null ? "#" + filtro.epiId() : null,
                    "Colaborador", filtro.funcionarioId() != null && !movs.isEmpty() && movs.get(0).getFuncionario() != null
                            ? movs.get(0).getFuncionario().getNome() : filtro.funcionarioId() != null ? "#" + filtro.funcionarioId() : null)));
            aba.cabecalho();
            for (Movimentacao m : movs) {
                RequisicaoMaterial r = m.getRequisicao();
                Usuario enc = encarregadoDe(m);
                int fotos = r != null && r.getAnexos() != null ? r.getAnexos().size() : 0;
                aba.linha(m.getData(), TIPO.get(m.getTipo()), m.getEpi().getCodigo(), m.getEpi().getDescricao(), m.getEpi().getCa(),
                        m.getEpi().getCategoria(), m.getQuantidade(), m.getValorUnitario(), m.getValorTotal(),
                        m.getFuncionario() != null ? m.getFuncionario().getNome() : null,
                        m.getFuncionario() != null ? m.getFuncionario().getMatricula() : null,
                        setorDe(m), enc != null ? enc.getNome() : null,
                        r != null ? r.getId() : null,
                        m.getOrdemServico() != null ? m.getOrdemServico().getNumero() : null,
                        fotos > 0 ? "Sim (" + fotos + ")" : "Não",
                        m.getMetodoValidacao() == MetodoValidacao.FACIAL ? "Biometria facial"
                                : m.getMetodoValidacao() == MetodoValidacao.CONTINGENCIA ? "Contingência" : null,
                        m.getDocumento(), m.getFornecedor(),
                        m.getRegistradoPor() != null ? m.getRegistradoPor().getNome() : null, m.getCriadoEm(), m.getObservacoes());
            }
            aba.total("Total (" + movs.size() + " registros)", 6, 8);
            aba.finalizar();
            return xl.bytes();
        }
    }

    /** Encarregados (filtro do relatório de saídas). */
    public List<EncarregadoResumo> encarregados() {
        return usuarioRepo.findByPerfilOrderByNomeAsc(Usuario.Perfil.ENCARREGADO).stream()
                .map(u -> new EncarregadoResumo(u.getId(), u.getNome(), u.getSetor())).toList();
    }

    // ================================================================== auxiliares

    /** Equipe da movimentação: a da solicitação (pedido de equipe) ou, na falta, o setor do colaborador. */
    static String setorDe(Movimentacao m) {
        if (m.getRequisicao() != null && m.getRequisicao().getSetor() != null) return m.getRequisicao().getSetor();
        return m.getFuncionario() != null ? m.getFuncionario().getSetor() : null;
    }

    /** Quem pediu, quando o pedido partiu de um encarregado. */
    static Usuario encarregadoDe(Movimentacao m) {
        RequisicaoMaterial r = m.getRequisicao();
        if (r == null || r.getCriadoPor() == null) return null;
        return r.getCriadoPor().getPerfil() == Usuario.Perfil.ENCARREGADO ? r.getCriadoPor() : null;
    }

    private static boolean vazio(String s) { return s == null || s.isBlank(); }

    private static boolean mesmoTexto(String a, String b) {
        return a != null && b != null && PlanilhaUtil.normalizar(a).equals(PlanilhaUtil.normalizar(b));
    }

    static String periodo(LocalDate i, LocalDate f) {
        if (i == null && f == null) return null;
        return (i != null ? i.format(PlanilhaUtil.DATA_BR) : "início") + " a " + (f != null ? f.format(PlanilhaUtil.DATA_BR) : "hoje");
    }

    static String filtros(String... paresRotuloValor) {
        List<String> partes = new ArrayList<>();
        for (int i = 0; i + 1 < paresRotuloValor.length; i += 2)
            if (!vazio(paresRotuloValor[i + 1])) partes.add(paresRotuloValor[i] + ": " + paresRotuloValor[i + 1]);
        return partes.isEmpty() ? "sem filtros" : String.join(" · ", partes);
    }

    static String titulo(String relatorio, String filtros) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        return Stream.of(relatorio, filtros, "gerado em " + LocalDateTime.now().format(DATA_HORA)
                        + (auth != null ? " por " + auth.getName() : ""))
                .reduce((a, b) -> a + " — " + b).orElse(relatorio);
    }
}
