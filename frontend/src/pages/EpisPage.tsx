import { useEffect, useMemo, useState, type KeyboardEvent } from 'react';
import { useSearchParams } from 'react-router-dom';
import { BookOpenCheck, Boxes, Download, HardHat, Link2Off, Plus, ShieldAlert, ShieldCheck, TrendingUp, Upload, Warehouse, X } from 'lucide-react';
import { dashboardApi, epiApi, planilhaApi, type EpiFiltro } from '@/api/services';
import { MODO_DEMO, mensagemErro } from '@/api/http';
import ModalImportacaoPlanilha from '@/components/ui/ModalImportacaoPlanilha';
import BuscaCatalogoEpi from '@/components/epi/BuscaCatalogoEpi';
import ModalImportarBook from '@/components/epi/ModalImportarBook';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal } from '@/components/ui/Modal';
import { StatusBadge } from '@/components/ui/Badges';
import { DonutChart, RankingChart } from '@/components/charts/Charts';
import { CATEGORIAS, type Epi, type EpiForm } from '@/types';
import { CATEGORIA_POR_TIPO, situacaoCa, type CatalogoEpi } from '@/types/catalogo';
import { data, moeda, numero } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const VAZIO: EpiForm = {
  codigo: '', descricao: '', categoria: CATEGORIAS[0], ca: '', validadeCa: '',
  estoqueMinimo: 0, estoqueMaximo: 0, valorUnitario: 0, observacoes: '', codigoBarras: '', catalogoId: null,
};
/** Campo de leitura do código de barras: o Enter do leitor não envia o formulário. */
const semEnviar = (e: KeyboardEvent<HTMLInputElement>) => { if (e.key === 'Enter') e.preventDefault(); };
const STATUS_ROTULO: Record<string, string> = { ABAIXO_MINIMO: 'Abaixo do mínimo', OK: 'OK', ACIMA_MAXIMO: 'Acima do máximo' };

