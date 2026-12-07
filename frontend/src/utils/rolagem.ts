let travas = 0;

/** Impede a página de rolar por trás de gavetas/modais. Devolve a função que libera. Suporta vários ao mesmo tempo. */
export function travarRolagem() {
  travas += 1;
  document.body.classList.add('sem-rolagem');
  let liberado = false;
  return () => {
    if (liberado) return;
    liberado = true;
    travas = Math.max(0, travas - 1);
    if (travas === 0) document.body.classList.remove('sem-rolagem');
  };
}
