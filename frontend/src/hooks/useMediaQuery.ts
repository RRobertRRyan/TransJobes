import { useSyncExternalStore } from 'react';

/** Retorna true enquanto a media query CSS for verdadeira (atualiza ao girar/redimensionar a tela). */
export function useMediaQuery(query: string) {
  return useSyncExternalStore(
    (avisar) => {
      const mq = window.matchMedia(query);
      mq.addEventListener('change', avisar);
      return () => mq.removeEventListener('change', avisar);
    },
    () => window.matchMedia(query).matches,
    () => false,
  );
}

/** Breakpoints usados em todo o sistema (mantidos em sincronia com o global.css). */
export const MQ_CELULAR = '(max-width: 640px)';
export const MQ_GAVETA = '(max-width: 900px)';
export const MQ_TABLET = '(max-width: 1200px)';

export const useCelular = () => useMediaQuery(MQ_CELULAR);
