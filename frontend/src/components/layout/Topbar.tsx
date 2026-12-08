import { useEffect, useRef, useState } from 'react';
import { ChevronDown, KeyRound, LogOut, Menu, Moon, Sun } from 'lucide-react';
import TrocarSenhaModal from './TrocarSenhaModal';
import { useAuth } from '@/context/AuthContext';
import { useTheme } from '@/context/ThemeContext';
import { iniciais } from '@/utils/format';
import { MODO_DEMO } from '@/api/http';

const PERFIL: Record<string, string> = { ADMIN: 'Administrador', ALMOXARIFE: 'Almoxarife', MANUTENCAO: 'Manutenção', SOLICITANTE: 'Solicitante', CONSULTA: 'Consulta', ENCARREGADO: 'Encarregado' };

export default function Topbar({ titulo, onMenu, menuAberto }: { titulo: string; onMenu: () => void; menuAberto: boolean }) {
  const { usuario, sair } = useAuth();
  const { tema, alternar } = useTheme();
  const [aberto, setAberto] = useState(false);
  const [trocaSenha, setTrocaSenha] = useState(false);
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!aberto) return;
    // pointerdown cobre mouse, toque e caneta
    const fora = (e: PointerEvent) => ref.current && !ref.current.contains(e.target as Node) && setAberto(false);
    const tecla = (e: KeyboardEvent) => e.key === 'Escape' && setAberto(false);
    document.addEventListener('pointerdown', fora);
    document.addEventListener('keydown', tecla);
    return () => {
      document.removeEventListener('pointerdown', fora);
      document.removeEventListener('keydown', tecla);
    };
  }, [aberto]);

  if (!usuario) return null;

  return (
    <header className="topbar">
      <button className="btn btn--icone btn--fantasma" onClick={onMenu} aria-controls="menu-principal"
        aria-expanded={menuAberto} aria-label={menuAberto ? 'Recolher menu' : 'Abrir menu'}>
        <Menu size={20} />
      </button>
      <h1 title={titulo}>{titulo}</h1>
      {MODO_DEMO && (
        <span className="badge badge--alerta topbar__demo" title="Dados de exemplo em memória. Recarregar a página restaura os dados iniciais.">
          <span className="so-desktop">Modo demonstração</span>
          <span className="so-celular">Demo</span>
        </span>
      )}

      <div className="topbar__acoes">
        <button className="btn btn--icone" onClick={alternar}
          aria-label={tema === 'claro' ? 'Ativar modo escuro' : 'Ativar modo claro'}
          title={tema === 'claro' ? 'Ativar modo escuro' : 'Ativar modo claro'}>
          {tema === 'claro' ? <Moon size={18} /> : <Sun size={18} />}
        </button>

        <div className="conta" ref={ref}>
          <button type="button" className="conta__botao" onClick={() => setAberto((a) => !a)}
            aria-haspopup="menu" aria-expanded={aberto} aria-label="Menu da conta">
            <div className="avatar">{iniciais(usuario.nome)}</div>
            <div className="conta__textos">
              <div className="conta__nome">{usuario.nome}</div>
              <div className="conta__perfil">{PERFIL[usuario.perfil]}</div>
            </div>
            <ChevronDown size={16} className={`conta__seta ${aberto ? 'girada' : ''}`} />
          </button>
          {aberto && (
            <div className="menu" role="menu">
              <div className="menu__info">
                <strong className="menu__nome">{usuario.nome}</strong>
                {PERFIL[usuario.perfil]}<br />
                <span className="menu__email">{usuario.email}</span>
                {usuario.setor && <><br /><span className="menu__email">{usuario.setor}</span></>}
              </div>
              <button role="menuitem" onClick={() => { setAberto(false); setTrocaSenha(true); }}><KeyRound size={16} /> Trocar senha</button>
              <button role="menuitem" onClick={sair}><LogOut size={16} /> Sair</button>
            </div>
          )}
        </div>
      </div>
      <TrocarSenhaModal aberto={trocaSenha} onFechar={() => setTrocaSenha(false)} />
    </header>
  );
}
