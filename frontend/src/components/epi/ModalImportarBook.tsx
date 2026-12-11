import { useRef, useState, type DragEvent } from 'react';
import { AlertTriangle, Barcode, CheckCircle2, ChevronDown, FileSpreadsheet, Info, Loader2, Upload, X } from 'lucide-react';
import { catalogoEpiApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { Modal } from '@/components/ui/Modal';
import type { ResultadoImportacaoBook } from '@/types/catalogo';
import { numero } from '@/utils/format';

const LIMITE_MB = 5;

interface Props {
  aberto: boolean;
  onFechar: () => void;
  onImportado?: (r: ResultadoImportacaoBook) => void;
}

/**
 * Conferência antes do envio (o servidor repete tudo): extensão, tamanho e assinatura do conteúdo
 * (.xlsx é um pacote ZIP "PK"; .json é texto começando por "[").
 */
async function validarArquivo(f: File): Promise<string | null> {
  const nome = f.name.toLowerCase();
  if (nome.endsWith('.xls')) return 'Formato .xls não é aceito: abra no Excel e salve como .xlsx.';
  if (!nome.endsWith('.xlsx') && !nome.endsWith('.json')) return 'Selecione a planilha do Book (.xlsx) ou o epis.json.';
  if (f.size === 0) return 'O arquivo está vazio.';
  if (f.size > LIMITE_MB * 1024 * 1024) return `O arquivo passa do limite de ${LIMITE_MB} MB.`;
  const ini = new Uint8Array(await f.slice(0, 64).arrayBuffer());
  if (nome.endsWith('.xlsx')) {
    if (ini[0] === 0x50 && ini[1] === 0x4b && ini[2] === 0x03 && ini[3] === 0x04) return null;
    return ini[0] === 0xd0 && ini[1] === 0xcf
      ? 'A planilha está no formato antigo ou protegida por senha: abra no Excel e salve como .xlsx sem senha.'
      : 'Este arquivo não é uma planilha .xlsx.';
  }
  const texto = new TextDecoder().decode(ini).replace(/^﻿/, '').trimStart();
  return texto.startsWith('[') ? null : 'Este arquivo .json não é o epis.json do Book.';
}

const tamanho = (b: number) => (b < 1024 * 1024 ? `${Math.max(1, Math.round(b / 1024))} KB` : `${(b / 1024 / 1024).toFixed(1)} MB`);
const plural = (n: number, um: string, varios: string) => `${numero(n)} ${n === 1 ? um : varios}`;

/**
 * Importação do Book de EPIs da Rumo em um passo: a planilha original (.xlsx) vai direto para o servidor, que lê,
 * converte e grava (o epis.json do script continua aceito). Reimportar atualiza CA, validade e descrições e
 * nunca apaga códigos de barras já cadastrados.
 */
export default function ModalImportarBook({ aberto, onFechar, onImportado }: Props) {
  const input = useRef<HTMLInputElement>(null);
  const [arquivo, setArquivo] = useState<File | null>(null);
  const [erro, setErro] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);
  const [arrastando, setArrastando] = useState(false);
  const [resultado, setResultado] = useState<ResultadoImportacaoBook | null>(null);
  const [verAvisos, setVerAvisos] = useState(false);

  const limparArquivo = () => { setArquivo(null); if (input.current) input.current.value = ''; };
  const recomecar = () => { limparArquivo(); setErro(null); setResultado(null); setVerAvisos(false); };
  const fechar = () => { if (!enviando) { recomecar(); onFechar(); } };

  async function escolher(f: File | undefined) {
    if (!f || enviando) return;
    setResultado(null); setErro(null);
    const problema = await validarArquivo(f);
    if (problema) { setErro(problema); limparArquivo(); return; }
    setArquivo(f);
  }

  async function importar() {
    if (!arquivo) return;
    setEnviando(true); setErro(null);
    try {
      const r = await catalogoEpiApi.importar(arquivo);
      setResultado(r); limparArquivo();
      onImportado?.(r);
    } catch (e) {
      setErro(mensagemErro(e)); // o arquivo continua escolhido para trocar ou tentar de novo
    } finally {
      setEnviando(false);
    }
  }

  const soltar = (e: DragEvent) => { e.preventDefault(); setArrastando(false); void escolher(e.dataTransfer.files[0]); };

  return (
    <Modal titulo="Importar Book de EPIs (Rumo)" aberto={aberto} onFechar={fechar}
      rodape={<>
        <button className="btn" onClick={fechar} disabled={enviando}>Fechar</button>
        {resultado ? (
          <button className="btn btn--primario" onClick={recomecar}><Upload size={16} /> Importar outro arquivo</button>
        ) : (
          <button className="btn btn--primario" onClick={importar} disabled={!arquivo || enviando} aria-busy={enviando}>
            {enviando ? <><Loader2 size={16} className="girando" /> Importando…</> : <><Upload size={16} /> Importar</>}
          </button>
        )}
      </>}>
      <div className="importacao">
        {!resultado && (
          <>
            <label className={`importacao__arquivo importacao__arquivo--grande ${arrastando ? 'arrastando' : ''} ${arquivo ? 'escolhido' : ''} ${enviando ? 'ocupado' : ''}`}
              onDragOver={(e) => { e.preventDefault(); if (!enviando) setArrastando(true); }}
              onDragLeave={() => setArrastando(false)} onDrop={soltar}>
              <input ref={input} type="file" className="sr-only" disabled={enviando}
                accept=".xlsx,.json,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,application/json"
                onChange={(e) => void escolher(e.target.files?.[0])} />
              <FileSpreadsheet size={30} aria-hidden="true" />
              {arquivo ? (
                <span><strong>{arquivo.name}</strong><br /><small>{tamanho(arquivo.size)} · clique para trocar</small></span>
              ) : (
                <span><strong>Arraste a planilha do Book da Rumo</strong> ou clique para escolher<br />
                  <small>.xlsx (ou epis.json) · até {LIMITE_MB} MB</small></span>
              )}
              {arquivo && !enviando && (
                <button type="button" className="btn btn--icone btn--fantasma" aria-label="Remover arquivo"
                  onClick={(e) => { e.preventDefault(); limparArquivo(); setErro(null); }}><X size={16} /></button>
              )}
            </label>
            {erro && <div className="importacao__falha" role="alert"><AlertTriangle size={16} /> <span>{erro}</span></div>}
            <p className="importacao__dica"><Info size={14} /> Reimportar atualiza CA, validade e descrições. Códigos de barras já cadastrados são mantidos.</p>
          </>
        )}

        {resultado && (
          <section className="importacao__resultado importacao__resultado--book" aria-live="polite">
            <div className="importacao__total ok">
              <CheckCircle2 size={20} />
              <div><strong>{plural(resultado.total, 'item importado', 'itens importados')}</strong>
                <small>{plural(resultado.novos, 'novo', 'novos')} · {plural(resultado.atualizados, 'atualizado', 'atualizados')}
                  {resultado.desativados > 0 && ` · ${plural(resultado.desativados, 'saiu do book (desativado)', 'saíram do book (desativados)')}`}
                  {resultado.descartadas > 0 && ` · ${plural(resultado.descartadas, 'linha ignorada', 'linhas ignoradas')}`}</small></div>
            </div>

            <div className="resumo-book">
              <span className="resumo-book__rotulo">Situação dos CAs</span>
              <div className="resumo-book__selos">
                <span className="selo-ca selo-ca--valido">✓ {plural(resultado.caValido, 'válido', 'válidos')}
                  {resultado.caVencendo > 0 && ` (${numero(resultado.caVencendo)} vencem em até 90 dias)`}</span>
                <span className="selo-ca selo-ca--vencido">✕ {plural(resultado.caVencido, 'vencido', 'vencidos')}</span>
                {resultado.caSemValidade > 0 && <span className="selo-ca selo-ca--vencendo">{plural(resultado.caSemValidade, 'sem validade', 'sem validade')}</span>}
                <span className="selo-ca selo-ca--sem-data">{numero(resultado.semCa)} sem CA (NA)</span>
              </div>
            </div>

            <div className="resumo-book">
              <span className="resumo-book__rotulo"><Barcode size={14} aria-hidden="true" /> Códigos de barras</span>
              <span>
                {plural(resultado.codigosPreservados, 'preservado', 'preservados')}
                {resultado.codigosTransferidos > 0 && ` · ${plural(resultado.codigosTransferidos, 'transferido', 'transferidos')} para ID novo do mesmo produto`}
                {resultado.estoqueRevinculado > 0 && ` · ${plural(resultado.estoqueRevinculado, 'EPI do estoque revinculado', 'EPIs do estoque revinculados')}`}
              </span>
            </div>

            {resultado.avisos.length > 0 && (
              <div>
                <button type="button" className="btn btn--link resumo-book__avisos" aria-expanded={verAvisos} onClick={() => setVerAvisos((v) => !v)}>
                  <AlertTriangle size={14} /> {plural(resultado.avisos.length, 'aviso', 'avisos')}
                  <ChevronDown size={14} className={verAvisos ? 'girado' : undefined} />
                </button>
                {verAvisos && <ul className="importacao__erros">{resultado.avisos.map((a) => <li key={a}>{a}</li>)}</ul>}
              </div>
            )}
            <small className="resumo-book__origem">Lido de: {resultado.origem}</small>
          </section>
        )}
      </div>
    </Modal>
  );
}
