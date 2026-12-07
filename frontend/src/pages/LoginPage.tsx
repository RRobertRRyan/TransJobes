import { useState, type FormEvent } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { LogIn } from 'lucide-react';
import { useAuth } from '@/context/AuthContext';
import { MODO_DEMO, mensagemErro } from '@/api/http';
import { Campo } from '@/components/ui/Modal';
import logo from '@/assets/logo-transjobes.jpg';

export default function LoginPage() {
  const { usuario, entrar } = useAuth();
  const navigate = useNavigate();
  const [email, setEmail] = useState(MODO_DEMO ? 'admin@transjobes.com.br' : '');
  const [senha, setSenha] = useState(MODO_DEMO ? 'admin123' : '');
  const [erro, setErro] = useState('');
  const [enviando, setEnviando] = useState(false);

  if (usuario) return <Navigate to="/" replace />;

  async function submit(e: FormEvent) {
    e.preventDefault();
    setEnviando(true);
    setErro('');
    try {
      await entrar(email, senha);
      navigate('/');
    } catch (err) {
      setErro(mensagemErro(err));
    } finally {
      setEnviando(false);
    }
  }

  return (
    <div className="login">
      <div className="login__marca">
        <img src={logo} alt="Transjobes Rodovias e Ferrovias" />
        <h2 style={{ fontSize: 28, margin: 0 }}>Controle de EPIs e Uniformes</h2>
        <p style={{ opacity: 0.85, maxWidth: 440, margin: 0 }}>
          Entradas, entregas por funcionário, custos e indicadores de consumo em um só lugar.
        </p>
      </div>
      <div className="login__form">
        <form onSubmit={submit}>
          <h1 style={{ margin: 0, fontSize: 22 }}>Entrar</h1>
          <p style={{ margin: 0, color: 'var(--muted)' }}>Use sua conta corporativa.</p>
          <Campo label="E-mail">
            <input type="email" required autoFocus value={email} onChange={(e) => setEmail(e.target.value)} />
          </Campo>
          <Campo label="Senha">
            <input type="password" required value={senha} onChange={(e) => setSenha(e.target.value)} />
          </Campo>
          {MODO_DEMO && (
            <div className="alerta alerta--ca">
              Modo demonstração: dados da planilha em memória, sem backend. Login: admin@transjobes.com.br / admin123.
              Outros perfis: manutencao@ / manut123 · operador@ / operador123 (solicitante) · almox@ / almox123 · consulta@ / consulta123 (todos @transjobes.com.br)
            </div>
          )}
          {erro && <div className="alerta alerta--estoque">{erro}</div>}
          <button className="btn btn--primario" style={{ justifyContent: 'center', padding: 11 }} disabled={enviando}>
            <LogIn size={16} /> {enviando ? 'Entrando…' : 'Entrar'}
          </button>
        </form>
      </div>
    </div>
  );
}
