import { X } from 'lucide-react';
import { useEffect, useRef, type FormEvent, type MouseEvent, type PointerEvent, type ReactNode } from 'react';
import { createPortal } from 'react-dom';
import { travarRolagem } from '@/utils/rolagem';

/** Enquanto o modal está aberto: Esc fecha e a página de fundo não rola. */
function useModalAberto(aberto: boolean, onFechar: () => void) {
  const fechar = useRef(onFechar);
  fechar.current = onFechar;
  useEffect(() => {
    if (!aberto) return;
    const tecla = (e: KeyboardEvent) => e.key === 'Escape' && fechar.current();
    document.addEventListener('keydown', tecla);
    const liberar = travarRolagem();
    return () => {
      document.removeEventListener('keydown', tecla);
      liberar();
    };
  }, [aberto]);
}

/** Fecha só quando o clique começa e termina no fundo (evita fechar ao arrastar uma seleção de texto). */
function useCliqueFundo(onFechar: () => void) {
  const inicio = useRef<EventTarget | null>(null);
  return {
    onPointerDown: (e: PointerEvent) => { inicio.current = e.target; },
    onClick: (e: MouseEvent) => {
      if (e.target === e.currentTarget && inicio.current === e.currentTarget) onFechar();
    },
  };
}

interface ModalProps {
  titulo: string;
  aberto: boolean;
  onFechar: () => void;
  children: ReactNode;
  largo?: boolean;
  rodape?: ReactNode;
  /** classe extra no painel (ex.: modal--grade para folhas largas) */
  classe?: string;
}

export function Modal({ titulo, aberto, onFechar, children, largo, rodape, classe }: ModalProps) {
  useModalAberto(aberto, onFechar);
  const fundo = useCliqueFundo(onFechar);
  if (!aberto) return null;
  return createPortal(
    <div className="modal-fundo" {...fundo}>
      <div className={`card modal ${largo ? 'modal--largo' : ''} ${classe ?? ''}`} role="dialog" aria-modal="true" aria-label={titulo}>
        <div className="modal__cab">
          <h2>{titulo}</h2>
          <button className="btn btn--icone btn--fantasma" onClick={onFechar} aria-label="Fechar"><X size={18} /></button>
        </div>
        <div className="modal__corpo">{children}</div>
        {rodape && <div className="modal__rodape">{rodape}</div>}
      </div>
    </div>,
    document.body,
  );
}

interface FormModalProps {
  titulo: string;
  aberto: boolean;
  salvando?: boolean;
  onFechar: () => void;
  onSalvar: () => void;
  children: ReactNode;
  largo?: boolean;
}

/** Modal de cadastro/edição com os botões Cancelar e Salvar. */
export function FormModal({ titulo, aberto, salvando, onFechar, onSalvar, children, largo }: FormModalProps) {
  useModalAberto(aberto, onFechar);
  const fundo = useCliqueFundo(onFechar);
  if (!aberto) return null;
  const submit = (e: FormEvent) => { e.preventDefault(); if (!salvando) onSalvar(); };
  return createPortal(
    <div className="modal-fundo" {...fundo}>
      <form className={`card modal ${largo ? 'modal--largo' : ''}`} onSubmit={submit} role="dialog" aria-modal="true" aria-label={titulo}>
        <div className="modal__cab">
          <h2>{titulo}</h2>
          <button type="button" className="btn btn--icone btn--fantasma" onClick={onFechar} aria-label="Fechar"><X size={18} /></button>
        </div>
        <div className="modal__corpo"><div className="form-grade">{children}</div></div>
        <div className="modal__rodape">
          <button type="button" className="btn" onClick={onFechar}>Cancelar</button>
          <button type="submit" className="btn btn--primario" disabled={salvando}>
            {salvando ? 'Salvando…' : 'Salvar'}
          </button>
        </div>
      </form>
    </div>,
    document.body,
  );
}

interface ConfirmProps {
  aberto: boolean;
  mensagem: ReactNode;
  onConfirmar: () => void;
  onCancelar: () => void;
  titulo?: string;
  rotuloConfirmar?: string;
}

export function ConfirmDialog({ aberto, mensagem, onConfirmar, onCancelar, titulo = 'Confirmar exclusão', rotuloConfirmar = 'Excluir' }: ConfirmProps) {
  return (
    <Modal titulo={titulo} aberto={aberto} onFechar={onCancelar}
      rodape={<>
        <button className="btn" onClick={onCancelar}>Voltar</button>
        <button className="btn btn--perigo" onClick={onConfirmar}>{rotuloConfirmar}</button>
      </>}>
      {mensagem}
    </Modal>
  );
}

/** Campo de formulário com rótulo. */
export function Campo({ label, children, inteiro }: { label: string; children: ReactNode; inteiro?: boolean }) {
  return (
    <label className={`campo ${inteiro ? 'inteiro' : ''}`}>
      <span className="campo__rotulo">{label}</span>
      {children}
    </label>
  );
}
