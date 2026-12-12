import { useEffect, useRef, useState, type DragEvent } from 'react';
import type { AxiosError } from 'axios';
import {
  AlertTriangle, ArrowRight, CheckCircle2, ChevronDown, Download, FileSpreadsheet, Info, Layers, Loader2, RefreshCw,
  Upload, X,
} from 'lucide-react';
import { Modal } from '@/components/ui/Modal';
import { planilhaApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { exportarXlsx } from '@/utils/xlsx';
import { numero } from '@/utils/format';
import {
  DESTINOS_IMPORTACAO, EXTENSOES_PLANILHA, LIMITE_PLANILHA_MB, MODELOS_PLANILHA, type AbaRoteada, type AnaliseMultipla,
  type DestinoImportacao, type ErroLinha, type ModuloImportacao, type ResultadoImportacao, type ResumoDestino,
} from '@/types/planilha';

interface Props {
  modulo: ModuloImportacao;
  aberto: boolean;
  onFechar: () => void;
  /** Chamado quando ao menos um registro foi gravado (para recarregar a lista da página). */
  onImportado?: (r: ResultadoImportacao) => void;
}

const LIMITE_LINHAS = 20000;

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
const tituloDestino = (d: DestinoImportacao) => DESTINOS_IMPORTACAO.find((x) => x.destino === d)?.titulo ?? d;
const nomesDestinos = (l: DestinoImportacao[]) => l.map(tituloDestino).join(' + ');
const gravaveis = (d: ResumoDestino) => d.novos + d.atualizados + d.complementados;
const linhasComErro = (erros: ErroLinha[]) => new Set(erros.map((x) => `${x.aba ?? ''}|${x.linha}`)).size;

/** Opções do destino de uma aba: automático, um destino, estoque + entradas, ignorar. */
const OPCOES_ROTA: { valor: string; rotulo: string; destinos: DestinoImportacao[] }[] = [
  ...DESTINOS_IMPORTACAO.map((d) => ({ valor: d.destino, rotulo: d.titulo, destinos: [d.destino] })),
  { valor: 'estoque+entradas', rotulo: 'Estoque + Entradas', destinos: ['estoque', 'entradas'] },
  { valor: 'ignorar', rotulo: 'Ignorar esta aba', destinos: [] },
];

/** Estado da conferência do arquivo escolhido (feita no servidor, sem gravar nada). */
type Conferencia =
  | { estado: 'conferindo' }
  | { estado: 'ok'; a: AnaliseMultipla }
  /** problema no arquivo todo (nenhuma aba reconhecida, vazio, acima do limite): bloqueia a importação */
  | { estado: 'recusado'; mensagem: string }
  /** a conferência não respondeu: a importação continua possível (o servidor confere de novo) */
  | { estado: 'indisponivel'; mensagem: string };

function ListaErros({ erros, modulo }: { erros: ErroLinha[]; modulo: string }) {
  const [aberta, setAberta] = useState(erros.length <= 5);
  return (
    <div className="importacao__erros-bloco">
      <div className="importacao__erros-cab">
        <button type="button" className="btn btn--fantasma importacao__alternar" aria-expanded={aberta} onClick={() => setAberta(!aberta)}>
          <ChevronDown size={15} className={aberta ? 'girado' : ''} /> {plural(linhasComErro(erros), ['linha', 'linhas'])} com erro
        </button>
        <button type="button" className="btn" onClick={() => exportarXlsx(`erros-importacao-${modulo}`,
          erros.map((x) => ({ Aba: x.aba ?? '', Linha: x.linha, Erro: x.mensagem })), { aba: 'Erros' })}>
          <Download size={14} /> Baixar erros
        </button>
      </div>
      {aberta && (
        <ul className="importacao__erros">
          {erros.map((x, i) => (
            <li key={i}><strong>{x.aba ? `${x.aba}, linha ${x.linha}` : `Linha ${x.linha}`}:</strong> {x.mensagem}</li>
          ))}
        </ul>
      )}
    </div>
  );
}

/** Abas do arquivo: para onde vai cada uma (com troca manual) e as que ficaram de fora. */
function PainelAbas({ abas, rotas, desabilitado, onRota }: {
  abas: AbaRoteada[]; rotas: Record<string, DestinoImportacao[]>; desabilitado: boolean;
  onRota: (aba: AbaRoteada, destinos: DestinoImportacao[] | null) => void;
}) {
  const usadas = abas.filter((a) => a.detectados.length > 0 || a.nome in rotas);
  const foraDe = abas.filter((a) => !usadas.includes(a));
  const valorDe = (a: AbaRoteada) => {
    if (!(a.nome in rotas)) return '';
    const r = rotas[a.nome];
    return OPCOES_ROTA.find((o) => o.destinos.join('+') === r.join('+'))?.valor ?? '';
  };
  return (
    <div className="importacao__abas">
      <h4><Layers size={15} /> Abas da planilha</h4>
      {usadas.length > 0 && (
        <ul className="importacao__abas-lista">
          {usadas.map((a) => (
            <li key={a.nome} className={a.destinos.length ? '' : 'ignorada'}>
              <div className="importacao__aba-info">
                <strong>{a.nome}</strong>
                <span>
                  {a.linhaCabecalho != null ? `cabeçalho na linha ${a.linhaCabecalho} · ` : ''}{plural(a.linhas, ['linha', 'linhas'])}
                  {a.colunas.length > 0 && <> · {a.colunas.slice(0, 5).join(', ')}{a.colunas.length > 5 ? '…' : ''}</>}
                </span>
              </div>
              <ArrowRight size={15} className="importacao__aba-seta" aria-hidden />
              <select aria-label={`Destino da aba ${a.nome}`} value={valorDe(a)} disabled={desabilitado}
                onChange={(e) => {
                  const v = e.target.value;
                  onRota(a, v === '' ? null : OPCOES_ROTA.find((o) => o.valor === v)!.destinos);
                }}>
                <option value="">Automático{a.detectados.length ? ` (${nomesDestinos(a.detectados)})` : ''}</option>
                {OPCOES_ROTA.map((o) => <option key={o.valor} value={o.valor}>{o.rotulo}</option>)}
              </select>
            </li>
          ))}
        </ul>
      )}
      {foraDe.length > 0 && (
        <p className="importacao__abas-fora">
          Fora da importação: {foraDe.map((a) => `${a.nome}${a.motivo ? ` (${a.motivo})` : ''}`).join(' · ')}
        </p>
      )}
    </div>
  );
}

/** Um destino: o que vai (ou foi) para ele, com a caixa para marcar/desmarcar na prévia. */
function CartaoDestino({ d, gravado, desabilitado, onMarcar }: {
  d: ResumoDestino; gravado: boolean; desabilitado: boolean; onMarcar?: (marcado: boolean) => void;
}) {
  const nums: [number, [string, string], string?][] = [
    [d.novos, gravado ? ['criado', 'criados'] : ['novo', 'novos'], 'ok'],
    [d.complementados, gravado ? ['complementado', 'complementados'] : ['a completar', 'a completar']],
  ];
  if (d.atualizados > 0) nums.push([d.atualizados, gravado ? ['atualizado', 'atualizados'] : ['a atualizar', 'a atualizar']]);
  nums.push([d.consolidados, ['repetida consolidada', 'repetidas consolidadas']]);
  if (d.destino === 'entradas' || d.ignoradas > 0) nums.push([d.ignoradas, ['ignorada', 'ignoradas']]);
  nums.push([linhasComErro(d.erros), ['com erro', 'com erro'], 'erro']);
  const enviado = !gravado || d.selecionado;
  return (
    <section className={`destino ${d.selecionado ? 'destino--marcado' : 'destino--desmarcado'}`} aria-label={`Destino ${d.titulo}`}>
      <header className="destino__cab">
        {gravado ? (
          <strong>{d.titulo}</strong>
        ) : (
          <label className="destino__marcar">
            <input type="checkbox" checked={d.selecionado} disabled={desabilitado} onChange={(e) => onMarcar?.(e.target.checked)} />
            <strong>{d.titulo}</strong>
          </label>
        )}
        <span className="destino__abas">{d.abas?.join(', ')} · {plural(d.linhas, ['linha', 'linhas'])}</span>
        {d.destino === 'entradas' && <span className="destino__selo">Altera o saldo</span>}
      </header>
      {gravado && !d.selecionado ? (
        <p className="destino__nota">Não enviado (desmarcado na prévia).</p>
      ) : (
        <>
          {!d.selecionado && d.destino === 'entradas' && (
            <p className="destino__nota">Desmarcado: as quantidades não são lançadas. Marque para somar ao saldo dos itens.</p>
          )}
          <div className={`destino__numeros ${enviado ? '' : 'apagado'}`}>
            {nums.map(([n, rotulo, cls], i) => (
              <div key={i} className={`destino__numero ${n > 0 && cls ? cls : ''}`}>
                <strong>{numero(n)}</strong><span>{n === 1 ? rotulo[0] : rotulo[1]}</span>
              </div>
            ))}
          </div>
          {d.avisos.length > 0 && (
            <ul className="destino__avisos">
              {d.avisos.map((a) => <li key={a}><Info size={13} /> {a}</li>)}
            </ul>
          )}
          {d.erros.length > 0 && <ListaErros erros={d.erros} modulo={d.destino} />}
        </>
      )}
    </section>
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
  const [resultado, setResultado] = useState<AnaliseMultipla | null>(null);
  const [arrastando, setArrastando] = useState(false);
  /** Destinos marcados (null = o padrão do servidor) e destino escolhido para cada aba. */
  const [destinos, setDestinos] = useState<DestinoImportacao[] | null>(null);
  const [rotas, setRotas] = useState<Record<string, DestinoImportacao[]>>({});

  useEffect(() => () => conferenciaAtual.current?.abort(), []);

  const limpar = () => {
    conferenciaAtual.current?.abort();
    setArquivo(null); setErroArquivo(null); setConferencia(null); setResultado(null); setDestinos(null); setRotas({});
    if (input.current) input.current.value = '';
  };
  const fechar = () => { if (!enviando) { limpar(); onFechar(); } };

  async function escolher(f: File | undefined) {
    if (!f || enviando) return;
    conferenciaAtual.current?.abort();
    setResultado(null); setConferencia(null); setDestinos(null); setRotas({});
    const erro = await validarArquivo(f);
    setErroArquivo(erro);
    if (input.current) input.current.value = '';
    if (erro) { setArquivo(null); return; }
    setArquivo(f);
    void conferir(f, null, {});
  }

  async function conferir(f: File, marcados: DestinoImportacao[] | null, porAba: Record<string, DestinoImportacao[]>) {
    conferenciaAtual.current?.abort();
    const ctrl = new AbortController();
    conferenciaAtual.current = ctrl;
    setConferencia({ estado: 'conferindo' });
    try {
      const a = await planilhaApi.analisar(f, { destinos: marcados, rotas: porAba, origem: modulo }, ctrl.signal);
      if (ctrl.signal.aborted) return;
      setConferencia({ estado: 'ok', a });
      // a partir da 1ª prévia, as marcações viajam explícitas (o padrão do servidor só vale na primeira)
      setDestinos(a.destinos.filter((d) => d.selecionado).map((d) => d.destino));
    } catch (e) {
      if (ctrl.signal.aborted) return;
      const resp = (e as AxiosError<{ mensagem?: string }>).response;
      if (resp?.status === 422 || resp?.status === 400) {
        setConferencia({ estado: 'recusado', mensagem: resp.data?.mensagem ?? mensagemErro(e) });
      } else {
        setConferencia({ estado: 'indisponivel', mensagem: mensagemErro(e) });
      }
    }
  }

  const marcar = (d: DestinoImportacao, marcado: boolean) => {
    if (!arquivo) return;
    const atual = destinos ?? [];
    const novos = marcado ? [...atual.filter((x) => x !== d), d] : atual.filter((x) => x !== d);
    setDestinos(novos);
    void conferir(arquivo, novos, rotas);
  };

  const trocarRota = (aba: AbaRoteada, para: DestinoImportacao[] | null) => {
    if (!arquivo) return;
    const novas = { ...rotas };
    if (para == null) delete novas[aba.nome]; else novas[aba.nome] = para;
    setRotas(novas);
    // destinos que a troca trouxer (ou que voltarem com o "Automático") entram marcados, menos Entradas (mexe no saldo)
    const atual = destinos ?? [];
    const marcados = [...atual, ...(para ?? aba.detectados).filter((d) => d !== 'entradas' && !atual.includes(d))];
    setDestinos(marcados);
    void conferir(arquivo, marcados, novas);
  };

  async function baixarModelo() {
    setBaixando(true);
    try { await planilhaApi.baixarModelo(modulo); } catch (e) { setErroArquivo(mensagemErro(e)); } finally { setBaixando(false); }
  }

  async function importar() {
    if (!arquivo) return;
    setEnviando(true); setErroArquivo(null); setResultado(null);
    try {
      const r = await planilhaApi.importarVarios(arquivo, { destinos, rotas, origem: modulo });
      setResultado(r);
      const total = r.destinos.filter((d) => d.selecionado).reduce((s, d) => s + gravaveis(d), 0);
      const daTela = r.destinos.find((d) => d.destino === modulo);
      if (total > 0) {
        onImportado?.({
          modulo, totalLinhas: daTela?.linhas ?? 0, importadas: total, criadas: daTela?.novos ?? 0,
          atualizadas: daTela?.atualizados ?? 0, erros: [], avisos: [],
        });
      }
      setArquivo(null); setConferencia(null);
    } catch (e) {
      setErroArquivo(mensagemErro(e));
    } finally {
      setEnviando(false);
    }
  }

  const soltar = (e: DragEvent) => { e.preventDefault(); setArrastando(false); void escolher(e.dataTransfer.files[0]); };
  const analise = conferencia?.estado === 'ok' ? conferencia.a : null;
  const aGravar = analise ? analise.destinos.filter((d) => d.selecionado).reduce((s, d) => s + gravaveis(d), 0) : null;
  const podeImportar = !!arquivo && !enviando && conferencia?.estado !== 'conferindo' && conferencia?.estado !== 'recusado'
    && !(analise && aGravar === 0);
  const totalGravado = resultado ? resultado.destinos.filter((d) => d.selecionado).reduce((s, d) => s + gravaveis(d), 0) : 0;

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
            {enviando ? 'Importando…' : aGravar ? `Importar ${plural(aGravar, ['registro', 'registros'])}` : 'Importar'}
          </button>
        )}
      </>}>
      <div className="importacao">
        {/* ---------------- modelo, colunas e regras */}
        <section className="importacao__modelo">
          <div className="importacao__modelo-cab">
            <div>
              <h3>Planilha modelo</h3>
              <p>Use a planilha modelo ou envie a sua planilha de controle: as colunas são reconhecidas pelo nome.</p>
            </div>
            <button type="button" className="btn btn--contorno" onClick={baixarModelo} disabled={baixando}>
              <Download size={16} /> {baixando ? 'Gerando…' : 'Baixar planilha modelo (.xlsx)'}
            </button>
          </div>

          <p className="importacao__varios">
            <Layers size={15} />
            <span>A planilha pode ter várias abas: cada uma vai para o lugar certo pelas colunas —
              <strong> Funcionários</strong>, <strong>Estoque</strong>, <strong>Entradas</strong>, <strong>Veículos</strong>,
              <strong> Ordens de serviço</strong>, <strong>Diário de bordo</strong>, <strong>Revisões</strong> ou
              <strong> Entregas do diário</strong>. Você confere tudo, separado por destino, antes de gravar.</span>
          </p>

          <div className="importacao__colunas">
            <span className="importacao__rotulo">Obrigatórias</span>
            <div className="importacao__etiquetas">
              {modelo.obrigatorias.map((c) => <span key={c} className="etiqueta etiqueta--obrigatoria">{c}</span>)}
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
            <span>até {numero(LIMITE_LINHAS)} linhas por aba</span><span>cabeçalho nas 10 primeiras linhas</span>
          </p>
        </section>

        {/* ---------------- arquivo e prévia por destino */}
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
                    {analise && <> · {plural(analise.abas.filter((a) => a.destinos.length).length, ['aba usada', 'abas usadas'])} de {analise.abas.length}</>}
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
              <div className="importacao__falha" role="alert"><AlertTriangle size={16} /> <span>{conferencia.mensagem}</span></div>
            )}
            {conferencia?.estado === 'indisponivel' && (
              <p className="aviso-texto">Não foi possível conferir o arquivo agora ({conferencia.mensagem}). Você ainda pode importar: o servidor confere tudo na importação.</p>
            )}
            {analise && (
              <div className="importacao__previa" aria-live="polite">
                <div className={`importacao__previa-cab ${aGravar ? 'ok' : 'erro'}`}>
                  {aGravar ? <CheckCircle2 size={18} /> : <AlertTriangle size={18} />}
                  <span>
                    {aGravar
                      ? <><strong>Pronto para importar:</strong> {plural(aGravar, ['registro', 'registros'])} em{' '}
                        {plural(analise.destinos.filter((d) => d.selecionado && gravaveis(d) > 0).length, ['destino', 'destinos'])}.
                        Confira abaixo o que vai para cada lugar.</>
                      : <><strong>Nada a gravar com as escolhas atuais.</strong> Marque um destino ou corrija os erros e envie de novo.</>}
                  </span>
                </div>
                <PainelAbas abas={analise.abas} rotas={rotas} desabilitado={enviando} onRota={trocarRota} />
                <div className="destinos">
                  {analise.destinos.map((d) => (
                    <CartaoDestino key={d.destino} d={d} gravado={false} desabilitado={enviando}
                      onMarcar={(m) => marcar(d.destino, m)} />
                  ))}
                </div>
              </div>
            )}
          </section>
        )}

        {/* ---------------- resumo depois da importação */}
        {resultado && (
          <section className="importacao__resultado" aria-live="polite">
            <div className={`importacao__previa-cab ${totalGravado ? 'ok' : 'erro'}`}>
              {totalGravado ? <CheckCircle2 size={18} /> : <AlertTriangle size={18} />}
              <span><strong>Importação concluída:</strong> {plural(totalGravado, ['registro gravado', 'registros gravados'])}{' '}
                ({resultado.destinos.filter((d) => d.selecionado).map((d) => `${d.titulo}: ${numero(gravaveis(d))}`).join(' · ')}).</span>
            </div>
            <div className="destinos">
              {resultado.destinos.map((d) => <CartaoDestino key={d.destino} d={d} gravado desabilitado />)}
            </div>
            {resultado.destinos.some((d) => d.selecionado && d.erros.length > 0) && (
              <p className="importacao__dica">Corrija só as linhas com erro e envie o arquivo de novo: o que já foi importado não duplica.</p>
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
