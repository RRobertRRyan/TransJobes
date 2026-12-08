import { createRoot } from 'react-dom/client';
import logo from '@/assets/logo-transjobes.jpg';
import { TIPO_REQ_LABEL, type Requisicao } from '@/types/requisicao';
import { moeda } from '@/utils/format';

const dataHora = (iso: string | null) => (iso ? new Date(iso).toLocaleString('pt-BR', { dateStyle: 'short', timeStyle: 'short' }) : '—');
const doisDigitos = (v: number) => String(v).padStart(2, '0');

/** Código curto que amarra o papel ao registro (requisição + instante da retirada). */
export function codigoVerificacao(r: Requisicao) {
  const d = r.retiradoEm ? new Date(r.retiradoEm) : new Date(r.criadoEm);
  return `REQ${r.id}-${r.osNumero != null ? `OS${r.osNumero}` : 'EQ'}-${d.getFullYear()}${doisDigitos(d.getMonth() + 1)}${doisDigitos(d.getDate())}`
    + `${doisDigitos(d.getHours())}${doisDigitos(d.getMinutes())}`;
}

/** Folha A4 do comprovante (só aparece na impressão / PDF). */
export function FolhaComprovante({ r, reimpressao }: { r: Requisicao; reimpressao: boolean }) {
  const unidades = r.itens.reduce((s, i) => s + i.quantidade, 0);
  const total = r.valorTotal ?? r.itens.reduce((s, i) => s + (i.valorTotal ?? 0), 0);
  const temOs = r.osNumero != null;
  const facial = r.metodoValidacao === 'FACIAL';
  return (
    <article className="comprovante">
      <header className="comprovante__cab">
        <img src={logo} alt="Transjobes" className="comprovante__logo" />
        <div className="comprovante__titulo">
          <h1>Comprovante de retirada de materiais</h1>
          <div>Requisição <strong>#{r.id}</strong> · {temOs ? <>OS <strong>{r.osNumero}</strong></> : <strong>{r.setor}</strong>}</div>
          <div className="comprovante__via">{reimpressao ? `Reimpressão em ${dataHora(new Date().toISOString())}` : 'Via original'}</div>
        </div>
      </header>

      <section className="comprovante__grade">
        {temOs ? (
          <div className="comprovante__bloco">
            <h2>Ordem de serviço</h2>
            <dl>
              <dt>OS nº</dt><dd>{r.osNumero}</dd>
              <dt>Equipamento</dt><dd>{r.equipamento}</dd>
              <dt>Serviço</dt><dd>{r.osDescricao}</dd>
              <dt>Requisitado por</dt><dd>{r.criadoPor ?? '—'} em {dataHora(r.criadoEm)}</dd>
            </dl>
          </div>
        ) : (
          <div className="comprovante__bloco">
            <h2>Solicitação da equipe</h2>
            <dl>
              <dt>Equipe</dt><dd>{r.setor}</dd>
              <dt>Tipo</dt><dd>{TIPO_REQ_LABEL[r.tipo]}</dd>
              <dt>Solicitado por</dt><dd>{r.criadoPor ?? '—'} em {dataHora(r.criadoEm)}</dd>
              <dt>Aprovado por</dt><dd>{r.analisadoPor ?? '—'}</dd>
            </dl>
          </div>
        )}
        <div className="comprovante__bloco">
          <h2>Retirada</h2>
          <dl>
            <dt>Colaborador</dt><dd><strong>{r.retiradoPorNome}</strong>{r.retiradoPorMatricula ? ` · mat. ${r.retiradoPorMatricula}` : ''}</dd>
            <dt>Data e hora</dt><dd>{dataHora(r.retiradoEm)}</dd>
            <dt>Validação</dt>
            <dd>{facial ? `Biometria facial · score ${Number(r.scoreBiometrico ?? 0).toFixed(2).replace('.', ',')}` : 'Contingência (PIN + supervisor)'}</dd>
            <dt>Atendido por</dt><dd>{r.atendidoPor ?? '—'}</dd>
            {!facial && <><dt>Autorizado por</dt><dd>{r.autorizadoPor ?? '—'}</dd></>}
          </dl>
        </div>
      </section>

      {!facial && r.justificativa && (
        <p className="comprovante__nota"><strong>Justificativa da contingência:</strong> {r.justificativa}</p>
      )}

      <table className="comprovante__tabela">
        <thead>
          <tr><th>#</th><th>Código</th><th>Descrição</th><th>CA</th><th className="num">Qtd</th><th className="num">Valor unit.</th><th className="num">Total</th></tr>
        </thead>
        <tbody>
          {r.itens.map((i, n) => (
            <tr key={i.id}>
              <td>{n + 1}</td><td>{i.epiCodigo}</td><td>{i.epiDescricao}</td><td>{i.epiCa ?? '—'}</td>
              <td className="num">{i.quantidade}</td><td className="num">{moeda(i.valorUnitario)}</td><td className="num">{moeda(i.valorTotal)}</td>
            </tr>
          ))}
        </tbody>
        <tfoot>
          <tr><td colSpan={4}>{r.itens.length} {r.itens.length === 1 ? 'item' : 'itens'}</td><td className="num">{unidades}</td>
            <td className="num">Total</td><td className="num"><strong>{moeda(total)}</strong></td></tr>
        </tfoot>
      </table>

      {r.observacoes && <p className="comprovante__nota"><strong>Observações:</strong> {r.observacoes}</p>}

      <p className="comprovante__declaracao">
        Declaro que recebi do almoxarifado os materiais acima relacionados, em perfeitas condições, para uso exclusivo
        {temOs ? <>no serviço da OS nº {r.osNumero}. O valor de {moeda(total)} foi lançado no custo de peças da OS e baixado do estoque.</>
          : <>no trabalho da {r.setor}{r.tipo === 'TROCA' ? ', em substituição ao EPI desgastado/danificado' : ''}. Valor de {moeda(total)} baixado do estoque.</>}
      </p>

      <div className="comprovante__assinaturas">
        <div><span />{r.retiradoPorNome}<small>Colaborador{r.retiradoPorMatricula ? ` · mat. ${r.retiradoPorMatricula}` : ''}</small></div>
        <div><span />{r.atendidoPor ?? 'Almoxarifado'}<small>Almoxarifado</small></div>
      </div>

      <footer className="comprovante__rodape">
        <span>ERP Transjobes · EPI e Frota</span>
        <span>Código de verificação: <strong>{codigoVerificacao(r)}</strong></span>
      </footer>
    </article>
  );
}

