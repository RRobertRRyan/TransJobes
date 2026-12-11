import { useMemo, useState } from 'react';
import { CalendarDays, CornerDownLeft, Download, Droplet, Fuel, Gauge, Hourglass, ListChecks, Plus, Route } from 'lucide-react';
import { diarioApi, funcionarioApi, veiculoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useCarregar } from '@/hooks/useCarregar';
import { useAuth } from '@/context/AuthContext';
import { useToast } from '@/components/ui/Toast';
import KpiCard from '@/components/ui/KpiCard';
import Card from '@/components/ui/Card';
import DataTable, { type Coluna } from '@/components/ui/DataTable';
import { Campo, ConfirmDialog, FormModal } from '@/components/ui/Modal';
import PeriodoFiltro, { periodoPadrao } from '@/components/ui/PeriodoFiltro';
import { LinhasMensaisChart, RankingChart } from '@/components/charts/Charts';
import DiarioMensalModal from '@/components/frota/DiarioMensalModal';
import type { Diario, DiarioForm } from '@/types/frota';
import { data, hojeISO, medida, moeda, numero, semVazios } from '@/utils/format';
import { exportarXlsx } from '@/utils/xlsx';

const soma = (l: Diario[], f: (d: Diario) => number) => l.reduce((s, d) => s + f(d), 0);

