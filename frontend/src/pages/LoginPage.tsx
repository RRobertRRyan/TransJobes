import { useState, type FormEvent } from 'react';
import { Navigate, useNavigate } from 'react-router-dom';
import { Eye, EyeOff, Info, Loader2 } from 'lucide-react';
import { useAuth } from '@/context/AuthContext';
import { MODO_DEMO, mensagemErro } from '@/api/http';
import logo from '@/assets/logo-transjobes.jpg';

/** Tela de login: card claro e centralizado, campos espaçados e botão principal em largura total. */
export default function LoginPage() {
  const { usuario, entrar } = useAuth();
  const navigate = useNavigate();
  const [email, setEmail] = useState(MODO_DEMO ? 'admin@transjobes.com.br' : '');
  const [senha, setSenha] = useState(MODO_DEMO ? 'admin123' : '');
  const [verSenha, setVerSenha] = useState(false);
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
    <main className="login">
      <div className="login__card">
        <img className="login__logo" src={logo} alt="Transjobes Rodovias e Ferrovias" />

        <header className="login__cabecalho">
          <h1>Entrar na conta</h1>
          <p>Use suas credenciais corporativas para continuar.</p>
        </header>

        <form className="login__form" onSubmit={submit} aria-describedby={erro ? 'login-erro' : undefined}>
          <div className="login__campo">
            <label htmlFor="login-email">E-mail corporativo</label>
            <input id="login-email" type="email" required autoFocus autoComplete="username" inputMode="email"
              placeholder="nome@transjobes.com.br" value={email} onChange={(e) => setEmail(e.target.value)} />
          </div>

          <div className="login__campo">
            <label htmlFor="login-senha">Senha</label>
            <div className="login__senha">
              <input id="login-senha" type={verSenha ? 'text' : 'password'} required autoComplete="current-password"
                placeholder="Sua senha" value={senha} onChange={(e) => setSenha(e.target.value)} />
              <button type="button" className="login__ver-senha" onClick={() => setVerSenha((v) => !v)}
                aria-label={verSenha ? 'Ocultar senha' : 'Mostrar senha'} aria-pressed={verSenha} aria-controls="login-senha">
                {verSenha ? <EyeOff size={18} /> : <Eye size={18} />}
              </button>
            </div>
          </div>

          {erro && <div id="login-erro" className="login__erro" role="alert">{erro}</div>}

          <button type="submit" className="login__entrar" disabled={enviando} aria-busy={enviando}>
            {enviando ? <><Loader2 size={18} className="girando" aria-hidden="true" /> Entrando…</> : 'Entrar'}
          </button>
        </form>

        {MODO_DEMO && (
          <div className="login__demo">
            <Info size={15} aria-hidden="true" />
            <div>
              <strong>Modo demonstração</strong> · dados em memória, sem backend. Login: admin@transjobes.com.br / admin123.
              <span>Outros perfis: manutencao@ / manut123 · operador@ / operador123 (solicitante) · almox@ / almox123 ·
                consulta@ / consulta123 (todos @transjobes.com.br)</span>
            </div>
          </div>
        )}
      </div>
      <p className="login__rodape">ERP Transjobes · Controle de EPIs e Frota</p>
    </main>
  );
}
