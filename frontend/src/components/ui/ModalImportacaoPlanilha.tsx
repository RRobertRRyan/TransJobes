import { useEffect, useRef, useState, type DragEvent } from 'react';
import type { AxiosError } from 'axios';
import {
  AlertTriangle, CheckCircle2, ChevronDown, Download, FileSpreadsheet, Info, Loader2, RefreshCw, Upload, X,
} from 'lucide-react';
import { Modal } from '@/components/ui/Modal';
import { planilhaApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { exportarXlsx } from '@/utils/xlsx';
import { numero } from '@/utils/format';
import {
  EXTENSOES_PLANILHA, LIMITE_PLANILHA_MB, MODELOS_PLANILHA, type ErroLinha, type ModuloImportacao,
  type ResultadoImportacao, type ResultadoValidacao,
} from '@/types/planilha';

interface Props {
  modulo: ModuloImportacao;
  aberto: boolean;
  onFechar: () => void;
  /** Chamado quando ao menos uma linha foi gravada (para recarregar a lista da página). */
  onImportado?: (r: ResultadoImportacao) => void;
}

const LIMITE_LINHAS = 5000;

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
const plural = (n: number, [um, varios]: [string, string]) => `${numero(n)} ${n === 1 ? um : varios}`;

/** Estado da conferência do arquivo escolhido (feita no servidor, sem gravar nada). */
type Conferencia =
  | { estado: 'conferindo' }
  | { estado: 'ok'; r: ResultadoValidacao }
  /** problema no arquivo todo (coluna faltando, vazio, acima do limite): bloqueia a importação */
  | { estado: 'recusado'; mensagem: string; faltando: string[] }
  /** a conferência não respondeu: a importação continua possível (o servidor confere de novo) */
  | { estado: 'indisponivel'; mensagem: string };

function ListaErros({ erros, modulo }: { erros: ErroLinha[]; modulo: ModuloImportacao }) {
  const [aberta, setAberta] = useState(erros.length <= 5);
  const linhas = new Set(erros.map((x) => x.linha)).size;
  return (
    <div className="importacao__erros-bloco">
      <div className="importacao__erros-cab">
        <button type="button" className="btn btn--fantasma importacao__alternar" aria-expanded={aberta} onClick={() => setAberta(!aberta)}>
          <ChevronDown size={15} className={aberta ? 'girado' : ''} /> {plural(linhas, ['linha', 'linhas'])} com erro
        </button>
        <button type="button" className="btn" onClick={() => exportarXlsx(`erros-importacao-${modulo}`,
          erros.map((x) => ({ Linha: x.linha, Erro: x.mensagem })), { aba: 'Erros' })}>
          <Download size={14} /> Baixar erros
        </button>
      </div>
      {aberta && (
        <ul className="importacao__erros">
          {erros.map((x, i) => <li key={i}><strong>Linha {x.linha}:</strong> {x.mensagem}</li>)}
        </ul>
      )}
    </div>
  );
}

export default function ModalImportacaoPlanilha({ modulo, aberto, onFechar, onImportado }: Props) {
  const modelo = MODELOS_PLANILHA[modulo];
  const input = useRef<HTMLInputElement>(null);
  const conferenciaAtual = useRef<AbortController | null>(null);
  const [arquivo, setArquivo] = useState<File | null>(null);
  const [erroArquivo, setErroArquivo] = useState<string | null>(null);
  const [conferencia, setConferencia] = useState<Conferencia | null>(null);
  const [enviando, setEnviando] = useState(false);
  const [baixando, setBaixando] = useState(false);
  const [resultado, setResultado] = useState<ResultadoImportacao | null>(null);
  const [arrastando, setArrastando] = useState(false);

  useEffect(() => () => conferenciaAtual.current?.abort(), []);

  const limpar = () => {
    conferenciaAtual.current?.abort();
    setArquivo(null); setErroArquivo(null); setConferencia(null); setResultado(null);
    if (input.current) input.current.value = '';
  };
  const fechar = () => { if (!enviando) { limpar(); onFechar(); } };

  async function escolher(f: File | undefined) {
    if (!f || enviando) return;
    conferenciaAtual.current?.abort();
    setResultado(null); setConferencia(null);
    const erro = await validarArquivo(f);
    setErroArquivo(erro);
    if (input.current) input.current.value = '';
    if (erro) { setArquivo(null); return; }
    setArquivo(f);
    void conferir(f);
  }

  async function conferir(f: File) {
    const ctrl = new AbortController();
    conferenciaAtual.current = ctrl;
    setConferencia({ estado: 'conferindo' });
    try {
      const r = await planilhaApi.validar(modulo, f, ctrl.signal);
      if (!ctrl.signal.aborted) setConferencia({ estado: 'ok', r });
    } catch (e) {
      if (ctrl.signal.aborted) return;
      const resp = (e as AxiosError<{ mensagem?: string; campos?: Record<string, string> }>).response;
      if (resp?.status === 422 || resp?.status === 400) {
        const faltando = resp.data?.campos?.colunasFaltando?.split('|') ?? [];
        setConferencia({ estado: 'recusado', mensagem: resp.data?.mensagem ?? mensagemErro(e), faltando });
      } else {
        setConferencia({ estado: 'indisponivel', mensagem: mensagemErro(e) });
      }
    }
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
      setArquivo(null); setConferencia(null);
    } catch (e) {
      setErroArquivo(mensagemErro(e));
    } finally {
      setEnviando(false);
    }
  }

  const soltar = (e: DragEvent) => { e.preventDefault(); setArrastando(false); void escolher(e.dataTransfer.files[0]); };
  const faltando = conferencia?.estado === 'recusado' ? conferencia.faltando : [];
  const podeImportar = !!arquivo && !enviando && conferencia?.estado !== 'conferindo' && conferencia?.estado !== 'recusado'
    && !(conferencia?.estado === 'ok' && conferencia.r.validas === 0);
  const validas = conferencia?.estado === 'ok' ? conferencia.r.validas : null;
  const linhasComErro = resultado ? new Set(resultado.erros.map((x) => x.linha)).size : 0;

  const seletor = (
    <input ref={input} type="file" className="sr-only" disabled={enviando}
      accept=".xlsx,.csv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,text/csv"
      onChange={(e) => void escolher(e.target.files?.[0])} />
  );

  return (
    <Modal titulo={modelo.titulo} aberto={aberto} onFechar={fechar} largo
      rodape={<>
        <button className="btn" onClick={fechar} disabled={enviando}>Fechar</button>
        {!resultado && (
          <button className="btn btn--primario" onClick={importar} disabled={!podeImportar}>
            {enviando ? <Loader2 size={16} className="girando" /> : <Upload size={16} />}
            {enviando ? 'Importando…' : validas != null && validas > 0 ? `Importar ${plural(validas, ['linha', 'linhas'])}` : 'Importar'}
          </button>
        )}
      </>}>
      <div className="importacao">
        {/* ---------------- modelo, colunas e regras */}
        <section className="importacao__modelo">
          <div className="importacao__modelo-cab">
            <div>
              <h3>Planilha modelo</h3>
              <p>Baixe, preencha a partir da linha 2 e envie abaixo.</p>
            </div>
            <button type="button" className="btn btn--contorno" onClick={baixarModelo} disabled={baixando}>
              <Download size={16} /> {baixando ? 'Gerando…' : 'Baixar planilha modelo (.xlsx)'}
            </button>
          </div>

          <div className="importacao__colunas">
            <span className="importacao__rotulo">Obrigatórias</span>
            <div className="importacao__etiquetas">
              {modelo.obrigatorias.map((c) => (
                <span key={c} className={`etiqueta etiqueta--obrigatoria ${faltando.includes(c) ? 'etiqueta--faltando' : ''}`}>
                  {faltando.includes(c) && <AlertTriangle size={12} />}{c}
                </span>
              ))}
            </div>
            <span className="importacao__rotulo">Opcionais</span>
            <div className="importacao__etiquetas">
              {modelo.opcionais.map((c) => <span key={c} className="etiqueta">{c}</span>)}
            </div>
          </div>

          <ul className="importacao__regras">
            {modelo.regras.map((r, i) => (
              <li key={r}>{i === 0 ? <RefreshCw size={15} /> : <Info size={15} />}<span>{r}</span></li>
            ))}
          </ul>

          <p className="importacao__limites">
            <span>.xlsx ou .csv (separado por ;)</span><span>até {LIMITE_PLANILHA_MB} MB</span>
            <span>até {numero(LIMITE_LINHAS)} linhas</span><span>cabeçalho na linha 1</span>
          </p>
        </section>

        {/* ---------------- arquivo */}
        {!resultado && (
          <section className="importacao__envio">
            {!arquivo ? (
              <label className={`importacao__arquivo importacao__arquivo--grande ${arrastando ? 'arrastando' : ''}`}
                onDragOver={(e) => { e.preventDefault(); setArrastando(true); }} onDragLeave={() => setArrastando(false)} onDrop={soltar}>
                {seletor}
                <FileSpreadsheet size={30} />
                <span><strong>Clique para escolher</strong> ou arraste o arquivo aqui</span>
                <small>O arquivo é conferido antes de importar. Nada é gravado até você clicar em Importar.</small>
              </label>
            ) : (
              <div className={`importacao__escolhido ${arrastando ? 'arrastando' : ''}`}
                onDragOver={(e) => { e.preventDefault(); setArrastando(true); }} onDragLeave={() => setArrastando(false)} onDrop={soltar}>
                <FileSpreadsheet size={26} />
                <div className="importacao__escolhido-info">
                  <strong>{arquivo.name}</strong>
                  <span>
                    {tamanho(arquivo.size)}
                    {conferencia?.estado === 'ok' && <> · {plural(conferencia.r.totalLinhas, ['linha', 'linhas'])} de dados</>}
                  </span>
                </div>
                {!enviando && (
                  <>
                    <label className="btn">
                      {seletor}<RefreshCw size={14} /> Substituir
                    </label>
                    <button type="button" className="btn btn--icone btn--fantasma" aria-label="Remover arquivo" onClick={limpar}>
                      <X size={16} />
                    </button>
                  </>
                )}
              </div>
            )}

            {erroArquivo && (
              <div className="importacao__falha" role="alert"><AlertTriangle size={16} /> <span>{erroArquivo}</span></div>
            )}

            {conferencia?.estado === 'conferindo' && (
              <p className="importacao__conferindo" aria-live="polite"><Loader2 size={15} className="girando" /> Conferindo o arquivo…</p>
            )}
            {conferencia?.estado === 'recusado' && (
              <div className="importacao__falha" role="alert">
                <AlertTriangle size={16} />
                <span>
                  {faltando.length
                    ? <>Faltam colunas obrigatórias: <strong>{faltando.join(', ')}</strong>. Confira o cabeçalho (linha 1) ou use a planilha modelo.</>
                    : conferencia.mensagem}
                </span>
              </div>
            )}
            {conferencia?.estado === 'indisponivel' && (
              <p className="aviso-texto">Não foi possível conferir o arquivo agora ({conferencia.mensagem}). Você ainda pode importar: o servidor confere tudo na importação.</p>
            )}
            {conferencia?.estado === 'ok' && (
              <div className="importacao__previa" aria-live="polite">
                <div className={`importacao__previa-cab ${conferencia.r.validas ? 'ok' : 'erro'}`}>
                  {conferencia.r.validas ? <CheckCircle2 size={18} /> : <AlertTriangle size={18} />}
                  <span>
                    {conferencia.r.validas
                      ? <><strong>Pronto para importar:</strong> {plural(conferencia.r.validas, ['linha válida', 'linhas válidas'])}
                        {conferencia.r.erros.length > 0 && ' (as linhas com erro ficam de fora)'}.</>
                      : <><strong>Nenhuma linha pode ser importada.</strong> Corrija os erros abaixo e envie o arquivo de novo.</>}
                  </span>
                </div>
                <div className="importacao__totais importacao__totais--numeros">
                  <div className="importacao__total"><strong>{numero(conferencia.r.novas)}</strong>
                    <span>{conferencia.r.novas === 1 ? 'novo' : 'novos'}</span></div>
                  {modulo !== 'entradas' && (
                    <div className="importacao__total"><strong>{numero(conferencia.r.atualizacoes)}</strong>
                      <span>{conferencia.r.atualizacoes === 1 ? 'atualizado' : 'atualizados'}</span></div>
                  )}
                  <div className={`importacao__total ${conferencia.r.erros.length ? 'erro' : ''}`}>
                    <strong>{numero(new Set(conferencia.r.erros.map((x) => x.linha)).size)}</strong><span>com erro</span></div>
                </div>
                {conferencia.r.avisos.map((a) => <p key={a} className="importacao__aviso"><Info size={14} /> {a}</p>)}
                {conferencia.r.erros.length > 0 && <ListaErros erros={conferencia.r.erros} modulo={modulo} />}
              </div>
            )}
          </section>
        )}

        {/* ---------------- resumo depois da importação */}
        {resultado && (
          <section className="importacao__resultado" aria-live="polite">
            <div className={`importacao__previa-cab ${resultado.importadas ? 'ok' : 'erro'}`}>
              {resultado.importadas ? <CheckCircle2 size={18} /> : <AlertTriangle size={18} />}
              <span><strong>Importação concluída:</strong> {numero(resultado.importadas)} de {plural(resultado.totalLinhas, ['linha gravada', 'linhas gravadas'])}.</span>
            </div>
            <div className="importacao__totais importacao__totais--numeros">
              <div className={`importacao__total ${resultado.criadas ? 'ok' : ''}`}><strong>{numero(resultado.criadas)}</strong>
                <span>{modulo === 'entradas' ? (resultado.criadas === 1 ? 'entrada lançada' : 'entradas lançadas')
                  : resultado.criadas === 1 ? `${modelo.registro[0]} criado` : `${modelo.registro[1]} criados`}</span></div>
              {modulo !== 'entradas' && (
                <div className={`importacao__total ${resultado.atualizadas ? 'ok' : ''}`}><strong>{numero(resultado.atualizadas)}</strong>
                  <span>{resultado.atualizadas === 1 ? 'atualizado' : 'atualizados'}</span></div>
              )}
              <div className={`importacao__total ${linhasComErro ? 'erro' : ''}`}><strong>{numero(linhasComErro)}</strong>
                <span>com erro (não gravadas)</span></div>
            </div>
            {resultado.avisos.map((a) => <p key={a} className="importacao__aviso"><Info size={14} /> {a}</p>)}
            {resultado.erros.length > 0 && (
              <>
                <p className="importacao__dica">Corrija só as linhas com erro e envie o arquivo de novo: as já importadas não precisam voltar.</p>
                <ListaErros erros={resultado.erros} modulo={modulo} />
              </>
            )}
            <button type="button" className="btn btn--contorno importacao__outro" onClick={limpar}>
              <Upload size={15} /> Importar outro arquivo
            </button>
          </section>
        )}
      </div>
    </Modal>
  );
}
