import axios, { AxiosError, type InternalAxiosRequestConfig } from 'axios';

export const TOKEN_KEY = 'transjobes.token';
export const USER_KEY = 'transjobes.usuario';

/** true quando iniciado com `npm run demo` (arquivo .env.demo). */
export const MODO_DEMO = import.meta.env.VITE_DEMO === 'true';

export const http = axios.create({
  baseURL: '/api',
  // No modo demonstração as requisições não saem do navegador: um "servidor" em memória
  // (src/mock/mockAdapter.ts) responde com os dados da planilha. Carregado sob demanda.
  ...(MODO_DEMO
    ? { adapter: async (config: InternalAxiosRequestConfig) => (await import('@/mock/mockAdapter')).default(config) }
    : {}),
});

http.interceptors.request.use((config) => {
  const token = localStorage.getItem(TOKEN_KEY);
  if (token) config.headers.Authorization = `Bearer ${token}`;
  return config;
});

http.interceptors.response.use(
  (r) => r,
  (err: AxiosError) => {
    if (err.response?.status === 401 && !err.config?.url?.includes('/auth/login')) {
      localStorage.removeItem(TOKEN_KEY);
      localStorage.removeItem(USER_KEY);
      window.location.href = '/login';
    }
    return Promise.reject(err);
  },
);

/** Extrai a mensagem amigável enviada pelo GlobalExceptionHandler do backend. */
export function mensagemErro(err: unknown): string {
  const e = err as AxiosError<{ mensagem?: string; campos?: Record<string, string> }>;
  const data = e.response?.data;
  if (data?.campos) return Object.entries(data.campos).map(([c, m]) => `${c}: ${m}`).join(' · ');
  return data?.mensagem ?? 'Não foi possível concluir a operação.';
}

/** Serializa filtros removendo vazios; arrays viram "tipos=A&tipos=B". */
export function params(obj: object) {
  const p = new URLSearchParams();
  Object.entries(obj).forEach(([k, v]) => {
    if (v === undefined || v === null || v === '') return;
    if (Array.isArray(v)) v.forEach((x) => p.append(k, String(x)));
    else p.append(k, String(v));
  });
  return p;
}
