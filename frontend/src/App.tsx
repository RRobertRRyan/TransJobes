import { Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './context/AuthContext';
import AppLayout from './components/layout/AppLayout';
import LoginPage from './pages/LoginPage';
import VisaoGeralPage from './pages/VisaoGeralPage';
import EpisPage from './pages/EpisPage';
import MovimentacoesPage from './pages/MovimentacoesPage';
import FuncionariosPage from './pages/FuncionariosPage';
import RetiradaBiometricaPage from './pages/RetiradaBiometricaPage';
import PainelFrotaPage from './pages/frota/PainelFrotaPage';
import VeiculosPage from './pages/frota/VeiculosPage';
import DiarioBordoPage from './pages/frota/DiarioBordoPage';
import OrdensServicoPage from './pages/frota/OrdensServicoPage';
import SolicitacoesPage from './pages/SolicitacoesPage';

function RotaPrivada({ children }: { children: JSX.Element }) {
  const { usuario } = useAuth();
  return usuario ? children : <Navigate to="/login" replace />;
}

/** Telas internas do almoxarifado/frota: o encarregado é levado para a tela da equipe dele. */
function SemEncarregado({ children }: { children: JSX.Element }) {
  const { encarregado } = useAuth();
  return encarregado ? <Navigate to="/solicitacoes" replace /> : children;
}

export default function App() {
  return (
    <Routes>
      <Route path="/login" element={<LoginPage />} />
      <Route
        element={
          <RotaPrivada>
            <AppLayout />
          </RotaPrivada>
        }
      >
        <Route index element={<SemEncarregado><VisaoGeralPage /></SemEncarregado>} />
        <Route path="estoque" element={<SemEncarregado><EpisPage /></SemEncarregado>} />
        <Route path="entradas" element={<SemEncarregado><MovimentacoesPage modo="entradas" /></SemEncarregado>} />
        <Route path="saidas" element={<SemEncarregado><MovimentacoesPage modo="saidas" /></SemEncarregado>} />
        <Route path="retirada" element={<SemEncarregado><RetiradaBiometricaPage /></SemEncarregado>} />
        <Route path="funcionarios" element={<SemEncarregado><FuncionariosPage /></SemEncarregado>} />
        <Route path="frota" element={<SemEncarregado><PainelFrotaPage /></SemEncarregado>} />
        <Route path="frota/veiculos" element={<SemEncarregado><VeiculosPage /></SemEncarregado>} />
        <Route path="frota/diario" element={<SemEncarregado><DiarioBordoPage /></SemEncarregado>} />
        <Route path="frota/ordens" element={<SemEncarregado><OrdensServicoPage /></SemEncarregado>} />
        <Route path="solicitacoes" element={<SolicitacoesPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
