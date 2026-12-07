import { useEffect, useState } from 'react';
import { ShieldCheck, Trash2 } from 'lucide-react';
import { biometriaApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { useToast } from '@/components/ui/Toast';
import { Campo, ConfirmDialog, Modal } from '@/components/ui/Modal';
import CameraFacial from './CameraFacial';
import type { Funcionario } from '@/types';
import type { CapturaFacial, StatusBiometria } from '@/types/requisicao';

export const VERSAO_TERMO = 'v1-2026';

/** Termo exibido ao colaborador antes da captura (LGPD art. 11, I: consentimento específico e destacado). */
function TermoLgpd({ nome }: { nome: string }) {
  return (
    <div className="termo-lgpd" role="document" aria-label="Termo de consentimento">
      <p><strong>Termo de consentimento para tratamento de dado biométrico ({VERSAO_TERMO})</strong></p>
      <p>Eu, <strong>{nome}</strong>, autorizo a Transjobes a tratar meu dado biométrico facial com a finalidade exclusiva de
        confirmar minha identidade na retirada de materiais, peças e EPIs no almoxarifado.</p>
      <p>• Não é armazenada foto: apenas um código numérico (descritor) gerado a partir do rosto, cifrado e sem uso para outra finalidade.</p>
      <p>• O dado não é compartilhado com terceiros e é eliminado no desligamento ou quando eu revogar este consentimento.</p>
      <p>• Posso revogar a qualquer momento, sem prejuízo: a retirada passa a ser feita por PIN com autorização de supervisor.</p>
    </div>
  );
}

interface Props {
  funcionario: Funcionario | null;
  onFechar: () => void;
  onAtualizado: () => void;
}

export default function BiometriaModal({ funcionario, onFechar, onAtualizado }: Props) {
  const avisar = useToast();
  const [status, setStatus] = useState<StatusBiometria | null>(null);
  const [cadastrando, setCadastrando] = useState(false);
  const [consentimento, setConsentimento] = useState(false);
  const [pin, setPin] = useState('');
  const [pin2, setPin2] = useState('');
  const [captura, setCaptura] = useState<CapturaFacial | null>(null);
  const [salvando, setSalvando] = useState(false);
  const [revogar, setRevogar] = useState(false);

  useEffect(() => {
    if (!funcionario) return;
    setStatus(null); setCadastrando(false); setConsentimento(false); setPin(''); setPin2(''); setCaptura(null);
    biometriaApi.status(funcionario.id).then((s) => { setStatus(s); setCadastrando(!s.cadastrada); })
      .catch((e) => avisar(mensagemErro(e), true));
  }, [funcionario, avisar]);

  if (!funcionario) return null;
  const novo = !status?.cadastrada;
  const pinValido = /^\d{4,6}$/.test(pin) && pin === pin2;
  const pinOk = novo ? pinValido : pin === '' || pinValido;
  const podeSalvar = consentimento && !!captura && pinOk && !salvando;

  async function salvar() {
    if (!funcionario || !captura) return;
    setSalvando(true);
    try {
      const s = await biometriaApi.cadastrar(funcionario.id, {
        amostras: captura.amostras, scoreDeteccao: captura.scoreDeteccao, consentimento, versaoTermo: VERSAO_TERMO, pin,
      });
      setStatus(s); setCadastrando(false); setCaptura(null);
      avisar(`Biometria facial de ${funcionario.nome} ${novo ? 'cadastrada' : 'atualizada'}.`);
      onAtualizado();
    } catch (e) {
      avisar(mensagemErro(e), true);
      setCaptura(null); // força nova captura
    } finally {
      setSalvando(false);
    }
  }

  async function confirmarRevogacao() {
    if (!funcionario) return;
    try {
      await biometriaApi.revogar(funcionario.id);
      avisar('Biometria revogada e apagada.');
      setRevogar(false);
      const s = await biometriaApi.status(funcionario.id);
      setStatus(s); setCadastrando(true);
      onAtualizado();
    } catch (e) {
      avisar(mensagemErro(e), true);
    }
  }

  const fmt = (iso: string | null) => (iso ? new Date(iso).toLocaleString('pt-BR') : '—');

  return (
    <>
      <Modal titulo={`Biometria facial · ${funcionario.nome}`} aberto onFechar={onFechar}
        rodape={cadastrando ? (
          <>
            <button className="btn" onClick={() => (novo ? onFechar() : setCadastrando(false))}>Cancelar</button>
            <button className="btn btn--primario" disabled={!podeSalvar} onClick={salvar}>
              {salvando ? 'Salvando…' : 'Salvar biometria'}
            </button>
          </>
        ) : <button className="btn" onClick={onFechar}>Fechar</button>}>
        {!status && <div className="vazio">Carregando…</div>}

        {status && !cadastrando && (
          <div className="atendimento">
            <div className="alerta alerta--ca" style={{ background: 'var(--brand-soft)' }}>
              <ShieldCheck size={18} style={{ flexShrink: 0 }} />
              <span>Biometria cadastrada em <strong>{fmt(status.atualizadoEm)}</strong> · {status.amostras} amostras ·
                termo {status.consentimentoVersao} aceito em {fmt(status.consentimentoEm)} · PIN {status.pinCadastrado ? 'definido' : 'não definido'}.</span>
            </div>
            <div style={{ display: 'flex', gap: 8, flexWrap: 'wrap' }}>
              <button className="btn btn--primario" onClick={() => { setCadastrando(true); setConsentimento(false); }}>Atualizar captura / PIN</button>
              <button className="btn" onClick={() => setRevogar(true)} style={{ color: 'var(--danger)' }}>
                <Trash2 size={16} /> Revogar consentimento e apagar
              </button>
            </div>
          </div>
        )}

        {status && cadastrando && (
          <div className="atendimento">
            <TermoLgpd nome={funcionario.nome} />
            <label className="check-linha">
              <input type="checkbox" checked={consentimento} onChange={(e) => setConsentimento(e.target.checked)} />
              <span>O colaborador leu o termo e <strong>consente</strong> com o tratamento do seu dado biométrico facial.</span>
            </label>

            <div className="form-grade">
              <Campo label={novo ? 'PIN de contingência (4 a 6 dígitos) *' : 'Novo PIN (opcional)'}>
                <input type="password" inputMode="numeric" autoComplete="new-password" maxLength={6} value={pin}
                  onChange={(e) => setPin(e.target.value.replace(/\D/g, ''))} />
              </Campo>
              <Campo label="Confirme o PIN">
                <input type="password" inputMode="numeric" autoComplete="new-password" maxLength={6} value={pin2}
                  onChange={(e) => setPin2(e.target.value.replace(/\D/g, ''))} />
              </Campo>
            </div>
            {pin !== '' && !pinValido && <div className="alerta alerta--ca">O PIN deve ter de 4 a 6 dígitos e as duas digitações devem ser iguais.</div>}

            {captura ? (
              <div className="alerta" style={{ background: 'var(--brand-soft)' }}>
                <ShieldCheck size={18} style={{ flexShrink: 0 }} />
                <span>Rosto capturado ({captura.amostras.length} amostras, qualidade {(captura.scoreDeteccao * 100).toFixed(0)}%).
                  Clique em <strong>Salvar biometria</strong>. <button className="btn btn--chip" onClick={() => setCaptura(null)}>Capturar de novo</button></span>
              </div>
            ) : (
              <CameraFacial amostras={5} desabilitado={!consentimento} onConcluir={setCaptura}
                rotuloIniciar={consentimento ? 'Iniciar captura facial' : 'Registre o consentimento para capturar'} />
            )}
          </div>
        )}
      </Modal>

      <ConfirmDialog titulo="Revogar biometria" rotuloConfirmar="Revogar e apagar" aberto={revogar} onCancelar={() => setRevogar(false)} onConfirmar={confirmarRevogacao}
        mensagem={<>Apagar definitivamente a biometria facial e o PIN de <strong>{funcionario.nome}</strong>?
          As retiradas passarão a exigir nova captura ou autorização de supervisor.</>} />
    </>
  );
}
