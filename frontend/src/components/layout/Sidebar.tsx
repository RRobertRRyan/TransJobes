import { NavLink } from 'react-router-dom';
import { ArrowDownToLine, ArrowUpFromLine, BookOpenCheck, Gauge, HardHat, LayoutDashboard, ScanFace, Truck, Users, Wrench, X } from 'lucide-react';
import logo from '@/assets/logo-transjobes.jpg';

const ITENS = [
  { secao: 'Painel' },
  { to: '/', label: 'Visão Geral', icon: LayoutDashboard },
  { secao: 'Almoxarifado' },
  { to: '/estoque', label: 'Estoque de EPIs', icon: HardHat },
  { to: '/entradas', label: 'Entradas', icon: ArrowDownToLine },
  { to: '/saidas', label: 'Saídas', icon: ArrowUpFromLine },
  { to: '/retirada', label: 'Retirada biométrica', icon: ScanFace },
  { secao: 'Pessoas' },
  { to: '/funcionarios', label: 'Funcionários', icon: Users },
  { secao: 'Gestão de Frotas' },
  { to: '/frota', label: 'Painel da Frota', icon: Gauge },
  { to: '/frota/veiculos', label: 'Veículos e Máquinas', icon: Truck },
  { to: '/frota/diario', label: 'Diário de Bordo', icon: BookOpenCheck },
  { to: '/frota/ordens', label: 'Ordens de Serviço', icon: Wrench },
] as const;

export default function Sidebar({ gaveta, onFechar }: { gaveta: boolean; onFechar: () => void }) {
  return (
    <aside className="sidebar" id="menu-principal" aria-label="Menu principal">
      <div className="sidebar__topo">
        <div className="sidebar__logo">
          <img src={logo} alt="Transjobes Rodovias e Ferrovias" />
        </div>
        {gaveta && (
          <button className="sidebar__fechar" onClick={onFechar} aria-label="Fechar menu"><X size={20} /></button>
        )}
      </div>
      <nav className="sidebar__nav">
        {ITENS.map((item, i) =>
          'secao' in item ? (
            <div key={i} className="sidebar__secao">{item.secao}</div>
          ) : (
            <NavLink key={item.to} to={item.to} end={item.to === '/' || item.to === '/frota'}
              className={({ isActive }) => `nav-item ${isActive ? 'ativo' : ''}`} title={item.label}>
              <item.icon size={18} />
              <span>{item.label}</span>
            </NavLink>
          ),
        )}
      </nav>
      <div className="sidebar__rodape">ERP Transjobes · EPI e Frota v1.1</div>
    </aside>
  );
}
