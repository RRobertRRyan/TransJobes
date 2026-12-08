import { useState } from 'react';
import { authApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { FormModal, Campo } from '@/components/ui/Modal';
import { useToast } from '@/components/ui/Toast';

/** Cada usuário troca a própria senha (ex.: encarregado depois do primeiro acesso). */
export default function TrocarSenhaModal({ aberto, onFechar }: { aberto: boolean; onFechar: () => void }) {
  const avisar = useToast();
  const [f, setF] = useState({ atual: '', nova: '', confirma: '' });
  const [salvando, setSalvando] = useState(false);

  const fechar = () => { setF({ atual: '', nova: '', confirma: '' }); onFechar(); };

  async function salvar() {
    if (f.nova.length < 10) { avisar('A nova senha deve ter pelo menos 10 caracteres.', true); return; }
    if (f.nova !== f.confirma) { avisar('A confirmação não confere com a nova senha.', true); return; }
    setSalvando(true);
    try {
      await authApi.trocarSenha(f.atual, f.nova);
      avisar('Senha alterada.');
      fechar();
    } catch (e) {
      avisar(mensagemErro(e), true);
    } finally {
      setSalvando(false);
    }
  }

  return (
    <FormModal titulo="Trocar senha" aberto={aberto} salvando={salvando} onFechar={fechar} onSalvar={salvar}>
      <Campo label="Senha atual" inteiro>
        <input type="password" autoComplete="current-password" required value={f.atual} onChange={(e) => setF({ ...f, atual: e.target.value })} />
      </Campo>
      <Campo label="Nova senha (mín. 10 caracteres)">
        <input type="password" autoComplete="new-password" required minLength={10} maxLength={72} value={f.nova} onChange={(e) => setF({ ...f, nova: e.target.value })} />
      </Campo>
      <Campo label="Confirme a nova senha">
        <input type="password" autoComplete="new-password" required value={f.confirma} onChange={(e) => setF({ ...f, confirma: e.target.value })} />
      </Campo>
    </FormModal>
  );
}
