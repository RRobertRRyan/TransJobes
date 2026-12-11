import { useEffect, useMemo, useRef, useState, type KeyboardEvent } from 'react';
import { AlertTriangle, Plus } from 'lucide-react';
import type { AxiosError } from 'axios';
import { diarioApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { Campo, Modal } from '@/components/ui/Modal';
import { useToast } from '@/components/ui/Toast';
import type { DiarioMensal, DiarioMensalLinha, Veiculo } from '@/types/frota';
import type { Funcionario } from '@/types';
import { hojeISO, medida, mesExtenso, moeda, numero } from '@/utils/format';
import { escreverNumeroBr, lerNumeroBr, normalizarTextoBr } from '@/utils/numeroBr';

/** Campos editáveis de uma linha, na ordem das colunas do diário físico. */
const CAMPOS = ['saida', 'chegada', 'litros', 'valor', 'assinatura', 'descricao'] as const;
type CampoLinha = (typeof CAMPOS)[number];
const NUMERICOS: CampoLinha[] = ['saida', 'chegada', 'litros', 'valor'];

interface Linha extends Record<CampoLinha, string> {
  /** chave estável na grade: id-<id> (já lançado), n-<dia> (dia vazio) ou x-<n> (linha extra no mesmo dia) */
  chave: string;
  id: number | null;
  dia: number;
  /** valores como vieram do servidor, para saber o que mudou */
  orig: string;
}

interface Calculo {
  ativa: boolean;
  sugestao: number | null;
  saida: number | null;
  chegada: number | null;
  litros: number | null;
  valor: number | null;
  rodado: number | null;
  erro: string | null;
  aviso: string | null;
}

interface Rascunho { funcionarioId: number | ''; motoristaNome: string; linhas: Linha[]; salvoEm: string }

const SEP = '\u0001';
const assinaturaDe = (l: Record<CampoLinha, string>) => CAMPOS.map((c) => l[c].trim()).join(SEP);
const chaveRascunho = (veiculoId: number, mes: string) => `transjobes.diarioMensal.${veiculoId}.${mes}`;
const diasNoMes = (mes: string) => { const [a, m] = mes.split('-').map(Number); return new Date(a, m, 0).getDate(); };
const diaSemana = (mes: string, dia: number) => new Date(`${mes}-${String(dia).padStart(2, '0')}T12:00:00`).getDay();
const SEMANA = ['dom', 'seg', 'ter', 'qua', 'qui', 'sex', 'sáb'];
const mesAnterior = () => { const d = new Date(); d.setDate(1); d.setMonth(d.getMonth() - 1); return d.toLocaleDateString('sv-SE').slice(0, 7); };

function linhaVazia(dia: number, chave: string): Linha {
  const l = { chave, id: null, dia, saida: '', chegada: '', litros: '', valor: '', assinatura: '', descricao: '', orig: '' };
  return { ...l, orig: assinaturaDe(l) };
}

/** Uma linha por dia; dias com vários lançamentos ganham uma linha para cada. */
function montarLinhas(d: DiarioMensal): Linha[] {
  const out: Linha[] = [];
  for (let dia = 1; dia <= diasNoMes(d.mes); dia++) {
    const doDia = d.lancamentos.filter((x) => Number(x.data.slice(8, 10)) === dia);
    if (!doDia.length) { out.push(linhaVazia(dia, `n-${dia}`)); continue; }
    doDia.forEach((x) => {
      const l = {
        chave: `id-${x.id}`, id: x.id, dia,
        saida: escreverNumeroBr(x.medidorSaida), chegada: escreverNumeroBr(x.medidorRetorno),
        litros: x.litros ? escreverNumeroBr(x.litros) : '', valor: x.valorCombustivel ? escreverNumeroBr(x.valorCombustivel, true) : '',
        assinatura: x.assinatura ?? '', descricao: x.destino ?? '', orig: '',
      };
      out.push({ ...l, orig: assinaturaDe(l) });
    });
  }
  return out;
}

/** Valida e calcula cada linha em ordem, sugerindo a saída a partir da última chegada. */
function calcular(linhas: Linha[], anterior: number | null, unidade: 'km' | 'h', mes: string): Calculo[] {
  const limite = unidade === 'km' ? 2000 : 24;
  const rot = unidade === 'km' ? 'km' : 'horímetro';
  const hoje = hojeISO();
  let ultimo = anterior;
  return linhas.map((l) => {
    const ativa = CAMPOS.some((c) => l[c].trim() !== '');
    const [s, c, lt, v] = NUMERICOS.map((k) => lerNumeroBr(l[k]));
    const sugestao = ultimo;
    const saida = s ?? (ativa ? sugestao : null);
    let erro: string | null = null;
    const invalido = NUMERICOS.find((_k, i) => Number.isNaN([s, c, lt, v][i]));
    if (invalido) erro = `Valor inválido em ${({ saida: 'Saída', chegada: 'Chegada', litros: 'Lts', valor: 'R$' } as Record<string, string>)[invalido]}`;
    else if ([s, c, lt, v].some((n) => n != null && n < 0)) erro = 'Valores não podem ser negativos';
    else if (ativa && `${mes}-${String(l.dia).padStart(2, '0')}` > hoje) erro = 'Data futura';
    else if (ativa && saida == null) erro = `Informe a saída (${rot} inicial)`;
    else if (saida != null && c != null && c < saida) erro = `A chegada (${escreverNumeroBr(c)}) é menor que a saída (${escreverNumeroBr(saida)})`;
    else if (saida != null && c != null && c - saida > limite) erro = `Jornada de ${escreverNumeroBr(c - saida)} ${unidade}: confira (máx. ${limite} ${unidade})`;
    const aviso = !erro && ativa && s != null && sugestao != null && Math.abs(s - sugestao) > 0.001
      ? `Saída diferente da última chegada (${escreverNumeroBr(sugestao)})` : null;
    if (ativa && !erro) ultimo = c ?? saida ?? ultimo;
    return {
      ativa, sugestao, saida, chegada: c, litros: lt, valor: v, erro, aviso,
      rodado: !erro && saida != null && c != null ? c - saida : null,
    };
  });
}

interface Props {
  aberto: boolean;
  onFechar: () => void;
  onSalvo: () => void;
  veiculos: Veiculo[];
  funcionarios: Funcionario[];
  veiculoInicial?: number;
}

/** Lançamento mensal do diário de bordo, no modelo da folha Trans Jobes, gravado de uma vez. */
export default function DiarioMensalModal({ aberto, onFechar, onSalvo, veiculos, funcionarios, veiculoInicial }: Props) {
  const avisar = useToast();
  const [mes, setMes] = useState(mesAnterior);
  const [veiculoId, setVeiculoId] = useState<number | ''>(veiculoInicial ?? '');
  const [diario, setDiario] = useState<DiarioMensal | null>(null);
  const [carregando, setCarregando] = useState(false);
  const [erroCarga, setErroCarga] = useState<string | null>(null);
  const [linhas, setLinhas] = useState<Linha[]>([]);
  const [funcionarioId, setFuncionarioId] = useState<number | ''>('');
  const [motoristaNome, setMotoristaNome] = useState('');
  const [restaurado, setRestaurado] = useState<string | null>(null);
  const [errosServidor, setErrosServidor] = useState<Record<string, string>>({});
  const [salvando, setSalvando] = useState(false);
  const grade = useRef<HTMLTableElement>(null);
  const extra = useRef(0);

  useEffect(() => { if (aberto && veiculoInicial) setVeiculoId(veiculoInicial); }, [aberto, veiculoInicial]);

  // ---------------- carrega a grade do mês (e o rascunho, se houver)
  useEffect(() => {
    if (!aberto || veiculoId === '' || !/^\d{4}-\d{2}$/.test(mes)) { setDiario(null); return; }
    const ctrl = new AbortController();
    setCarregando(true); setErroCarga(null); setErrosServidor({}); setRestaurado(null);
    diarioApi.mensal(veiculoId, mes, ctrl.signal)
      .then((d) => aplicarDiario(d, true))
      .catch((e) => { if (!ctrl.signal.aborted) { setDiario(null); setErroCarga(mensagemErro(e)); } })
      .finally(() => { if (!ctrl.signal.aborted) setCarregando(false); });
    return () => ctrl.abort();
  }, [aberto, veiculoId, mes]);

  function aplicarDiario(d: DiarioMensal, lerRascunho: boolean) {
    setDiario(d);
    const base = montarLinhas(d);
    let r: Rascunho | null = null;
    if (lerRascunho) {
      try { r = JSON.parse(localStorage.getItem(chaveRascunho(d.veiculoId, d.mes)) ?? 'null'); } catch { r = null; }
    }
    if (r?.linhas?.length) {
      setLinhas(r.linhas); setFuncionarioId(r.funcionarioId); setMotoristaNome(r.motoristaNome);
      setRestaurado(r.salvoEm);
    } else {
      setLinhas(base);
      setFuncionarioId(d.funcionarioId ?? '');
      setMotoristaNome(d.funcionarioId ? '' : d.motorista ?? '');
    }
  }

  const unidade = diario?.unidade ?? 'km';
  const calc = useMemo(() => calcular(linhas, diario?.medidorAnterior ?? null, unidade, mes), [linhas, diario, unidade, mes]);

  const motoristaMudou = !!diario && (funcionarioId !== (diario.funcionarioId ?? '')
    || (funcionarioId === '' && motoristaNome.trim() !== (diario.funcionarioId ? '' : diario.motorista ?? '')));
  const alterada = (l: Linha) => assinaturaDe(l) !== l.orig;
  const paraEnviar = linhas
    .map((l, i) => ({ l, c: calc[i] }))
    .filter(({ l, c }) => (alterada(l) && (c.ativa || l.id != null)) || (motoristaMudou && c.ativa));
  const novos = paraEnviar.filter(({ l }) => l.id == null).length;
  const excluidos = paraEnviar.filter(({ l, c }) => l.id != null && !c.ativa).length;
  const alterados = paraEnviar.length - novos - excluidos;
  const comErro = calc.filter((c) => c.erro).length;
  const sujo = paraEnviar.length > 0;

  // ---------------- rascunho no navegador (até gravar)
  useEffect(() => {
    if (!diario) return;
    const chave = chaveRascunho(diario.veiculoId, diario.mes);
    const t = setTimeout(() => {
      if (sujo) localStorage.setItem(chave, JSON.stringify({ funcionarioId, motoristaNome, linhas, salvoEm: new Date().toISOString() } satisfies Rascunho));
      else localStorage.removeItem(chave);
    }, 400);
    return () => clearTimeout(t);
  }, [linhas, funcionarioId, motoristaNome, sujo, diario]);

  function descartarRascunho() {
    if (!diario) return;
    localStorage.removeItem(chaveRascunho(diario.veiculoId, diario.mes));
    aplicarDiario(diario, false);
    setRestaurado(null);
  }

  // ---------------- edição
  const editar = (chave: string, campo: CampoLinha, valor: string) => {
    setLinhas((ls) => ls.map((l) => (l.chave === chave ? { ...l, [campo]: valor } : l)));
    setErrosServidor((e) => { if (!e[chave]) return e; const n = { ...e }; delete n[chave]; return n; });
  };
  const normalizar = (chave: string, campo: CampoLinha) =>
    setLinhas((ls) => ls.map((l) => (l.chave === chave ? { ...l, [campo]: normalizarTextoBr(l[campo], campo === 'valor') } : l)));
  const adicionarLinha = (depois: number) => setLinhas((ls) => {
    const n = [...ls];
    n.splice(depois + 1, 0, linhaVazia(ls[depois].dia, `x-${++extra.current}`));
    return n;
  });

  /** Enter/↓ desce na mesma coluna, ↑ sobe: como transcrever a folha de cima para baixo. */
  function navegar(e: KeyboardEvent<HTMLInputElement>, linha: number, col: number) {
    const passo = e.key === 'ArrowDown' || e.key === 'Enter' ? 1 : e.key === 'ArrowUp' ? -1 : 0;
    if (!passo) return;
    e.preventDefault();
    for (let i = linha + passo; i >= 0 && i < linhas.length; i += passo) {
      const alvo = grade.current?.querySelector<HTMLInputElement>(`input[data-l="${i}"][data-c="${col}"]`);
      if (alvo && !alvo.disabled) { alvo.focus(); alvo.select(); return; }
    }
  }

  // ---------------- gravação em lote
  async function salvar() {
    if (!diario || !sujo || comErro) return;
    const envio: DiarioMensalLinha[] = paraEnviar.map(({ l, c }) => ({
      id: l.id, dia: l.dia,
      medidorSaida: c.ativa ? c.saida : null, medidorRetorno: c.ativa ? c.chegada : null,
      litros: c.ativa ? c.litros : null, valorCombustivel: c.ativa ? c.valor : null,
      assinatura: c.ativa ? l.assinatura.trim() || null : null, descricao: c.ativa ? l.descricao.trim() || null : null,
    }));
    setSalvando(true);
    try {
      const r = await diarioApi.salvarMensal({
        veiculoId: diario.veiculoId, mes: diario.mes,
        funcionarioId: funcionarioId === '' ? null : funcionarioId,
        motoristaNome: funcionarioId === '' ? motoristaNome.trim() || null : null,
        linhas: envio,
      });
      localStorage.removeItem(chaveRascunho(diario.veiculoId, diario.mes));
      aplicarDiario(r.diario, false);
      setRestaurado(null); setErrosServidor({});
      const partes = [r.criados && `${r.criados} novo(s)`, r.atualizados && `${r.atualizados} atualizado(s)`, r.excluidos && `${r.excluidos} excluído(s)`].filter(Boolean);
      avisar(`Diário de ${mesExtenso(diario.mes)} salvo: ${partes.join(', ')}.`);
      onSalvo();
    } catch (e) {
      const campos = (e as AxiosError<{ campos?: Record<string, string> }>).response?.data?.campos;
      if (campos) {
        const porLinha: Record<string, string> = {};
        Object.entries(campos).forEach(([k, msg]) => {
          const i = /^linha-(\d+)$/.exec(k);
          if (i && paraEnviar[+i[1]]) porLinha[paraEnviar[+i[1]].l.chave] = msg.replace(/^Dia \d+: /, '');
        });
        setErrosServidor(porLinha);
      }
      avisar(mensagemErro(e).replace(/linha-\d+: /g, ''), true);
    } finally {
      setSalvando(false);
    }
  }

  // ---------------- totais do mês
  const tot = calc.reduce((t, c, i) => {
    if (!c.ativa || c.erro) return t;
    t.rodado += c.rodado ?? 0; t.litros += c.litros ?? 0; t.valor += c.valor ?? 0; t.dias.add(linhas[i].dia);
    return t;
  }, { rodado: 0, litros: 0, valor: 0, dias: new Set<number>() });

  const veic = veiculos.find((v) => v.id === veiculoId);
  const rotMedidor = unidade === 'km' ? 'KM' : 'HOR.';
  const hoje = hojeISO();

  const rodape = (
    <>
      <span className="diario-mensal__estado">
        {comErro > 0
          ? <><AlertTriangle size={15} /> {comErro} linha(s) com erro</>
          : sujo ? `${novos} novo(s) · ${alterados} alterado(s)${excluidos ? ` · ${excluidos} excluído(s)` : ''}` : 'Nenhuma alteração'}
      </span>
      <button type="button" className="btn" onClick={onFechar}>Fechar</button>
      <button type="button" className="btn btn--primario" disabled={!sujo || comErro > 0 || salvando} onClick={salvar}>
        {salvando ? 'Salvando…' : 'Salvar mês'}
      </button>
    </>
  );

  return (
    <Modal titulo="Diário de bordo — lançamento mensal" aberto={aberto} onFechar={onFechar} classe="modal--grade" rodape={rodape}>
      <div className="diario-mensal__cab">
        <Campo label="Mês">
          <input type="month" value={mes} max={hoje.slice(0, 7)} onChange={(e) => setMes(e.target.value)} />
        </Campo>
        <Campo label="Frota">
          <select value={veiculoId} onChange={(e) => setVeiculoId(e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">Selecione…</option>
            {veiculos.filter((v) => v.ativo || v.id === veiculoId).map((v) => (
              <option key={v.id} value={v.id}>F-{v.frotaNumero} · {v.equipamento}</option>
            ))}
          </select>
        </Campo>
        <Campo label="Mot./Ope.">
          <select value={funcionarioId} onChange={(e) => setFuncionarioId(e.target.value === '' ? '' : Number(e.target.value))}>
            <option value="">Não cadastrado…</option>
            {funcionarios.map((f) => <option key={f.id} value={f.id}>{f.nome}</option>)}
          </select>
        </Campo>
        <Campo label="…ou nome">
          <input disabled={funcionarioId !== ''} value={motoristaNome} maxLength={120} onChange={(e) => setMotoristaNome(e.target.value)} />
        </Campo>
        <div className="diario-mensal__info"><span>Equipamento</span><strong>{diario?.equipamento ?? veic?.equipamento ?? '—'}</strong></div>
        <div className="diario-mensal__info"><span>Modelo</span><strong>{diario?.modelo ?? veic?.modelo ?? '—'}</strong></div>
        <div className="diario-mensal__info"><span>Placa</span><strong>{diario?.placa ?? veic?.placa ?? '—'}</strong></div>
      </div>

      {veiculoId === '' && <p className="card__sub">Escolha o mês e a frota para abrir a folha do diário.</p>}
      {carregando && <p className="card__sub">Carregando…</p>}
      {erroCarga && <p className="erro-texto">{erroCarga}</p>}
      {restaurado && (
        <div className="alerta alerta--ca diario-mensal__aviso">
          Rascunho não salvo de {new Date(restaurado).toLocaleString('pt-BR')} restaurado.
          <button type="button" className="btn btn--fantasma" onClick={descartarRascunho}>Descartar rascunho</button>
        </div>
      )}
      {diario && diario.consolidados > 0 && (
        <p className="aviso-texto">Este mês tem {diario.consolidados} resumo(s) consolidado(s) da planilha antiga. Eles não aparecem na folha e não são alterados.</p>
      )}
      {motoristaMudou && <p className="aviso-texto">O motorista/operador do cabeçalho será aplicado a todos os dias lançados ao salvar.</p>}

      {diario && !carregando && (
        <>
          <div className="diario-mensal__grade">
            <table ref={grade} className="tabela diario-mensal__tabela">
              <thead>
                <tr>
                  <th rowSpan={2} className="dm-dia">Dia</th>
                  <th rowSpan={2}>Saída<small>({rotMedidor} inicial)</small></th>
                  <th rowSpan={2}>Chegada<small>({rotMedidor} final)</small></th>
                  <th colSpan={2} className="dm-grupo">Abastecimento</th>
                  <th rowSpan={2}>Assinatura</th>
                  <th rowSpan={2} className="dm-descricao">Descrição<small>informar local e serviço realizado</small></th>
                  <th rowSpan={2} className="dm-rodado">Rodado</th>
                </tr>
                <tr><th>Lts</th><th>R$</th></tr>
              </thead>
              <tbody>
                {linhas.map((l, i) => {
                  const c = calc[i];
                  const futuro = `${mes}-${String(l.dia).padStart(2, '0')}` > hoje;
                  const sem = diaSemana(mes, l.dia);
                  const erro = c.erro ?? errosServidor[l.chave] ?? null;
                  const repetido = i > 0 && linhas[i - 1].dia === l.dia;
                  const input = (campo: CampoLinha, col: number, extraProps: Record<string, unknown> = {}) => (
                    <input data-l={i} data-c={col} value={l[campo]} disabled={futuro}
                      aria-label={`Dia ${l.dia} — ${campo}`} aria-invalid={!!erro && (campo === 'saida' || campo === 'chegada')}
                      onChange={(e) => editar(l.chave, campo, e.target.value)}
                      onBlur={NUMERICOS.includes(campo) ? () => normalizar(l.chave, campo) : undefined}
                      onKeyDown={(e) => navegar(e, i, col)} {...extraProps} />
                  );
                  return [
                    <tr key={l.chave} className={[
                      sem === 0 || sem === 6 ? 'dm-fds' : '', futuro ? 'dm-futuro' : '', erro ? 'dm-erro' : '',
                      alterada(l) ? 'dm-alterada' : '',
                    ].join(' ')}>
                      <td className="dm-dia">
                        <strong>{repetido ? '↳' : l.dia}</strong> <small>{SEMANA[sem]}</small>
                        {!futuro && (
                          <button type="button" className="dm-mais" title="Outro lançamento neste dia" tabIndex={-1}
                            onClick={() => adicionarLinha(i)}><Plus size={12} /></button>
                        )}
                      </td>
                      <td>{input('saida', 0, {
                        inputMode: 'decimal',
                        placeholder: !futuro && c.sugestao != null ? escreverNumeroBr(c.sugestao) : '',
                        title: !l.saida && c.sugestao != null ? 'Sugerido pela última chegada: usado se o dia tiver lançamento' : undefined,
                      })}</td>
                      <td>{input('chegada', 1, { inputMode: 'decimal' })}</td>
                      <td>{input('litros', 2, { inputMode: 'decimal' })}</td>
                      <td>{input('valor', 3, { inputMode: 'decimal' })}</td>
                      <td>{input('assinatura', 4, { maxLength: 120 })}</td>
                      <td className="dm-descricao">{input('descricao', 5, { maxLength: 255 })}</td>
                      <td className="dm-rodado">{c.rodado != null ? medida(c.rodado, unidade) : c.ativa && c.chegada == null && !erro ? <span className="badge badge--info">Em uso</span> : ''}</td>
                    </tr>,
                    (erro || c.aviso) && (
                      <tr key={`${l.chave}-msg`} className="dm-msg">
                        <td />
                        <td colSpan={7} className={erro ? 'erro-texto' : 'aviso-texto'}>{erro ?? c.aviso}</td>
                      </tr>
                    ),
                  ];
                })}
              </tbody>
            </table>
          </div>

          <div className="diario-mensal__totais">
            <div><span>Dias lançados</span><strong>{numero(tot.dias.size)}</strong></div>
            <div><span>{unidade === 'km' ? 'Km rodados' : 'Horas trabalhadas'}</span><strong>{medida(tot.rodado, unidade)}</strong></div>
            <div><span>Litros</span><strong>{escreverNumeroBr(tot.litros) || '0'}</strong></div>
            <div><span>Abastecimento</span><strong>{moeda(tot.valor)}</strong></div>
            <div><span>Média R$/L</span><strong>{tot.litros ? moeda(tot.valor / tot.litros) : '—'}</strong></div>
          </div>
          <p className="card__sub">
            Só os dias preenchidos são gravados. A saída em cinza é sugerida pela última chegada. Enter ou ↓ desce na coluna, ↑ sobe.
            Para excluir um dia já lançado, apague os campos dele. O que você digita fica guardado neste navegador até salvar.
          </p>
        </>
      )}
    </Modal>
  );
}