/** Diário de bordo: saídas e retornos de veículos/máquinas + abastecimentos. */
export default function DiarioBordoPage() {
  const { podeFrota } = useAuth();
  const avisar = useToast();
  const [periodo, setPeriodo] = useState(periodoPadrao);
  const [veiculoId, setVeiculoId] = useState('');
  const [tipo, setTipo] = useState('');
  const [aba, setAba] = useState<'todos' | 'emUso'>('todos');

  const filtro = { ...periodo, veiculoId: veiculoId || undefined, tipo: tipo || undefined, emUso: aba === 'emUso' ? true : undefined };
  const chave = JSON.stringify(filtro);
  const lista = useCarregar(() => diarioApi.listar(filtro), [chave]);
  const veiculos = useCarregar(() => veiculoApi.listar(), []);
  const funcs = useCarregar(() => funcionarioApi.listar({ ativo: true }), []);

  const vazio = (): DiarioForm => ({
    data: hojeISO(), veiculoId: '', funcionarioId: '', motoristaNome: '', medidorSaida: '', medidorRetorno: '',
    destino: '', litros: '', valorCombustivel: '', observacoes: '',
  });
  const [form, setForm] = useState<DiarioForm>(vazio);
  const [editando, setEditando] = useState<Diario | null>(null);
  const [modal, setModal] = useState(false);
  const [salvando, setSalvando] = useState(false);
  const [excluir, setExcluir] = useState<Diario | null>(null);
  const [mensal, setMensal] = useState(false);
  const set = <K extends keyof DiarioForm>(k: K, v: DiarioForm[K]) => setForm((f) => ({ ...f, [k]: v }));
  const veicSel = veiculos.dados?.find((v) => v.id === form.veiculoId);
  const un = veicSel?.unidade ?? 'km';

  const abrir = (d?: Diario) => {
    setEditando(d ?? null);
    setForm(d ? {
      data: d.data, veiculoId: d.veiculoId, funcionarioId: d.funcionarioId ?? '', motoristaNome: d.funcionarioId ? '' : d.motorista ?? '',
      medidorSaida: d.medidorSaida, medidorRetorno: d.medidorRetorno ?? '', destino: d.destino ?? '', litros: d.litros || '',
      valorCombustivel: d.valorCombustivel || '', observacoes: d.observacoes ?? '',
    } : vazio());
    setModal(true);
  };

  async function salvar() {
    setSalvando(true);
    try {
      const payload = semVazios(form) as never;
      if (editando) await diarioApi.atualizar(editando.id, payload);
      else await diarioApi.criar(payload);
      avisar(editando ? 'Diário atualizado.' : form.medidorRetorno === '' ? 'Saída registrada. Registre o retorno quando o veículo voltar.' : 'Diário registrado.');
      setModal(false);
      lista.recarregar(); veiculos.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarExclusao() {
    if (!excluir) return;
    try {
      await diarioApi.excluir(excluir.id);
      avisar('Lançamento excluído.');
      lista.recarregar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setExcluir(null);
    }
  }

  // ---------------- indicadores do filtro atual
  const l = lista.dados ?? [];
  const km = soma(l.filter((d) => d.unidade === 'km'), (d) => d.rodado ?? 0);
  const horas = soma(l.filter((d) => d.unidade === 'h'), (d) => d.rodado ?? 0);
  const litros = soma(l, (d) => d.litros);
  const custo = soma(l, (d) => d.valorCombustivel);
  const porMes = useMemo(() => {
    const g = new Map<string, { mes: string; combustivel: number; litros: number }>();
    l.forEach((d) => {
      const k = d.data.slice(0, 7);
      const it = g.get(k) ?? { mes: k, combustivel: 0, litros: 0 };
      it.combustivel += d.valorCombustivel; it.litros += d.litros;
      g.set(k, it);
    });
    return [...g.values()].sort((a, b) => a.mes.localeCompare(b.mes));
  }, [l]);
  const porFrota = useMemo(() => {
    const g = new Map<string, { id: number; nome: string; quantidade: number; valor: number }>();
    l.forEach((d) => {
      const k = `F-${d.frotaNumero} · ${d.equipamento}`;
      const it = g.get(k) ?? { id: d.veiculoId, nome: k, quantidade: 0, valor: 0 };
      it.valor += d.valorCombustivel; it.quantidade += d.litros;
      g.set(k, it);
    });
    return [...g.values()].sort((a, b) => b.valor - a.valor).slice(0, 10);
  }, [l]);

  const colunas: Coluna<Diario>[] = [
    { chave: 'data', titulo: 'Data', render: (d) => data(d.data) },
    { chave: 'frotaNumero', titulo: 'Frota', valor: (d) => Number(d.frotaNumero), render: (d) => (
      <span><strong>F-{d.frotaNumero}</strong> <span style={{ color: 'var(--muted)' }}>{d.equipamento}</span></span>) },
    { chave: 'motorista', titulo: 'Motorista / operador', render: (d) => d.motorista ?? <span style={{ color: 'var(--muted)' }}>—</span> },
    { chave: 'medidorSaida', titulo: 'Saída', numerica: true, render: (d) => medida(d.medidorSaida, d.unidade) },
    { chave: 'medidorRetorno', titulo: 'Retorno', numerica: true, render: (d) => d.emUso
      ? <span className="badge badge--info">Em uso</span> : medida(d.medidorRetorno, d.unidade) },
    { chave: 'rodado', titulo: 'Rodado', numerica: true, render: (d) => <strong>{medida(d.rodado, d.unidade)}</strong> },
    { chave: 'litros', titulo: 'Litros', numerica: true, render: (d) => (d.litros ? numero(Math.round(d.litros * 10) / 10) : '—') },
    { chave: 'valorCombustivel', titulo: 'Combustível', numerica: true, render: (d) => (d.valorCombustivel ? moeda(d.valorCombustivel) : '—') },
    { chave: 'origem', titulo: 'Origem', render: (d) => d.origem === 'CONSOLIDADO'
      ? <span className="badge badge--neutro" title={d.observacoes ?? ''}>Consolidado mensal</span> : 'Diário' },
  ];

  return (
    <>
      <div className="cabecalho-pagina">
        <div>
          <h2 style={{ margin: 0 }}>Diário de Bordo</h2>
          <p>Saídas e retornos de veículos e máquinas, com motorista/operador, km/horímetro e abastecimento.</p>
        </div>
        {podeFrota && (
          <div className="acoes-cabecalho">
            <button className="btn" onClick={() => setMensal(true)} title="Transcrever a folha mensal do diário (modelo Trans Jobes)">
              <CalendarDays size={16} /> Lançamento mensal
            </button>
            <button className="btn btn--primario" onClick={() => abrir()}><Plus size={16} /> Nova saída</button>
          </div>
        )}
      </div>

      <div className="card filtros">
        <PeriodoFiltro valor={periodo} onChange={setPeriodo} />
        <Campo label="Tipo">
          <select value={tipo} onChange={(e) => { setTipo(e.target.value); setVeiculoId(''); }}>
            <option value="">Todos</option><option value="VEICULO">Veículos</option><option value="MAQUINA">Máquinas</option>
          </select>
        </Campo>
        <Campo label="Frota">
          <select value={veiculoId} onChange={(e) => setVeiculoId(e.target.value)}>
            <option value="">Todas</option>
            {veiculos.dados?.filter((v) => !tipo || v.tipo === tipo).map((v) => (
              <option key={v.id} value={v.id}>F-{v.frotaNumero} · {v.equipamento}</option>
            ))}
          </select>
        </Campo>
      </div>

      <div className="kpis">
        <KpiCard rotulo="Lançamentos" valor={numero(l.length)} icone={ListChecks} />
        <KpiCard rotulo="Km rodados" valor={medida(km, 'km')} icone={Route} cor="var(--chart-2)" />
        <KpiCard rotulo="Horas trabalhadas" valor={medida(horas, 'h')} icone={Hourglass} cor="var(--chart-5)" />
        <KpiCard rotulo="Litros abastecidos" valor={numero(Math.round(litros))} icone={Droplet} cor="var(--info)" />
        <KpiCard rotulo="Custo de combustível" valor={moeda(custo)} icone={Fuel} cor="var(--warn)"
          rodape={litros ? `Média ${moeda(custo / litros)}/L` : undefined} />
        <KpiCard rotulo="Em uso agora" valor={numero(l.filter((d) => d.emUso).length)} icone={Gauge} cor="var(--danger)"
          rodape="Saídas sem retorno registrado" />
      </div>

      <div className="grade-2">
        <Card titulo="Combustível por mês">
          <LinhasMensaisChart dados={porMes} series={[{ chave: 'combustivel', nome: 'Combustível (R$)', cor: 'var(--chart-1)' }]} />
        </Card>
        <Card titulo="Combustível por frota" subtitulo="Top 10 no período (R$)">
          <RankingChart dados={porFrota} />
        </Card>
      </div>

      <Card semPadding>
        <div className="abas">
          <button className={`aba ${aba === 'todos' ? 'ativa' : ''}`} onClick={() => setAba('todos')}>Todos os lançamentos</button>
          <button className={`aba ${aba === 'emUso' ? 'ativa' : ''}`} onClick={() => setAba('emUso')}>Em uso (sem retorno)</button>
        </div>
        <div className="filtros">
          <span className="card__sub">{numero(l.length)} lançamentos no filtro</span>
          <button className="btn" style={{ marginLeft: 'auto' }} onClick={() => exportarXlsx('diario-de-bordo', l.map((d) => ({
            'Data': d.data, 'Frota': d.frotaNumero, 'Equipamento': d.equipamento, 'Motorista/operador': d.motorista,
            'Medidor saída': d.medidorSaida, 'Medidor retorno': d.medidorRetorno, 'Rodado': d.rodado, 'Unidade': d.unidade,
            'Litros': d.litros, 'Combustível (R$)': d.valorCombustivel, 'Descrição (local e serviço)': d.destino,
            'Assinatura': d.assinatura, 'Origem': d.origem,
            'Observações': d.observacoes,
          })), { aba: 'Diário de bordo' })}>
            <Download size={16} /> Exportar Excel
          </button>
        </div>
        <DataTable colunas={colunas} dados={l} porPagina={null} rotuloContador={['lançamento', 'lançamentos']}
          acoesExtras={podeFrota ? (d) => d.emUso ? (
            <button className="btn" title="Registrar retorno" onClick={() => abrir(d)}><CornerDownLeft size={15} /></button>) : null : undefined}
          onEditar={podeFrota ? abrir : undefined}
          onExcluir={podeFrota ? setExcluir : undefined} />
      </Card>

      <FormModal titulo={editando ? (editando.emUso ? 'Registrar retorno' : 'Editar lançamento') : 'Nova saída'} aberto={modal}
        salvando={salvando} onFechar={() => setModal(false)} onSalvar={salvar}>
        <Campo label="Data *"><input type="date" required max={hojeISO()} value={form.data} onChange={(e) => set('data', e.target.value)} /></Campo>
        <Campo label="Frota *">
          <select required value={form.veiculoId} onChange={(e) => {
            const id = Number(e.target.value);
            const v = veiculos.dados?.find((x) => x.id === id);
            setForm((f) => ({ ...f, veiculoId: id, medidorSaida: editando ? f.medidorSaida : v?.medidorAtual ?? '' }));
          }}>
            <option value="">Selecione…</option>
            {veiculos.dados?.filter((v) => v.ativo || v.id === form.veiculoId).map((v) => (
              <option key={v.id} value={v.id}>F-{v.frotaNumero} · {v.equipamento}{v.placa ? ` · ${v.placa}` : ''}</option>
            ))}
          </select>
        </Campo>
        <Campo label="Motorista / operador (cadastrado)">
          <select value={form.funcionarioId} onChange={(e) => set('funcionarioId', e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">Selecione…</option>
            {funcs.dados?.map((f) => <option key={f.id} value={f.id}>{f.nome} · {f.cargo}</option>)}
          </select>
        </Campo>
        <Campo label="…ou nome (terceiro / não cadastrado)">
          <input disabled={form.funcionarioId !== ''} value={form.motoristaNome} onChange={(e) => set('motoristaNome', e.target.value)} />
        </Campo>
        <Campo label={`${un === 'km' ? 'Km' : 'Horímetro'} na saída *`}>
          <input type="number" required min={0} step="0.1" value={form.medidorSaida}
            onChange={(e) => set('medidorSaida', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label={`${un === 'km' ? 'Km' : 'Horímetro'} no retorno`}>
          <input type="number" min={0} step="0.1" placeholder="Vazio = ainda em uso" value={form.medidorRetorno}
            onChange={(e) => set('medidorRetorno', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        {form.medidorRetorno !== '' && form.medidorSaida !== '' && (
          <div className={`alerta inteiro ${form.medidorRetorno < form.medidorSaida ? 'alerta--estoque' : 'alerta--ca'}`}>
            {form.medidorRetorno < form.medidorSaida
              ? 'O retorno não pode ser menor que a saída.'
              : `Rodado: ${medida(form.medidorRetorno - form.medidorSaida, un)}`}
          </div>
        )}
        <Campo label="Descrição (local e serviço)" inteiro><input maxLength={255} value={form.destino} onChange={(e) => set('destino', e.target.value)} /></Campo>
        <Campo label="Litros abastecidos">
          <input type="number" min={0} step="0.01" value={form.litros} onChange={(e) => set('litros', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label="Valor do abastecimento (R$)">
          <input type="number" min={0} step="0.01" value={form.valorCombustivel} onChange={(e) => set('valorCombustivel', e.target.value === '' ? '' : Number(e.target.value))} />
        </Campo>
        <Campo label="Observações" inteiro><textarea rows={2} value={form.observacoes} onChange={(e) => set('observacoes', e.target.value)} /></Campo>
      </FormModal>

      {mensal && (
        <DiarioMensalModal aberto={mensal} onFechar={() => setMensal(false)}
          onSalvo={() => { lista.recarregar(); veiculos.recarregar(); }}
          veiculos={veiculos.dados ?? []} funcionarios={funcs.dados ?? []}
          veiculoInicial={veiculoId ? Number(veiculoId) : undefined} />
      )}

      <ConfirmDialog aberto={!!excluir} onCancelar={() => setExcluir(null)} onConfirmar={confirmarExclusao}
        mensagem={<>Excluir o lançamento de <strong>{excluir && data(excluir.data)}</strong> da frota <strong>{excluir?.frotaNumero}</strong>?</>} />
    </>
  );
}
