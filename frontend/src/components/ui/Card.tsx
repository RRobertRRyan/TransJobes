import type { ReactNode } from 'react';

interface Props {
  titulo?: string;
  subtitulo?: string;
  acoes?: ReactNode;
  children: ReactNode;
  semPadding?: boolean;
}

export default function Card({ titulo, subtitulo, acoes, children, semPadding }: Props) {
  return (
    <section className="card">
      {(titulo || acoes) && (
        <div className="card__cab">
          <div>
            {titulo && <h3 className="card__titulo">{titulo}</h3>}
            {subtitulo && <div className="card__sub">{subtitulo}</div>}
          </div>
          {acoes}
        </div>
      )}
      <div className={semPadding ? '' : 'card__corpo'}>{children}</div>
    </section>
  );
}
