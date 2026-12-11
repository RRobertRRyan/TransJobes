/**
 * Imprime (ou salva em PDF pelo diálogo do navegador) a tela atual num layout de relatório:
 * aplica `classe` no <body> (layout fixo de A4 deitado, sem menu e sem botões), força o tema claro e espera os
 * gráficos se redimensionarem antes de abrir o diálogo. Tudo volta ao normal no `afterprint`.
 */
export function imprimirComo(classe: string, esperaMs = 450) {
  const html = document.documentElement;
  const temaAntes = html.dataset.theme;
  html.dataset.theme = 'light';
  document.body.classList.add(classe);
  window.dispatchEvent(new Event('resize'));
  const restaurar = () => {
    document.body.classList.remove(classe);
    if (temaAntes) html.dataset.theme = temaAntes;
    window.dispatchEvent(new Event('resize'));
  };
  window.addEventListener('afterprint', restaurar, { once: true });
  window.setTimeout(() => window.print(), esperaMs);
}
