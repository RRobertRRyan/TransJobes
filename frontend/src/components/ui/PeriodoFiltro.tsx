import { useState } from 'react';
import { Campo } from './Modal';
import { hojeISO } from '@/utils/format';

export interface Periodo { inicio: string; fim: string }

const iso = (d: Date) => d.toLocaleDateString('sv-SE');

/** Hoje menos `meses` meses, mais 1 dia: intervalo corrido de exatamente N meses terminando hoje (inclusive). */
function mesesCorridos(meses: number): Periodo {
  const d = new Date();
  const dia = d.getDate();
  d.setDate(1);
  d.setMonth(d.getMonth() - meses);
  // 31/03 menos 1 mês → 28/02 (não "pula" para março)
  d.setDate(Math.min(dia, new Date(d.getFullYear(), d.getMonth() + 1, 0).getDate()) + 1);
  return { inicio: iso(d), fim: hojeISO() };
}

export type Atalho = '30d' | '6m' | '12m' | 'ano';

/**
 * Atalhos de período. Definições sem sobreposição (antes "12 meses" e "Ano atual" coincidiam em dezembro):
 *  - 30 dias  → hoje e os 29 dias anteriores
 *  - 6 / 12 meses → meses corridos até hoje (ex.: 08/12/2025 a 07/12/2026)
 *  - Ano atual → 01/01 do ano corrente até hoje
 */
export const ATALHOS: { id: Atalho; rotulo: string; periodo: () => Periodo }[] = [
  { id: '30d', rotulo: '30 dias', periodo: () => { const d = new Date(); d.setDate(d.getDate() - 29); return { inicio: iso(d), fim: hojeISO() }; } },
  { id: '6m', rotulo: '6 meses', periodo: () => mesesCorridos(6) },
  { id: '12m', rotulo: '12 meses', periodo: () => mesesCorridos(12) },
  { id: 'ano', rotulo: 'Ano atual', periodo: () => ({ inicio: `${new Date().getFullYear()}-01-01`, fim: hojeISO() }) },
];

export const periodoPadrao = (): Periodo => mesesCorridos(12);

const igual = (a: Periodo, b: Periodo) => a.inicio === b.inicio && a.fim === b.fim;

/** Qual atalho está ativo: no máximo um. Datas digitadas que não batem com nenhum atalho → nenhum. */
export function atalhoAtivo(valor: Periodo, preferido?: Atalho | null): Atalho | null {
  if (preferido && igual(ATALHOS.find((a) => a.id === preferido)!.periodo(), valor)) return preferido;
  return ATALHOS.find((a) => igual(a.periodo(), valor))?.id ?? null;
}

/** Seletor de período com atalhos (seleção exclusiva), reutilizado em todos os dashboards. */
export default function PeriodoFiltro({ valor, onChange }: { valor: Periodo; onChange: (p: Periodo) => void }) {
  // lembra o último atalho clicado: desempata os raros dias em que dois atalhos geram o mesmo intervalo
  const [clicado, setClicado] = useState<Atalho | null>(null);
  const ativo = atalhoAtivo(valor, clicado);

  const mudarData = (campo: keyof Periodo, v: string) => {
    if (!v) return; // campo limpo pelo usuário: mantém o último valor válido
    const novo = { ...valor, [campo]: v };
    // datas invertidas: puxa a outra ponta junto, em vez de mandar um intervalo vazio
    if (novo.inicio > novo.fim) { if (campo === 'inicio') novo.fim = v; else novo.inicio = v; }
    setClicado(null);
    onChange(novo);
  };

  return (
    <>
      <Campo label="De">
        <input type="date" value={valor.inicio} max={valor.fim} onChange={(e) => mudarData('inicio', e.target.value)} />
      </Campo>
      <Campo label="Até">
        <input type="date" value={valor.fim} min={valor.inicio} onChange={(e) => mudarData('fim', e.target.value)} />
      </Campo>
      <div className="atalhos" role="radiogroup" aria-label="Atalhos de período">
        {ATALHOS.map((a) => {
          const sel = ativo === a.id;
          return (
            <button key={a.id} type="button" role="radio" aria-checked={sel}
              className={`btn btn--chip ${sel ? 'ativo' : ''}`}
              onClick={() => { setClicado(a.id); onChange(a.periodo()); }}>{a.rotulo}</button>
          );
        })}
      </div>
    </>
  );
}
