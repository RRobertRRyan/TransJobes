/**
 * MODO DEMONSTRAÇÃO – Gestão de Frotas.
 * Rotas /frota/* em memória, com as mesmas regras do backend (VeiculoService, DiarioBordoService,
 * OrdemServicoService e FrotaDashboardService). Dados da planilha "GESTÃO DE FROTAS - TRANSJOBES".
 */
import frotaInicial from './frota.json';
import type { StatusOS, StatusRevisao, TipoVeiculo } from '@/types/frota';

interface VeiculoM {
  id: number; frotaNumero: string; tipo: TipoVeiculo; equipamento: string; marca: string | null; modelo: string | null;
  anoFabricacao: number | null; placa: string | null; ativo: boolean; medidorAtual: number | null;
  dataUltimaRevisao: string | null; medidorUltimaRevisao: number | null; intervaloRevisao: number;
  validadeRevisaoMeses: number; observacoes: string | null;
}
interface EntregaM { veiculoId: number; mes: string; entregue: boolean }
interface DiarioM {
  id: number; data: string; veiculoId: number; funcionarioId: number | null; motoristaNome: string | null;
  medidorSaida: number; medidorRetorno: number | null; destino: string | null; litros: number; valorCombustivel: number;
  origem: 'DIARIO' | 'CONSOLIDADO'; observacoes: string | null; assinatura?: string | null;
}
interface OrdemM {
  id: number; numero: number; dataAbertura: string; solicitante: string; descricao: string; veiculoId: number;
  tipo: 'CORRETIVA' | 'PREVENTIVA'; status: StatusOS; prioridade: number | null; dataConclusao: string | null;
  /** custoPecas = custoPecasExterno (digitado) + baixado do almoxarifado (automático). */
  custoPecas: number; custoPecasExterno: number; custoMaoObra: number; observacoes: string | null;
}
type DadosFrota = { veiculos: VeiculoM[]; entregas: EntregaM[]; diarios: DiarioM[]; ordens: OrdemM[] };

/** Contexto fornecido pelo mockAdapter principal (funcionários, utilitários de erro e data). */
export interface Ctx {
  funcionario: (id: number) => { id: number; nome: string } | undefined;
  /** Integração com as requisições de materiais (mockRequisicao.ts). */
  /** Perfil do usuário logado no modo demo. */
  perfil: () => string;
  requisicoes: {
    resumo: (ordemId: number) => { pendentes: number; aguardandoAprovacao: number; reservado: number };
    baixado: (ordemId: number) => number;
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    aoSalvarOrdem: (o: OrdemM, requisicao: any) => void;
    aoExcluirOrdem: (ordemId: number) => void;
  };
  erro: (status: number, msg: string, campos?: Record<string, string>) => Error;
  hoje: () => string;
}

const db: DadosFrota = JSON.parse(JSON.stringify(frotaInicial));
// dados da planilha: o custo de peças existente era digitado → vira "compras externas"
db.ordens.forEach((o) => { o.custoPecasExterno ??= o.custoPecas ?? 0; });
let seq = 50_000;

// ------------------------------------------------------------------ utilitários
const unidade = (t: TipoVeiculo) => (t === 'VEICULO' ? 'km' : 'h');
const vazio = (s: unknown) => (s == null || String(s).trim() === '' ? null : String(s).trim());
const num = (v: unknown) => (v == null || v === '' ? null : Number(v));
const addMeses = (iso: string, n: number) => {
  const d = new Date(iso + 'T12:00:00'); d.setMonth(d.getMonth() + n);
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};
const diasEntre = (a: string, b: string) => Math.round((new Date(b + 'T12:00:00').getTime() - new Date(a + 'T12:00:00').getTime()) / 864e5);
const mesesEntre = (ini: string, fim: string) => {
  const out: string[] = []; let [a, m] = ini.split('-').map(Number); const [fa, fm] = fim.split('-').map(Number);
  while (a < fa || (a === fa && m <= fm)) { out.push(`${a}-${String(m).padStart(2, '0')}`); if (++m > 12) { m = 1; a++; } }
  return out;
};
const veic = (id: number) => db.veiculos.find((v) => v.id === id);
/** Acesso às OS para o módulo de requisições (a retirada atualiza custo de peças e status). */
export const ordemPorId = (id: number) => db.ordens.find((o) => o.id === id);
export const equipamentoDe = (veiculoId: number) => { const v = veic(veiculoId); return v ? `${v.frotaNumero} · ${v.equipamento}` : ''; };

