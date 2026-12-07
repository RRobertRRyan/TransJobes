import { useCallback, useEffect, useState } from 'react';
import { mensagemErro } from '@/api/http';

/** Carrega dados assíncronos e recarrega quando as dependências mudam. */
export function useCarregar<T>(fn: () => Promise<T>, deps: unknown[]) {
  const [dados, setDados] = useState<T | null>(null);
  const [carregando, setCarregando] = useState(true);
  const [erro, setErro] = useState<string | null>(null);

  // eslint-disable-next-line react-hooks/exhaustive-deps
  const carregar = useCallback(fn, deps);

  const recarregar = useCallback(async () => {
    setCarregando(true);
    try {
      setDados(await carregar());
      setErro(null);
    } catch (e) {
      setErro(mensagemErro(e));
    } finally {
      setCarregando(false);
    }
  }, [carregar]);

  useEffect(() => { recarregar(); }, [recarregar]);

  return { dados, carregando, erro, recarregar };
}
