import { createContext, useCallback, useContext, useMemo, useState, type ReactNode } from 'react';
import { authApi } from '@/api/services';
import { TOKEN_KEY, USER_KEY } from '@/api/http';
import type { Usuario } from '@/types';

/**
 * Permissões por perfil (espelham o SecurityConfig do backend):
 *  - podeEditar  : cadastros e movimentações do almoxarifado (ADMIN, ALMOXARIFE)
 *  - podeFrota   : veículos, diário, gestão de OS, reservar/editar/aprovar requisições (+ MANUTENCAO)
 *  - podeAbrirOS : abrir OS e pedir materiais (+ SOLICITANTE, cujo pedido aguarda aprovação)
 *  - podeRetirar : atender retiradas no almoxarifado (ADMIN, ALMOXARIFE)
 *  - encarregado : ENCARREGADO, só solicita para a própria equipe (a API não envia valores nem dados de outras equipes)
 *  - podeVerValores: custos e preços (R$). Espelha o Visibilidade do backend: todos menos o encarregado.
 */
interface AuthCtx {
  usuario: Usuario | null;
  podeEditar: boolean;
  podeFrota: boolean;
  podeAbrirOS: boolean;
  podeRetirar: boolean;
  /** O pedido de materiais vira reserva direto (true) ou aguarda aprovação (false). */
  podeReservar: boolean;
  encarregado: boolean;
  podeVerValores: boolean;
  entrar: (email: string, senha: string) => Promise<void>;
  sair: () => void;
}

const Ctx = createContext<AuthCtx>(null!);

function lerUsuario(): Usuario | null {
  try {
    const raw = localStorage.getItem(USER_KEY);
    return raw && localStorage.getItem(TOKEN_KEY) ? (JSON.parse(raw) as Usuario) : null;
  } catch {
    return null;
  }
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const [usuario, setUsuario] = useState<Usuario | null>(lerUsuario);

  const entrar = useCallback(async (email: string, senha: string) => {
    const r = await authApi.login(email, senha);
    localStorage.setItem(TOKEN_KEY, r.token);
    localStorage.setItem(USER_KEY, JSON.stringify(r.usuario));
    setUsuario(r.usuario);
  }, []);

  const sair = useCallback(() => {
    localStorage.removeItem(TOKEN_KEY);
    localStorage.removeItem(USER_KEY);
    setUsuario(null);
  }, []);

  const value = useMemo(
    () => {
      const p = usuario?.perfil;
      const almox = p === 'ADMIN' || p === 'ALMOXARIFE';
      const frota = almox || p === 'MANUTENCAO';
      return {
        usuario, entrar, sair, podeEditar: almox, podeFrota: frota, podeAbrirOS: frota || p === 'SOLICITANTE',
        podeRetirar: almox, podeReservar: frota,
        encarregado: p === 'ENCARREGADO', podeVerValores: !!p && p !== 'ENCARREGADO',
      };
    },
    [usuario, entrar, sair],
  );
  return <Ctx.Provider value={value}>{children}</Ctx.Provider>;
}

export const useAuth = () => useContext(Ctx);
