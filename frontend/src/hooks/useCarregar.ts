import { useCallback, useEffect, useRef, useState } from 'react';
import { mensagemErro } from '@/api/http';

/**
 * Carrega dados assíncronos e recarrega quando as dependências mudam.
 * Só a resposta da chamada MAIS RECENTE é aplicada: ao digitar numa busca, uma resposta lenta de um texto
 * anterior não sobrescreve o resultado do texto atual.
 */
export function useCarregar<T>(fn: () => Promise<T>, deps: unknown[]) {
  const [dados, setDados] = useState<T | null>(null);
  const [carregando, setCarregando] = useState(true);
  const [erro, setErro] = useState<string | null>(null);

  // eslint-disable-next-line react-hooks/exhaustive-deps
  const carregar = useCallback(fn, deps);

  const ultima = useRef(0);

  const recarregar = useCallback(async () => {
    const minha = ++ultima.current;
    setCarregando(true);
    try {
      const r = await carregar();
      if (minha !== ultima.current) return;
      setDados(r);
      setErro(null);
    } catch (e) {
      if (minha === ultima.current) setErro(mensagemErro(e));
    } finally {
      if (minha === ultima.current) setCarregando(false);
    }
  }, [carregar]);

  useEffect(() => { recarregar(); }, [recarregar]);

  return { dados, carregando, erro, recarregar };
}
