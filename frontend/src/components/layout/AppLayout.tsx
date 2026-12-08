import { useEffect, useState } from 'react';
import { Outlet, useLocation } from 'react-router-dom';
import Sidebar from './Sidebar';
import Topbar from './Topbar';
import { MQ_GAVETA, MQ_TABLET, useMediaQuery } from '@/hooks/useMediaQuery';
import { travarRolagem } from '@/utils/rolagem';

const TITULOS: Record<string, string> = {
  '/': 'Visão Geral',
  '/estoque': 'Estoque de EPIs',
  '/entradas': 'Entradas de EPIs',
  '/saidas': 'Saídas de EPIs',
  '/retirada': 'Retirada Biométrica',
  '/funcionarios': 'Funcionários',
  '/frota': 'Painel da Frota',
  '/frota/veiculos': 'Veículos e Máquinas',
  '/frota/diario': 'Diário de Bordo',
  '/frota/ordens': 'Ordens de Serviço',
  '/solicitacoes': 'Solicitações de EPI das equipes',
};

export default function AppLayout() {
  const { pathname } = useLocation();
  // celular e tablet em pé: menu vira gaveta sobre o conteúdo
  const gaveta = useMediaQuery(MQ_GAVETA);
  // tablet deitado / notebook pequeno: menu começa recolhido (só ícones)
  const tablet = useMediaQuery(MQ_TABLET);
  const [recolhido, setRecolhido] = useState(tablet);
  const [gavetaAberta, setGavetaAberta] = useState(false);

  useEffect(() => { setRecolhido(tablet); }, [tablet]);
  useEffect(() => { setGavetaAberta(false); }, [pathname, gaveta]);

  // gaveta aberta: trava a rolagem da página e fecha com Esc
  useEffect(() => {
    if (!gavetaAberta) return;
    const tecla = (e: KeyboardEvent) => e.key === 'Escape' && setGavetaAberta(false);
    document.addEventListener('keydown', tecla);
    const liberar = travarRolagem();
    return () => {
      document.removeEventListener('keydown', tecla);
      liberar();
    };
  }, [gavetaAberta]);

  // rola para o topo ao trocar de tela
  useEffect(() => { window.scrollTo({ top: 0 }); }, [pathname]);

  const classes = ['app', !gaveta && recolhido ? 'recolhido' : '', gaveta ? 'modo-gaveta' : '', gavetaAberta ? 'gaveta-aberta' : '']
    .filter(Boolean).join(' ');

  return (
    <div className={classes}>
      <Sidebar gaveta={gaveta} onFechar={() => setGavetaAberta(false)} />
      {gaveta && (
        <div className="sidebar-fundo" onClick={() => setGavetaAberta(false)} aria-hidden="true" />
      )}
      <div className="main">
        <Topbar titulo={TITULOS[pathname] ?? ''} menuAberto={gaveta ? gavetaAberta : !recolhido}
          onMenu={() => (gaveta ? setGavetaAberta((a) => !a) : setRecolhido((r) => !r))} />
        <main className="conteudo" key={pathname}>
          <Outlet />
        </main>
      </div>
    </div>
  );
}