export function criarRotasFrota(ctx: Ctx) {
  const naoEncontrado = (r: string, id: unknown) => ctx.erro(404, `${r} não encontrado(a): ${id}`);
  const regra = (m: string) => ctx.erro(422, m);

  // ---------------- regras de revisão (= Veiculo.getStatusRevisao)
  function revisao(v: VeiculoM) {
    const proxima = v.medidorUltimaRevisao == null ? null : v.medidorUltimaRevisao + v.intervaloRevisao;
    const validade = v.dataUltimaRevisao ? addMeses(v.dataUltimaRevisao, v.validadeRevisaoMeses) : null;
    const dias = validade ? diasEntre(ctx.hoje(), validade) : null;
    let status: StatusRevisao = 'SEM_REGISTRO';
    if (v.dataUltimaRevisao) {
      const passou = proxima != null && v.medidorAtual != null && v.medidorAtual >= proxima;
      const perto = proxima != null && v.medidorAtual != null && proxima - v.medidorAtual <= v.intervaloRevisao * 0.1;
      status = dias! < 0 || passou ? 'VENCIDO' : dias! <= 30 || perto ? 'EM_ATENCAO' : 'EM_DIA';
    }
    return { medidorProximaRevisao: proxima, validadeRevisao: validade, diasParaVencer: dias, statusRevisao: status };
  }
  const veicResp = (v: VeiculoM) => {
    const fim = ctx.hoje().slice(0, 7);
    const ini = addMeses(ctx.hoje(), -11).slice(0, 7);
    const diarios = Object.fromEntries(db.entregas.filter((e) => e.veiculoId === v.id && e.mes >= ini && e.mes <= fim)
      .sort((a, b) => a.mes.localeCompare(b.mes)).map((e) => [e.mes, e.entregue]));
    return { ...v, unidade: unidade(v.tipo), ...revisao(v), diarios };
  };
  const rodado = (d: DiarioM) => (d.medidorRetorno == null ? null : d.medidorRetorno - d.medidorSaida);
  const diarioResp = (d: DiarioM) => {
    const v = veic(d.veiculoId)!;
    return {
      ...d, frotaNumero: v.frotaNumero, equipamento: v.equipamento, tipo: v.tipo, unidade: unidade(v.tipo), placa: v.placa,
      motorista: (d.funcionarioId ? ctx.funcionario(d.funcionarioId)?.nome : null) ?? d.motoristaNome,
      rodado: rodado(d), emUso: d.medidorRetorno == null,
    };
  };
  const custoOS = (o: OrdemM) => o.custoPecas + o.custoMaoObra;
  const ordemResp = (o: OrdemM) => {
    const v = veic(o.veiculoId)!;
    return {
      ...o, frotaNumero: v.frotaNumero, equipamento: v.equipamento, custoTotal: custoOS(o),
      diasAberto: Math.max(0, diasEntre(o.dataAbertura, o.dataConclusao ?? ctx.hoje())),
      ...(() => {
        const r = ctx.requisicoes.resumo(o.id);
        return { requisicoesPendentes: r.pendentes, requisicoesAguardandoAprovacao: r.aguardandoAprovacao, custoPecasReservado: r.reservado };
      })(),
      custoPecasAlmoxarifado: Math.max(0, Math.round((o.custoPecas - o.custoPecasExterno) * 100) / 100),
    };
  };

  function marcarDiario(veiculoId: number, mes: string, entregue: boolean) {
    if (!/^\d{4}-\d{2}$/.test(mes)) throw regra('Mês inválido: use o formato yyyy-MM');
    if (!veic(veiculoId)) throw naoEncontrado('Veículo', veiculoId);
    const e = db.entregas.find((x) => x.veiculoId === veiculoId && x.mes === mes);
    if (e) e.entregue = entregue; else db.entregas.push({ veiculoId, mes, entregue });
  }

  const filtrarDiarios = (p: URLSearchParams) => {
    const ini = p.get('inicio'), fim = p.get('fim'), vid = num(p.get('veiculoId')), tipo = p.get('tipo');
    return db.diarios.filter((d) => (!ini || d.data >= ini) && (!fim || d.data <= fim) && (!vid || d.veiculoId === vid)
      && (!tipo || veic(d.veiculoId)?.tipo === tipo))
      .sort((a, b) => b.data.localeCompare(a.data) || b.id - a.id);
  };

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function salvarVeiculo(b: any, id?: number) {
    const atual = id ? veic(id) : undefined;
    if (id && !atual) throw naoEncontrado('Veículo', id);
    const frota = String(b.frotaNumero ?? '').trim();
    if (!frota || !vazio(b.equipamento)) throw ctx.erro(400, 'Dados inválidos', { frotaNumero: 'obrigatório', equipamento: 'obrigatório' });
    if (db.veiculos.some((v) => v.id !== id && v.frotaNumero === frota)) throw regra(`Já existe um veículo com a frota nº ${frota}`);
    const placa = vazio(b.placa)?.replace(/[^A-Za-z0-9]/g, '').toUpperCase() ?? null;
    if (placa && db.veiculos.some((v) => v.id !== id && v.placa === placa)) throw regra(`Placa ${placa} já cadastrada`);
    if (b.tipo === 'VEICULO' && !placa && b.ativo !== false) throw regra('Informe a placa do veículo');
    const dados = {
      frotaNumero: frota, tipo: b.tipo as TipoVeiculo, equipamento: String(b.equipamento).trim(), marca: vazio(b.marca),
      modelo: vazio(b.modelo), anoFabricacao: num(b.anoFabricacao), placa, ativo: b.ativo !== false, medidorAtual: num(b.medidorAtual),
      dataUltimaRevisao: vazio(b.dataUltimaRevisao), medidorUltimaRevisao: num(b.medidorUltimaRevisao),
      intervaloRevisao: num(b.intervaloRevisao) ?? (b.tipo === 'VEICULO' ? 10000 : 250),
      validadeRevisaoMeses: num(b.validadeRevisaoMeses) ?? 6, observacoes: vazio(b.observacoes),
    };
    if (atual) { Object.assign(atual, dados); return veicResp(atual); }
    const novo: VeiculoM = { id: ++seq, ...dados };
    db.veiculos.push(novo);
    return veicResp(novo);
  }

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function montarDiario(b: any, base?: DiarioM): DiarioM {
    const v = veic(Number(b.veiculoId));
    if (!v) throw naoEncontrado('Veículo', b.veiculoId);
    if (!v.ativo && !base) throw regra(`Frota ${v.frotaNumero} está inativa`);
    const f = b.funcionarioId ? ctx.funcionario(Number(b.funcionarioId)) : undefined;
    if (b.funcionarioId && !f) throw naoEncontrado('Funcionário', b.funcionarioId);
    if (!f && !vazio(b.motoristaNome)) throw regra('Informe o motorista/operador');
    if (b.data > ctx.hoje()) throw ctx.erro(400, 'Dados inválidos', { data: 'não pode ser futura' });
    const saida = Number(b.medidorSaida); const ret = num(b.medidorRetorno);
    if (Number.isNaN(saida)) throw ctx.erro(400, 'Dados inválidos', { medidorSaida: 'obrigatório' });
    if (ret != null) {
      const un = unidade(v.tipo); const lim = v.tipo === 'VEICULO' ? 2000 : 24;
      if (ret < saida) throw regra(`O ${un === 'km' ? 'km' : 'horímetro'} de retorno não pode ser menor que o de saída`);
      if (ret - saida > lim) throw regra(`Jornada de ${(ret - saida).toFixed(1)} ${un} em um único lançamento. Confira os valores (máx. ${lim} ${un}).`);
    }
    const medidor = ret ?? saida;
    if (v.medidorAtual == null || medidor > v.medidorAtual) v.medidorAtual = medidor;
    marcarDiario(v.id, String(b.data).slice(0, 7), true);
    return {
      id: base?.id ?? ++seq, data: b.data, veiculoId: v.id, funcionarioId: f?.id ?? null,
      motoristaNome: f ? f.nome : vazio(b.motoristaNome), medidorSaida: saida, medidorRetorno: ret, destino: vazio(b.destino),
      litros: num(b.litros) ?? 0, valorCombustivel: num(b.valorCombustivel) ?? 0, origem: base?.origem ?? 'DIARIO',
      observacoes: vazio(b.observacoes), assinatura: b.assinatura !== undefined ? vazio(b.assinatura) : base?.assinatura ?? null,
    };
  }

  // ---------------- diário mensal (= DiarioBordoService.mensal / salvarMensal)
  const ultimoDia = (mes: string) => { const [a, m] = mes.split('-').map(Number); return new Date(a, m, 0).getDate(); };
  const doMes = (vid: number, mes: string) => db.diarios.filter((d) => d.veiculoId === vid && d.data.startsWith(mes));
  function diarioMensal(v: VeiculoM, mes: string) {
    const todos = doMes(v.id, mes);
    const diarios = todos.filter((d) => d.origem !== 'CONSOLIDADO').sort((a, b) => a.data.localeCompare(b.data) || a.id - b.id);
    const freq = new Map<string, { n: number; d: DiarioM }>();
    diarios.filter((d) => d.funcionarioId || d.motoristaNome).forEach((d) => {
      const k = d.funcionarioId ? `f${d.funcionarioId}` : `n${d.motoristaNome}`;
      const it = freq.get(k) ?? { n: 0, d }; it.n++; freq.set(k, it);
    });
    const ref = [...freq.values()].sort((a, b) => b.n - a.n)[0]?.d;
    const ant = db.diarios.filter((d) => d.veiculoId === v.id && d.data < `${mes}-01`)
      .sort((a, b) => b.data.localeCompare(a.data) || b.id - a.id)[0];
    return {
      mes, veiculoId: v.id, frotaNumero: v.frotaNumero, equipamento: v.equipamento, modelo: v.modelo, placa: v.placa,
      tipo: v.tipo, unidade: unidade(v.tipo), funcionarioId: ref?.funcionarioId ?? null,
      motorista: ref ? diarioResp(ref).motorista : null,
      medidorAnterior: ant ? ant.medidorRetorno ?? ant.medidorSaida : null,
      lancamentos: diarios.map(diarioResp), consolidados: todos.length - diarios.length,
    };
  }
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const semConteudo = (l: any) => l.medidorSaida == null && l.medidorRetorno == null && !l.litros && !l.valorCombustivel
    && !vazio(l.assinatura) && !vazio(l.descricao);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function salvarMensal(b: any) {
    const mes = String(b.mes ?? '');
    if (!/^\d{4}-\d{2}$/.test(mes)) throw regra('Mês inválido: use o formato yyyy-MM');
    const hoje = ctx.hoje();
    if (mes > hoje.slice(0, 7)) throw regra('Não é possível lançar o diário de um mês futuro');
    const v = veic(Number(b.veiculoId)); if (!v) throw naoEncontrado('Veículo', b.veiculoId);
    const f = b.funcionarioId ? ctx.funcionario(Number(b.funcionarioId)) : undefined;
    if (b.funcionarioId && !f) throw naoEncontrado('Funcionário', b.funcionarioId);
    const motorista = f ? f.nome : vazio(b.motoristaNome);
    const existentes = new Map(doMes(v.id, mes).filter((d) => d.origem !== 'CONSOLIDADO').map((d) => [d.id, d]));
    const un = unidade(v.tipo); const lim = v.tipo === 'VEICULO' ? 2000 : 24; const rot = un === 'km' ? 'km' : 'horímetro';
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const linhas: any[] = b.linhas ?? [];
    const erros: Record<string, string> = {};
    linhas.forEach((l, i) => {
      let e: string | null = null;
      const s = num(l.medidorSaida), r = num(l.medidorRetorno);
      if (l.id != null && !existentes.has(l.id)) e = 'lançamento não pertence a esta frota/mês';
      else if (semConteudo(l)) e = null;
      else if (l.dia > ultimoDia(mes)) e = `não existe em ${mes.slice(5)}/${mes.slice(0, 4)}`;
      else if (`${mes}-${String(l.dia).padStart(2, '0')}` > hoje) e = 'data futura';
      else if (s == null) e = `informe a saída (${rot} inicial)`;
      else if (l.id == null && !motorista) e = 'informe o motorista/operador no cabeçalho';
      else if (r != null && r < s) e = `o ${rot} de chegada não pode ser menor que o de saída`;
      else if (r != null && r - s > lim) e = `jornada de ${(r - s).toFixed(1)} ${un} em um único lançamento. Confira os valores (máx. ${lim} ${un}).`;
      if (e) erros[`linha-${i}`] = `Dia ${l.dia}: ${e}`;
    });
    if (!v.ativo && linhas.some((l) => l.id == null && !semConteudo(l))) erros.veiculo = `Frota ${v.frotaNumero} está inativa`;
    const msgs = Object.values(erros);
    if (msgs.length) throw ctx.erro(422, msgs.length === 1 ? msgs[0] : `Confira ${msgs.length} linhas. ${msgs[0]}`, erros);
    let criados = 0, atualizados = 0, excluidos = 0, gravou = false;
    linhas.forEach((l) => {
      if (semConteudo(l)) {
        if (l.id != null) { db.diarios = db.diarios.filter((d) => d.id !== l.id); excluidos++; }
        return;
      }
      const d: DiarioM = l.id != null ? existentes.get(l.id)! : {
        id: ++seq, data: '', veiculoId: v.id, funcionarioId: null, motoristaNome: null, medidorSaida: 0, medidorRetorno: null,
        destino: null, litros: 0, valorCombustivel: 0, origem: 'DIARIO', observacoes: null,
      };
      if (l.id == null) { db.diarios.push(d); criados++; } else atualizados++;
      d.data = `${mes}-${String(l.dia).padStart(2, '0')}`;
      if (motorista) { d.funcionarioId = f?.id ?? null; d.motoristaNome = motorista; }
      d.medidorSaida = Number(l.medidorSaida); d.medidorRetorno = num(l.medidorRetorno);
      d.litros = num(l.litros) ?? 0; d.valorCombustivel = num(l.valorCombustivel) ?? 0;
      d.assinatura = vazio(l.assinatura); d.destino = vazio(l.descricao);
      const med = d.medidorRetorno ?? d.medidorSaida;
      if (v.medidorAtual == null || med > v.medidorAtual) v.medidorAtual = med;
      gravou = true;
    });
    if (gravou) marcarDiario(v.id, mes, true);
    return { criados, atualizados, excluidos, diario: diarioMensal(v, mes) };
  }

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  function montarOrdem(b: any, base?: OrdemM): OrdemM {
    const v = veic(Number(b.veiculoId));
    if (!v) throw naoEncontrado('Veículo', b.veiculoId);
    if (!vazio(b.solicitante) || !vazio(b.descricao)) throw ctx.erro(400, 'Dados inválidos', { solicitante: 'obrigatório', descricao: 'obrigatório' });
    const numero = num(b.numero) ?? base?.numero ?? Math.max(0, ...db.ordens.map((o) => o.numero)) + 1;
    if (db.ordens.some((o) => o.numero === numero && o.id !== base?.id)) throw regra(`Já existe a OS nº ${numero}`);
    const solicitante = ctx.perfil() === 'SOLICITANTE';
    if (solicitante && base) throw regra('Seu perfil pode abrir OS e solicitar materiais, mas não alterar uma OS existente');
    const status: StatusOS = solicitante ? 'PENDENTE' : b.status ?? 'PENDENTE';
    let conclusao: string | null = vazio(b.dataConclusao);
    if (status === 'CONCLUIDA' && !conclusao) conclusao = ctx.hoje();
    if (status !== 'CONCLUIDA' && status !== 'CANCELADA') conclusao = null;
    if (conclusao && conclusao < b.dataAbertura) throw regra('A data de conclusão não pode ser anterior à abertura');
    const tipo = b.tipo ?? 'CORRETIVA';
    if (tipo === 'PREVENTIVA' && status === 'CONCLUIDA' && v.medidorAtual != null) {
      v.dataUltimaRevisao = conclusao; v.medidorUltimaRevisao = v.medidorAtual;
    }
    return {
      id: base?.id ?? ++seq, numero, dataAbertura: b.dataAbertura, solicitante: String(b.solicitante).trim(),
      descricao: String(b.descricao).trim(), veiculoId: v.id, tipo, status, prioridade: num(b.prioridade), dataConclusao: conclusao,
      ...(() => {
        const externo = solicitante ? 0 : num(b.custoPecasExterno) ?? 0;
        const baixado = base ? ctx.requisicoes.baixado(base.id) : 0;
        return { custoPecasExterno: externo, custoPecas: Math.round((externo + baixado) * 100) / 100 };
      })(),
      custoMaoObra: solicitante ? 0 : num(b.custoMaoObra) ?? 0, observacoes: vazio(b.observacoes),
    };
  }

  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  type H = (m: RegExpMatchArray, p: URLSearchParams, body: any) => unknown;
  const rotas: [string, RegExp, H][] = [
    // ---- veículos
    ['get', /^\/frota\/veiculos$/, (_m, p) => {
      const b = p.get('busca')?.toLowerCase(); const t = p.get('tipo'); const a = p.get('ativo'); const r = p.get('revisao');
      return db.veiculos
        .filter((v) => (!t || v.tipo === t) && (!a || String(v.ativo) === a) && (!r || revisao(v).statusRevisao === r)
          && (!b || [v.frotaNumero, v.equipamento, v.placa, v.marca, v.modelo].join(' ').toLowerCase().includes(b)))
        .sort((x, y) => Number(y.ativo) - Number(x.ativo) || Number(x.frotaNumero) - Number(y.frotaNumero))
        .map(veicResp);
    }],
    ['post', /^\/frota\/veiculos$/, (_m, _p, b) => salvarVeiculo(b)],
    ['put', /^\/frota\/veiculos\/(\d+)$/, (m, _p, b) => salvarVeiculo(b, +m[1])],
    ['delete', /^\/frota\/veiculos\/(\d+)$/, (m) => {
      const id = +m[1]; const v = veic(id); if (!v) throw naoEncontrado('Veículo', id);
      if (db.diarios.some((d) => d.veiculoId === id) || db.ordens.some((o) => o.veiculoId === id)) { v.ativo = false; return { excluido: false }; }
      db.veiculos = db.veiculos.filter((x) => x.id !== id);
      db.entregas = db.entregas.filter((x) => x.veiculoId !== id);
      return { excluido: true };
    }],
    ['post', /^\/frota\/veiculos\/(\d+)\/revisao$/, (m, _p, b) => {
      const v = veic(+m[1]); if (!v) throw naoEncontrado('Veículo', m[1]);
      if (!b?.data || b.medidor == null) throw ctx.erro(400, 'Dados inválidos', { data: 'obrigatório', medidor: 'obrigatório' });
      if (b.data > ctx.hoje()) throw ctx.erro(400, 'Dados inválidos', { data: 'não pode ser futura' });
      v.dataUltimaRevisao = b.data; v.medidorUltimaRevisao = Number(b.medidor);
      if (v.medidorAtual == null || v.medidorUltimaRevisao > v.medidorAtual) v.medidorAtual = v.medidorUltimaRevisao;
      return veicResp(v);
    }],
    ['put', /^\/frota\/veiculos\/(\d+)\/diarios\/([\d-]+)$/, (m, _p, b) => { marcarDiario(+m[1], m[2], !!b?.entregue); }],

    // ---- diário de bordo
    ['get', /^\/frota\/diarios$/, (_m, p) => {
      const emUso = p.get('emUso');
      return filtrarDiarios(p).filter((d) => !emUso || String(d.medidorRetorno == null) === emUso).map(diarioResp);
    }],
    ['get', /^\/frota\/diarios\/mensal$/, (_m, p) => {
      const v = veic(Number(p.get('veiculoId'))); if (!v) throw naoEncontrado('Veículo', p.get('veiculoId'));
      const mes = p.get('mes') ?? '';
      if (!/^\d{4}-\d{2}$/.test(mes)) throw regra('Mês inválido: use o formato yyyy-MM');
      return diarioMensal(v, mes);
    }],
    ['put', /^\/frota\/diarios\/mensal$/, (_m, _p, b) => salvarMensal(b)],
    ['post', /^\/frota\/diarios$/, (_m, _p, b) => { const d = montarDiario(b); db.diarios.push(d); return diarioResp(d); }],
    ['put', /^\/frota\/diarios\/(\d+)$/, (m, _p, b) => {
      const atual = db.diarios.find((d) => d.id === +m[1]); if (!atual) throw naoEncontrado('Diário de bordo', m[1]);
      Object.assign(atual, montarDiario(b, atual)); return diarioResp(atual);
    }],
    ['delete', /^\/frota\/diarios\/(\d+)$/, (m) => {
      if (!db.diarios.some((d) => d.id === +m[1])) throw naoEncontrado('Diário de bordo', m[1]);
      db.diarios = db.diarios.filter((d) => d.id !== +m[1]);
    }],

    // ---- ordens de serviço
    ['get', /^\/frota\/ordens$/, (_m, p) => {
      const st = p.get('status'), vid = num(p.get('veiculoId')), ini = p.get('inicio'), fim = p.get('fim');
      const b = p.get('busca')?.toLowerCase();
      return db.ordens.filter((o) => (!st || o.status === st) && (!vid || o.veiculoId === vid)
        && (!ini || o.dataAbertura >= ini) && (!fim || o.dataAbertura <= fim)
        && (!b || `${o.numero} ${o.descricao} ${o.solicitante}`.toLowerCase().includes(b)))
        .sort((x, y) => y.numero - x.numero).map(ordemResp);
    }],
    ['post', /^\/frota\/ordens$/, (_m, _p, b) => {
      const o = montarOrdem(b);
      ctx.requisicoes.aoSalvarOrdem(o, b.requisicao); // valida e reserva antes de gravar a OS
      db.ordens.push(o);
      return ordemResp(o);
    }],
    ['put', /^\/frota\/ordens\/(\d+)$/, (m, _p, b) => {
      const atual = db.ordens.find((o) => o.id === +m[1]); if (!atual) throw naoEncontrado('Ordem de serviço', m[1]);
      const novo = montarOrdem(b, atual);
      ctx.requisicoes.aoSalvarOrdem(novo, b.requisicao);
      Object.assign(atual, novo); return ordemResp(atual);
    }],
    ['delete', /^\/frota\/ordens\/(\d+)$/, (m) => {
      if (!db.ordens.some((o) => o.id === +m[1])) throw naoEncontrado('Ordem de serviço', m[1]);
      ctx.requisicoes.aoExcluirOrdem(+m[1]);
      db.ordens = db.ordens.filter((o) => o.id !== +m[1]);
    }],

    // ---- dashboard (= FrotaDashboardService)
    ['get', /^\/frota\/dashboard$/, (_m, p) => {
      const fim = p.get('fim') || ctx.hoje();
      const ini = p.get('inicio') || `${addMeses(fim, -11).slice(0, 7)}-01`;
      const tipo = p.get('tipo');
      const veiculos = db.veiculos.filter((v) => !tipo || v.tipo === tipo);
      const ids = new Set(veiculos.map((v) => v.id));
      const ativos = veiculos.filter((v) => v.ativo);
      const diarios = db.diarios.filter((d) => ids.has(d.veiculoId) && d.data >= ini && d.data <= fim);
      const todasOs = db.ordens.filter((o) => ids.has(o.veiculoId));
      const osPeriodo = todasOs.filter((o) => o.dataAbertura >= ini && o.dataAbertura <= fim);
      // card "Diários de bordo": sempre o mês anterior ao atual (= FrotaDashboardService.diariosDoMes)
      const [ah, mh] = ctx.hoje().split('-').map(Number);
      const mesRef = mh === 1 ? `${ah - 1}-12` : `${ah}-${String(mh - 1).padStart(2, '0')}`;
      const marcas = new Map(db.entregas.filter((e) => ids.has(e.veiculoId) && e.mes === mesRef).map((e) => [e.veiculoId, e.entregue]));
      const entreguesRef = [...marcas.values()].filter(Boolean).length;
      const rod = (l: DiarioM[], t: TipoVeiculo) => l.filter((d) => veic(d.veiculoId)?.tipo === t).reduce((s, d) => s + (rodado(d) ?? 0), 0);
      const comb = (l: DiarioM[]) => l.reduce((s, d) => s + d.valorCombustivel, 0);
      const porVeic = new Map<number, DiarioM[]>();
      diarios.forEach((d) => porVeic.set(d.veiculoId, [...(porVeic.get(d.veiculoId) ?? []), d]));
      const status = (v: VeiculoM) => revisao(v).statusRevisao;
      return {
        frotasAtivas: ativos.length,
        osAbertas: todasOs.filter((o) => o.status === 'PENDENTE' || o.status === 'EM_ANDAMENTO').length,
        revisoesAVencer: ativos.filter((v) => status(v) === 'EM_ATENCAO').length,
        revisoesVencidas: ativos.filter((v) => status(v) === 'VENCIDO').length,
        kmRodados: rod(diarios, 'VEICULO'),
        horasTrabalhadas: rod(diarios, 'MAQUINA'),
        custoCombustivel: comb(diarios),
        custoManutencao: osPeriodo.reduce((s, o) => s + custoOS(o), 0),
        emUso: db.diarios.filter((d) => ids.has(d.veiculoId) && d.medidorRetorno == null).length,
        diariosMesReferencia: mesRef,
        diariosEntregues: entreguesRef,
        diariosNaoEntregues: marcas.size - entreguesRef,
        diariosSemRegistro: ativos.filter((v) => !marcas.has(v.id)).length,
        porMes: mesesEntre(ini.slice(0, 7), fim.slice(0, 7)).map((mes) => {
          const dm = diarios.filter((d) => d.data.startsWith(mes));
          return { mes, rodadoKm: rod(dm, 'VEICULO'), rodadoHoras: rod(dm, 'MAQUINA'), litros: dm.reduce((s, d) => s + d.litros, 0),
            combustivel: comb(dm), manutencao: osPeriodo.filter((o) => o.dataAbertura.startsWith(mes)).reduce((s, o) => s + custoOS(o), 0) };
        }),
        trabalhados: [...porVeic.entries()].map(([id, l]) => {
          const v = veic(id)!; const r = l.reduce((s, d) => s + (rodado(d) ?? 0), 0); const lts = l.reduce((s, d) => s + d.litros, 0);
          return { veiculoId: id, frotaNumero: v.frotaNumero, equipamento: v.equipamento, unidade: unidade(v.tipo), rodado: r,
            litros: lts, combustivel: comb(l), consumoMedio: lts > 0 ? r / lts : null, dias: new Set(l.map((d) => d.data)).size };
        }).sort((a, b) => b.rodado - a.rodado),
        revisoes: (['EM_DIA', 'EM_ATENCAO', 'VENCIDO', 'SEM_REGISTRO'] as StatusRevisao[]).map((s) => ({
          id: null, nome: s, quantidade: ativos.filter((v) => status(v) === s).length, valor: null })),
        osPorStatus: (['PENDENTE', 'EM_ANDAMENTO', 'CONCLUIDA', 'CANCELADA'] as StatusOS[]).map((s) => {
          const l = todasOs.filter((o) => o.status === s);
          return { id: null, nome: s, quantidade: l.length, valor: l.reduce((x, o) => x + custoOS(o), 0) };
        }),
      };
    }],
  ];
  return rotas;
}