/**
 * Imprime (ou salva em PDF pelo diálogo do navegador) o comprovante de uma requisição RETIRADA.
 * Pode ser chamado quantas vezes for preciso: a folha é montada sob demanda a partir do registro.
 */
let limparAnterior: (() => void) | null = null;

export async function imprimirComprovante(r: Requisicao, reimpressao = true) {
  if (r.status !== 'RETIRADO') return;
  limparAnterior?.(); // uma folha por vez, mesmo que o navegador não tenha disparado "afterprint"
  const host = document.createElement('div');
  host.className = 'folha-impressao';
  document.body.appendChild(host);
  document.body.classList.add('imprimindo');
  const raiz = createRoot(host);
  raiz.render(<FolhaComprovante r={r} reimpressao={reimpressao} />);

  // espera o React desenhar e o logo carregar antes de abrir o diálogo
  await new Promise((ok) => requestAnimationFrame(() => requestAnimationFrame(ok)));
  await Promise.all([...host.querySelectorAll('img')].map((img) => img.decode().catch(() => undefined)));

  const tituloAnterior = document.title;
  document.title = `comprovante-retirada-req${r.id}${r.osNumero != null ? `-os${r.osNumero}` : ''}`; // nome sugerido do PDF
  const limpar = () => {
    if (limparAnterior === limpar) limparAnterior = null;
    if (!host.isConnected) return;
    window.removeEventListener('afterprint', limpar);
    document.title = tituloAnterior;
    document.body.classList.remove('imprimindo');
    raiz.unmount();
    host.remove();
  };
  limparAnterior = limpar;
  window.addEventListener('afterprint', limpar);
  window.print();
  // navegadores que não disparam afterprint (alguns móveis): limpa depois
  setTimeout(() => { if (host.isConnected) limpar(); }, 60_000);
}
