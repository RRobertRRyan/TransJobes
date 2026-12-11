import type { LucideIcon } from 'lucide-react';
import { ChevronRight } from 'lucide-react';
import type { CSSProperties, ReactNode } from 'react';
import { Link } from 'react-router-dom';

interface Props {
  rotulo: string;
  valor: ReactNode;
  icone: LucideIcon;
  rodape?: ReactNode;
  /** Sem efeito visual: os KPIs são neutros (mantido para não mexer nas páginas que o passam). */
  cor?: string;
  /** Rota que lista os itens do indicador: o card vira link, com o rótulo da ação no rodapé. */
  para?: string;
  acao?: string;
}

export default function KpiCard({ rotulo, valor, icone: Icone, rodape, cor, para, acao = 'Ver itens' }: Props) {
  const estilo = cor ? ({ '--kpi-cor': cor } as CSSProperties) : undefined;
  const conteudo = (
    <>
      <div className="kpi__rotulo">
        <span className="kpi__icone"><Icone size={16} /></span>
        {rotulo}
      </div>
      <div className="kpi__valor">{valor}</div>
      {rodape && <div className="kpi__rodape">{rodape}</div>}
      {para && <div className="kpi__acao">{acao} <ChevronRight size={14} /></div>}
    </>
  );
  if (para) {
    return <Link to={para} className="card kpi kpi--link" style={estilo}>{conteudo}</Link>;
  }
  return <div className="card kpi" style={estilo}>{conteudo}</div>;
}
