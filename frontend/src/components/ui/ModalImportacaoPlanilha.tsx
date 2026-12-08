import { useRef, useState, type DragEvent } from 'react';
import { AlertTriangle, CheckCircle2, Download, FileSpreadsheet, Info, Upload, X } from 'lucide-react';
import { Modal } from '@/components/ui/Modal';
import { planilhaApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { exportarXlsx } from '@/utils/xlsx';
import { numero } from '@/utils/format';
import {
  EXTENSOES_PLANILHA, LIMITE_PLANILHA_MB, MODELOS_PLANILHA, type ModuloImportacao, type ResultadoImportacao,
} from '@/types/planilha';

interface Props {
  modulo: ModuloImportacao;
  aberto: boolean;
  onFechar: () => void;
  /** Chamado quando ao menos uma linha foi gravada (para recarregar a lista da página). */
  onImportado?: (r: ResultadoImportacao) => void;
}

/**
 * Validação antes do envio (o servidor repete tudo): extensão, tamanho e a assinatura do conteúdo
 * (.xlsx é um pacote ZIP "PK"; .csv é texto, sem bytes nulos).
 */
async function validarArquivo(f: File): Promise<string | null> {
  const nome = f.name.toLowerCase();
  if (!EXTENSOES_PLANILHA.some((e) => nome.endsWith(e))) {
    return nome.endsWith('.xls') ? 'Formato .xls não é aceito: abra no Excel e salve como .xlsx.' : 'Selecione um arquivo .xlsx ou .csv.';
  }
  if (f.size === 0) return 'O arquivo está vazio.';
  if (f.size > LIMITE_PLANILHA_MB * 1024 * 1024) return `O arquivo passa do limite de ${LIMITE_PLANILHA_MB} MB.`;
  const ini = new Uint8Array(await f.slice(0, 4096).arrayBuffer());
  const zip = ini[0] === 0x50 && ini[1] === 0x4b && ini[2] === 0x03 && ini[3] === 0x04;
  if (nome.endsWith('.xlsx') && !zip) {
    return ini[0] === 0xd0 && ini[1] === 0xcf
      ? 'A planilha está no formato antigo ou protegida por senha: salve como .xlsx sem senha.'
      : 'O conteúdo do arquivo não é uma planilha .xlsx válida.';
  }
  if (nome.endsWith('.csv') && (zip || ini.includes(0))) return 'O conteúdo do arquivo não é um CSV (texto).';
  return null;
}

const tamanho = (b: number) => (b < 1024 * 1024 ? `${Math.max(1, Math.round(b / 1024))} KB` : `${(b / 1024 / 1024).toFixed(1)} MB`);

export default function ModalImportacaoPlanilha({ modulo, aberto, onFechar, onImportado }: Props) {
  const modelo = MODELOS_PLANILHA[modulo];
  const input = useRef<HTMLInputElement>(null);
  const [arquivo, setArquivo] = useState<File | null>(null);
  const [erroArquivo, setErroArquivo] = useState<string | null>(null);
  const [enviando, setEnviando] = useState(false);
  const [baixando, setBaixando] = useState(false);
  const [resultado, setResultado] = useState<ResultadoImportacao | null>(null);
  const [arrastando, setArrastando] = useState(false);

  const limpar = () => {
    setArquivo(null); setErroArquivo(null); setResultado(null);
    if (input.current) input.current.value = '';
  };
  const fechar = () => { if (!enviando) { limpar(); onFechar(); } };

  async function escolher(f: File | undefined) {
    setResultado(null);
    if (!f) return;
    const erro = await validarArquivo(f);
    setErroArquivo(erro);
    setArquivo(erro ? null : f);
    if (erro && input.current) input.current.value = '';
  }

  async function baixarModelo() {
    setBaixando(true);
    try { await planilhaApi.baixarModelo(modulo); } catch (e) { setErroArquivo(mensagemErro(e)); } finally { setBaixando(false); }
  }

  async function importar() {
    if (!arquivo) return;
    setEnviando(true); setErroArquivo(null); setResultado(null);
    try {
      const r = await planilhaApi.importar(modulo, arquivo);
      setResultado(r);
      if (r.importadas > 0) onImportado?.(r);
      setArquivo(null);
      if (input.current) input.current.value = '';
    } catch (e) {
      setErroArquivo(mensagemErro(e));
    } finally {
      setEnviando(false);
    }
  }

  const soltar = (e: DragEvent) => { e.preventDefault(); setArrastando(false); void escolher(e.dataTransfer.files[0]); };
  const linhasComErro = resultado ? new Set(resultado.erros.map((x) => x.linha)).size : 0;

  return (
    <Modal titulo={modelo.titulo} aberto={aberto} onFechar={fechar} largo
      rodape={<>
        <button className="btn" onClick={fechar} disabled={enviando}>Fechar</button>
        <button className="btn btn--primario" onClick={importar} disabled={!arquivo || enviando}>
          <Upload size={16} /> {enviando ? 'Importando…' : 'Importar'}
        </button>
      </>}>
      <div className="importacao">
        <section className="importacao__passo">
          <h3><span>1</span> Baixe o modelo e preencha a partir da linha 2</h3>
          <button type="button" className="btn btn--link" onClick={baixarModelo} disabled={baixando}>
            <Download size={16} /> {baixando ? 'Gerando…' : 'Baixar planilha modelo (.xlsx)'}
          </button>
          <p className="importacao__colunas">
            <strong>Obrigatórias:</strong> {modelo.obrigatorias.join(' · ')}
            <br /><span>Opcionais: {modelo.opcionais.join(' · ')}</span>
          </p>
          <p className="importacao__dica"><Info size={14} /> {modelo.dica}</p>
        </section>

        <section className="importacao__passo">
          <h3><span>2</span> Envie o arquivo preenchido</h3>
          <label className={`importacao__arquivo ${arrastando ? 'arrastando' : ''} ${arquivo ? 'escolhido' : ''}`}
            onDragOver={(e) => { e.preventDefault(); setArrastando(true); }} onDragLeave={() => setArrastando(false)} onDrop={soltar}>
            <input ref={input} type="file" className="sr-only" disabled={enviando}
              accept=".xlsx,.csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,text/csv"
              onChange={(e) => void escolher(e.target.files?.[0])} />
            <FileSpreadsheet size={28} />
            {arquivo ? (
              <span><strong>{arquivo.name}</strong> · {tamanho(arquivo.size)}</span>
            ) : (
              <span><strong>Clique para escolher</strong> ou arraste o arquivo aqui<br />
                <small>.xlsx ou .csv (separado por ;) · até {LIMITE_PLANILHA_MB} MB · até 5.000 linhas</small></span>
            )}
            {arquivo && !enviando && (
              <button type="button" className="btn btn--icone btn--fantasma" aria-label="Remover arquivo"
                onClick={(e) => { e.preventDefault(); limpar(); }}><X size={16} /></button>
            )}
          </label>
          {erroArquivo && (
            <div className="importacao__falha" role="alert"><AlertTriangle size={16} /> <span>{erroArquivo}</span></div>
          )}
        </section>

        {resultado && (
          <section className="importacao__resultado" aria-live="polite">
            <div className="importacao__totais">
              <div className={`importacao__total ${resultado.importadas ? 'ok' : ''}`}>
                <CheckCircle2 size={20} />
                <div><strong>{numero(resultado.importadas)}</strong> de {numero(resultado.totalLinhas)} linha(s) importada(s)
                  {resultado.importadas > 0 && modulo !== 'entradas' && (
                    <small>{numero(resultado.criadas)} nova(s) · {numero(resultado.atualizadas)} atualizada(s)</small>)}</div>
              </div>
              <div className={`importacao__total ${linhasComErro ? 'erro' : ''}`}>
                <AlertTriangle size={20} />
                <div><strong>{numero(linhasComErro)}</strong> linha(s) com erro{linhasComErro ? ' — não gravadas' : ''}</div>
              </div>
            </div>
            {resultado.avisos.map((a) => <p key={a} className="importacao__dica"><Info size={14} /> {a}</p>)}
            {resultado.erros.length > 0 && (
              <>
                <div className="importacao__erros-cab">
                  <strong>Corrija estas linhas e envie o arquivo de novo (as já importadas não precisam voltar):</strong>
                  <button type="button" className="btn" onClick={() => exportarXlsx(`erros-importacao-${modulo}`,
                    resultado.erros.map((x) => ({ Linha: x.linha, Erro: x.mensagem })), { aba: 'Erros' })}>
                    <Download size={14} /> Baixar erros
                  </button>
                </div>
                <ul className="importacao__erros">
                  {resultado.erros.map((x, i) => <li key={i}><strong>Linha {x.linha}:</strong> {x.mensagem}</li>)}
                </ul>
              </>
            )}
          </section>
        )}
      </div>
    </Modal>
  );
}