export default function EpisPage() {
  const { podeEditar } = useAuth();
  const avisar = useToast();
  // Links da Visão Geral: ?status=ABAIXO_MINIMO · ?ca=vencendo · ?item=<id> (abre um item) · ?editar=<id> (abre o formulário)
  const [params, setParams] = useSearchParams();
  const statusUrl = params.get('status');
  const [filtro, setFiltro] = useState<EpiFiltro>(() => ({
    busca: '', categoria: '', status: statusUrl === 'ABAIXO_MINIMO' || statusUrl === 'OK' || statusUrl === 'ACIMA_MAXIMO' ? statusUrl : '',
  }));
  useEffect(() => { // navegar de novo para a tela com outro ?status (ex.: clique no KPI estando aqui)
    if (statusUrl === 'ABAIXO_MINIMO' || statusUrl === 'OK' || statusUrl === 'ACIMA_MAXIMO') setFiltro((f) => ({ ...f, status: statusUrl }));
  }, [statusUrl]);
  const caVencendo = params.get('ca') === 'vencendo';
  const itemUrl = Number(params.get('item')) || null;
  const editarUrl = Number(params.get('editar')) || null;
  const limparParam = (...chaves: string[]) => setParams((p) => { chaves.forEach((c) => p.delete(c)); return p; }, { replace: true });
  const lista = useCarregar(() => epiApi.listar(filtro), [filtro]);
  const limiteCa = useMemo(() => { const d = new Date(); d.setDate(d.getDate() + 90); return d.toLocaleDateString('sv-SE'); }, []);
  const linhas = useMemo(() => (lista.dados ?? [])
    .filter((e) => !caVencendo || (!!e.validadeCa && e.validadeCa < limiteCa))
    .filter((e) => !itemUrl || e.id === itemUrl)
    .sort((a, b) => (caVencendo ? (a.validadeCa ?? '').localeCompare(b.validadeCa ?? '') : 0)), [lista.dados, caVencendo, itemUrl, limiteCa]);
  const itemSel = itemUrl ? lista.dados?.find((e) => e.id === itemUrl) : null;
  const dash = useCarregar(() => dashboardApi.estoque(filtro.categoria), [filtro.categoria]);

  const [form, setForm] = useState<EpiForm>(VAZIO);
  const [editando, setEditando] = useState<Epi | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<Epi | null>(null);
  const [importar, setImportar] = useState(false);
  const [importarBook, setImportarBook] = useState(false);
  /** Item do Book Rumo escolhido no formulário (para mostrar o vínculo e avisos). */
  const [doBook, setDoBook] = useState<CatalogoEpi | null>(null);
  const [exportando, setExportando] = useState(false);

  // planilha local (o que está na tela) — usada pelos perfis só de leitura e no modo demonstração
  const exportarLocal = () => exportarXlsx('estoque-epis', linhas.map((e) => ({
    'Código': e.codigo, 'Descrição': e.descricao, 'Categoria': e.categoria, 'CA': e.ca, 'Validade do CA': e.validadeCa,
    'Estoque mínimo': e.estoqueMinimo, 'Estoque máximo': e.estoqueMaximo, 'Saldo': e.saldoAtual,
    'Reservado p/ OS': e.saldoReservado, 'Disponível': e.saldoDisponivel, 'Valor unitário': e.valorUnitario,
    'Valor em estoque': e.valorEmEstoque, 'Situação': STATUS_ROTULO[e.status],
  })), { aba: 'Estoque de EPIs' });
  // relatório do servidor com os filtros ativos (cabeçalho formatado, totais, proteção contra fórmulas)
  async function exportarPlanilha() {
    setExportando(true);
    try {
      if (MODO_DEMO) exportarLocal();
      else await planilhaApi.exportarEstoque(filtro);
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExportando(false);
    }
  }

  const abrir = (epi?: Epi) => {
    setEditando(epi ?? null);
    setForm(epi ? { ...epi, ca: epi.ca ?? '', validadeCa: epi.validadeCa ?? '', observacoes: epi.observacoes ?? '',
      codigoBarras: epi.codigoBarras ?? '', catalogoId: epi.catalogoId ?? null } : VAZIO);
    setDoBook(null);
    setModal(true);
  };
  useEffect(() => { // ?editar=<id>: abre o formulário assim que a lista chegar
    if (!editarUrl || !lista.dados) return;
    const e = lista.dados.find((x) => x.id === editarUrl);
    if (e && podeEditar) abrir(e);
    limparParam('editar');
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [editarUrl, lista.dados]);
  const set = <K extends keyof EpiForm>(k: K, v: EpiForm[K]) => setForm((f) => ({ ...f, [k]: v }));

  /**
   * Item do Book Rumo escolhido: preenche CA e validade (e, num EPI novo, descrição, código e categoria).
   * Na edição, descrição e código ficam como estão (podem estar em uso nas planilhas e relatórios).
   */
  function selecionarDoBook(i: CatalogoEpi) {
    const anterior = doBook;
    // campo vazio ou ainda com o valor do item escolhido antes = pode trocar; digitado pela pessoa = fica
    const trocavel = (atual: string | null | undefined, doAnterior: string | null | undefined) => !atual || (!!anterior && atual === doAnterior);
    setDoBook(i);
    setForm((f) => ({
      ...f,
      catalogoId: i.id,
      ca: i.ca ?? '',
      validadeCa: i.validadeCa ?? '',
      codigoBarras: trocavel(f.codigoBarras, anterior?.codigoBarras) ? i.codigoBarras ?? f.codigoBarras ?? '' : f.codigoBarras,
      ...(editando ? {} : {
        descricao: trocavel(f.descricao, anterior?.nomeSap.slice(0, 120)) ? i.nomeSap.slice(0, 120) : f.descricao,
        codigo: trocavel(f.codigo, (anterior?.sapFerrovia[0] ?? '').slice(0, 20)) ? (i.sapFerrovia[0] ?? '').slice(0, 20) : f.codigo,
        categoria: CATEGORIA_POR_TIPO[i.tipo] ?? f.categoria,
      }),
    }));
  }
  const situacao = situacaoCa(form.validadeCa);
  const outrosNoEstoque = doBook?.estoque.filter((e) => e.id !== editando?.id) ?? [];

  async function salvar() {
    setSalvando(true);
    try {
      // "" e 0 = remover código de barras / vínculo com o book (null manteria o valor atual)
      const payload = { ...form, validadeCa: form.validadeCa || null, codigoBarras: form.codigoBarras ?? '', catalogoId: form.catalogoId ?? 0 };
      if (editando) await epiApi.atualizar(editando.id, payload);
      else await epiApi.criar(payload);
      const msg = editando ? 'EPI atualizado.' : 'EPI cadastrado.';
      // regra da Rumo: EPI cadastrado com CA válido (por ora só avisa, não bloqueia)
      if (form.ca && situacaoCa(form.validadeCa) === 'vencido') avisar(`${msg} Atenção: CA vencido — a Rumo exige CA válido.`, true);
      else avisar(msg);
      setModal(false);
      lista.recarregar(); dash.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      await epiApi.excluir(excluir.id);
      avisar('EPI excluído.');
      lista.recarregar(); dash.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  const colunas: Coluna<Epi>[] = [
    { chave: 'codigo', titulo: 'Código', valor: (e) => Number(e.codigo) || e.codigo },
    { chave: 'descricao', titulo: 'Descrição', render: (e) => <strong>{e.descricao}</strong> },
    { chave: 'categoria', titulo: 'Categoria' },
    { chave: 'ca', titulo: 'CA', render: (e) => e.ca ?? '—' },
    { chave: 'validadeCa', titulo: 'Validade CA', render: (e) => (
      <span style={{ color: e.caVencido ? 'var(--danger)' : e.validadeCa && e.validadeCa < limiteCa ? 'var(--warn-texto)' : undefined }}
        title={e.caVencido ? 'CA vencido' : e.validadeCa && e.validadeCa < limiteCa ? 'CA vence em até 90 dias' : undefined}>
        {data(e.validadeCa)}{e.caVencido ? ' · vencido' : ''}</span>) },
    { chave: 'estoqueMinimo', titulo: 'Mín', numerica: true },
    { chave: 'estoqueMaximo', titulo: 'Máx', numerica: true },
    { chave: 'saldoAtual', titulo: 'Saldo', numerica: true, render: (e) => <strong>{numero(e.saldoAtual)}</strong> },
    { chave: 'saldoReservado', titulo: 'Reservado OS', numerica: true, render: (e) => (e.saldoReservado
      ? <span className="badge badge--info" title="Reservado para requisições de OS aguardando retirada">{numero(e.saldoReservado)}</span> : '—') },
    { chave: 'saldoDisponivel', titulo: 'Disponível', numerica: true, render: (e) => numero(e.saldoDisponivel) },
    { chave: 'valorUnitario', titulo: 'Valor unit.', numerica: true, render: (e) => moeda(e.valorUnitario) },
    { chave: 'valorEmEstoque', titulo: 'Valor estoque', numerica: true, render: (e) => moeda(e.valorEmEstoque) },
    { chave: 'status', titulo: 'Status', render: (e) => <StatusBadge status={e.status} /> },
  ];

  const d = dash.dados;
  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Estoque de EPIs e Uniformes</h2>
          <p>Cadastro de itens, níveis mínimo/máximo e situação do estoque.</p>
        </div>
        {podeEditar && (
          <div className="acoes-cabecalho">
            <button className="btn" onClick={() => setImportarBook(true)} title="Importar o epis.json do Book de EPIs da Rumo">
              <BookOpenCheck size={16} /> Importar Book Rumo
            </button>
            <button className="btn" onClick={() => setImportar(true)}><Upload size={16} /> Importar planilha</button>
            <button className="btn" onClick={exportarPlanilha} disabled={exportando}>
              <Download size={16} /> {exportando ? 'Gerando…' : 'Exportar planilha'}
            </button>
            <button className="btn btn--primario" onClick={() => abrir()}><Plus size={16} /> Novo EPI</button>
          </div>
        )}
      </div>

      {d && (
        <div className="kpis">
          <KpiCard rotulo="Itens cadastrados" valor={numero(d.totalItens)} icone={HardHat} />
          <KpiCard rotulo="Unidades em estoque" valor={numero(d.unidadesEmEstoque)} icone={Boxes} cor="var(--chart-2)" />
          <KpiCard rotulo="Valor em estoque" valor={moeda(d.valorEmEstoque)} icone={Warehouse} />
          <KpiCard rotulo="Abaixo do mínimo" valor={numero(d.abaixoMinimo)} icone={ShieldAlert} cor="var(--danger)" />
          <KpiCard rotulo="Acima do máximo" valor={numero(d.acimaMaximo)} icone={TrendingUp} cor="var(--warn)" />
          <KpiCard rotulo="CA vencido" valor={numero(d.caVencido)} icone={ShieldCheck} cor="var(--danger)" />
        </div>
      )}

      {d && (
        <div className="grade-2">
          <Card titulo="Valor em estoque por categoria">
            <RankingChart dados={d.valorPorCategoria} />
          </Card>
          <Card titulo="Situação dos itens">
            <DonutChart campo="quantidade" dados={d.statusDistribuicao.map((s) => ({ ...s, nome: STATUS_ROTULO[s.nome] }))}
              cores={['var(--danger)', 'var(--chart-1)', 'var(--warn)']} />
          </Card>
        </div>
      )}

      <Card semPadding>
        <div className="filtros">
          <Campo label="Buscar">
            <input placeholder="Descrição, código, CA ou código de barras" value={filtro.busca}
              onChange={(e) => setFiltro({ ...filtro, busca: e.target.value })} />
          </Campo>
          <Campo label="Categoria">
            <select value={filtro.categoria} onChange={(e) => setFiltro({ ...filtro, categoria: e.target.value })}>
              <option value="">Todas</option>
              {CATEGORIAS.map((c) => <option key={c}>{c}</option>)}
            </select>
          </Campo>
          <Campo label="Status">
            <select value={filtro.status} onChange={(e) => { setFiltro({ ...filtro, status: e.target.value as EpiFiltro['status'] }); limparParam('status'); }}>
              <option value="">Todos</option>
              <option value="ABAIXO_MINIMO">Abaixo do mínimo</option>
              <option value="OK">OK</option>
              <option value="ACIMA_MAXIMO">Acima do máximo</option>
            </select>
          </Campo>
          {!podeEditar && (
            <button className="btn" style={{ marginLeft: 'auto' }} onClick={exportarLocal}>
              <Download size={16} /> Exportar Excel
            </button>
          )}
        </div>
        {(caVencendo || itemUrl) && (
          <div className="filtro-ativo">
            {caVencendo && (
              <span className="chip-filtro">CA vencido ou vencendo em até 90 dias · {numero(linhas.length)}
                <button type="button" aria-label="Remover filtro de CA" onClick={() => limparParam('ca')}><X size={14} /></button></span>
            )}
            {itemUrl && (
              <span className="chip-filtro">Item: {itemSel?.descricao ?? `#${itemUrl}`}
                <button type="button" aria-label="Mostrar todos os itens" onClick={() => limparParam('item')}><X size={14} /></button></span>
            )}
          </div>
        )}
        <DataTable colunas={colunas} dados={linhas} porPagina={null} rotuloContador={['item', 'itens']}
          onEditar={podeEditar ? abrir : undefined}
          onExcluir={podeEditar ? setExcluir : undefined} />
      </Card>

      <FormModal titulo={editando ? `Editar EPI · ${editando.descricao}` : 'Novo EPI'} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        <div className="campo inteiro">
          <span className="campo__rotulo">Buscar no Book Rumo (CA, SAP, descrição ou código de barras)</span>
          <BuscaCatalogoEpi onSelecionar={selecionarDoBook} onCodigoNaoEncontrado={(c) => set('codigoBarras', c)} />
          {form.catalogoId != null && (
            <div className="vinculo-book">
              <BookOpenCheck size={15} aria-hidden="true" />
              <span>
                Vinculado ao Book Rumo{doBook ? <>: <strong>{doBook.epi}</strong></> : ''} (ID {form.catalogoId})
                {doBook && !doBook.exigeCa && ' · item sem CA no book (NA)'}
                {editando && doBook && ' · descrição e código não foram alterados'}
              </span>
              <button type="button" className="btn btn--link" onClick={() => { set('catalogoId', null); setDoBook(null); }}>
                <Link2Off size={14} /> Desvincular
              </button>
            </div>
          )}
          {outrosNoEstoque.length > 0 && (
            <small className="aviso-texto">Este item do book já está no estoque como {outrosNoEstoque.map((e) => `${e.codigo} · ${e.descricao}`).join('; ')}.</small>
          )}
        </div>
        <Campo label="Código *"><input required value={form.codigo} onChange={(e) => set('codigo', e.target.value)} /></Campo>
        <Campo label="Categoria *">
          <select value={form.categoria} onChange={(e) => set('categoria', e.target.value)}>
            {CATEGORIAS.map((c) => <option key={c}>{c}</option>)}
          </select>
        </Campo>
        <Campo label="Descrição *" inteiro><input required value={form.descricao} onChange={(e) => set('descricao', e.target.value)} /></Campo>
        <Campo label="CA (Certificado de Aprovação)"><input value={form.ca ?? ''} onChange={(e) => set('ca', e.target.value)} /></Campo>
        <Campo label="Validade do CA">
          <input type="date" value={form.validadeCa ?? ''} onChange={(e) => set('validadeCa', e.target.value)}
            className={form.ca && situacao === 'vencido' ? 'invalido' : undefined} aria-describedby="situacao-ca" />
          {form.ca && situacao === 'vencido' && <small id="situacao-ca" className="erro-texto">CA vencido — a Rumo exige EPI com CA válido.</small>}
          {form.ca && situacao === 'vencendo' && <small id="situacao-ca" className="aviso-texto">CA vence em até 90 dias.</small>}
        </Campo>
        <Campo label="Código de barras">
          <input value={form.codigoBarras ?? ''} maxLength={64} inputMode="text" autoComplete="off"
            placeholder="Leia com o leitor ou digite" onKeyDown={semEnviar}
            onChange={(e) => set('codigoBarras', e.target.value)} />
        </Campo>
        <Campo label="Estoque mínimo *"><input type="number" min={0} required value={form.estoqueMinimo} onChange={(e) => set('estoqueMinimo', Number(e.target.value))} /></Campo>
        <Campo label="Estoque máximo *"><input type="number" min={0} required value={form.estoqueMaximo} onChange={(e) => set('estoqueMaximo', Number(e.target.value))} /></Campo>
        <Campo label="Valor unitário (R$) *"><input type="number" min={0} step="0.01" required value={form.valorUnitario} onChange={(e) => set('valorUnitario', Number(e.target.value))} /></Campo>
        <Campo label="Saldo atual">
          <input disabled value={editando ? editando.saldoAtual : 0} title="O saldo é alterado pelas entradas e saídas" />
        </Campo>
        <Campo label="Observações" inteiro><textarea rows={2} value={form.observacoes ?? ''} onChange={(e) => set('observacoes', e.target.value)} /></Campo>
      </FormModal>

      {podeEditar && (
        <ModalImportarBook aberto={importarBook} onFechar={() => setImportarBook(false)} />
      )}
      {podeEditar && (
        <ModalImportacaoPlanilha modulo="estoque" aberto={importar} onFechar={() => setImportar(false)}
          onImportado={() => { lista.recarregar(); dash.recarregar(); }} />
      )}

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={<>Excluir o EPI <strong>{excluir?.descricao}</strong>? O histórico de movimentações será mantido.</>} />
    </>
  );
}
