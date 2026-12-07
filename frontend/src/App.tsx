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

function RotaPrivada({ children }: { children: JSX.Element }) {
  const { usuario } = useAuth();
  return usuario ? children : <Navigate to="/login" replace />;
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
        <Route index element={<VisaoGeralPage />} />
        <Route path="estoque" element={<EpisPage />} />
        <Route path="entradas" element={<MovimentacoesPage modo="entradas" />} />
        <Route path="saidas" element={<MovimentacoesPage modo="saidas" />} />
        <Route path="retirada" element={<RetiradaBiometricaPage />} />
        <Route path="funcionarios" element={<FuncionariosPage />} />
        <Route path="frota" element={<PainelFrotaPage />} />
        <Route path="frota/veiculos" element={<VeiculosPage />} />
        <Route path="frota/diario" element={<DiarioBordoPage />} />
        <Route path="frota/ordens" element={<OrdensServicoPage />} />
      </Route>
      <Route path="*" element={<Navigate to="/" replace />} />
    </Routes>
  );
}
