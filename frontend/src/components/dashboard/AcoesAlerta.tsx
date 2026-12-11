import { useEffect, useState } from 'react';
import { epiApi, movimentacaoApi } from '@/api/services';
import { mensagemErro } from '@/api/http';
import { Campo, FormModal } from '@/components/ui/Modal';
import { useToast } from '@/components/ui/Toast';
import type { Alerta, Epi } from '@/types';
import { data as dataBr, hojeISO, moeda, numero } from '@/utils/format';

/**
 * Reposição direto do alerta: registra uma ENTRADA (compra) do EPI, como a tela de Entradas.
 * Quantidade sugerida = o que falta para o mínimo. NF/Pedido é obrigatório (regra do backend).
 */
export function ModalRepor({ alerta, onFechar, onSalvo }: { alerta: Alerta | null; onFechar: () => void; onSalvo: () => void }) {
  const avisar = useToast();
  const sugerida = alerta ? Math.max(1, (alerta.minimo ?? 0) - (alerta.saldo ?? 0)) : 1;
  const [form, setForm] = useState({ data: hojeISO(), quantidade: String(sugerida), valorUnitario: '', documento: '', fornecedor: '' });
  const [salvando, setSalvando] = useState(false);
  const [erro, setErro] = useState<string | null>(null);
  useEffect(() => {
    if (!alerta) return;
    setForm({ data: hojeISO(), quantidade: String(sugerida), valorUnitario: '', documento: '', fornecedor: '' });
    setErro(null);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [alerta]);
  if (!alerta || alerta.epiId == null) return null;
  const set = (k: keyof typeof form, v: string) => setForm((f) => ({ ...f, [k]: v }));
  const qtd = Number(form.quantidade);
  const qtdValida = Number.isInteger(qtd) && qtd >= 1 && qtd <= 100000;
  const valor = form.valorUnitario === '' ? null : Number(form.valorUnitario.replace(',', '.'));
  const saldoDepois = (alerta.saldo ?? 0) + (qtdValida ? qtd : 0);

  async function salvar() {
    if (!qtdValida) { setErro('Informe uma quantidade inteira a partir de 1.'); return; }
    if (!form.documento.trim()) { setErro('Informe a nota fiscal ou o pedido.'); return; }
    if (valor != null && (Number.isNaN(valor) || valor < 0)) { setErro('Valor unitário inválido.'); return; }
    if (form.data > hojeISO()) { setErro('A data não pode ser futura.'); return; }
    setSalvando(true); setErro(null);
    try {
      await movimentacaoApi.criar({
        data: form.data, tipo: 'ENTRADA', epiId: alerta!.epiId!, funcionarioId: null, quantidade: qtd, valorUnitario: valor,
        documento: form.documento.trim(), fornecedor: form.fornecedor.trim(), observacoes: 'Reposição registrada pela Visão Geral',
      });
      avisar(`Entrada de ${numero(qtd)} un. registrada · ${alerta!.descricao ?? alerta!.referencia}`);
      onSalvo();
      onFechar();
    } catch (e) {
      setErro(mensagemErro(e));
    } finally {
      setSalvando(false);
    }
  }

  return (
    <FormModal titulo={`Repor · ${alerta.descricao ?? alerta.referencia}`} aberto salvando={salvando} onFechar={onFechar} onSalvar={salvar}>
      <p className="inteiro modal-acao__resumo">
        Saldo atual <strong>{numero(alerta.saldo ?? 0)}</strong> · mínimo <strong>{numero(alerta.minimo ?? 0)}</strong>
        {qtdValida && <> · depois da entrada: <strong>{numero(saldoDepois)}</strong>{saldoDepois >= (alerta.minimo ?? 0) ? ' (acima do mínimo)' : ' (ainda abaixo do mínimo)'}</>}
      </p>
      <Campo label="Quantidade *">
        <input type="number" min={1} step={1} required value={form.quantidade} onChange={(e) => set('quantidade', e.target.value)} autoFocus />
      </Campo>
      <Campo label="Data *">
        <input type="date" required max={hojeISO()} value={form.data} onChange={(e) => set('data', e.target.value)} />
      </Campo>
      <Campo label="Nota fiscal / Pedido *">
        <input required maxLength={40} value={form.documento} onChange={(e) => set('documento', e.target.value)} />
      </Campo>
      <Campo label="Fornecedor">
        <input maxLength={120} value={form.fornecedor} onChange={(e) => set('fornecedor', e.target.value)} />
      </Campo>
      <Campo label="Valor unitário (R$)" inteiro>
        <input type="number" min={0} step="0.01" value={form.valorUnitario} placeholder="Em branco: usa o valor cadastrado do item"
          onChange={(e) => set('valorUnitario', e.target.value)} />
      </Campo>
      {valor != null && qtdValida && !Number.isNaN(valor) && <p className="inteiro modal-acao__resumo">Total da entrada: <strong>{moeda(valor * qtd)}</strong></p>}
      {erro && <div className="alerta alerta--estoque inteiro" role="alert">{erro}</div>}
    </FormModal>
  );
}

/** Atualiza o CA e a validade do EPI do alerta (mantém os demais campos do cadastro). */
export function ModalAtualizarCa({ alerta, onFechar, onSalvo }: { alerta: Alerta | null; onFechar: () => void; onSalvo: () => void }) {
  const avisar = useToast();
  const [epi, setEpi] = useState<Epi | null>(null);
  const [ca, setCa] = useState('');
  const [validade, setValidade] = useState('');
  const [salvando, setSalvando] = useState(false);
  const [erro, setErro] = useState<string | null>(null);
  useEffect(() => {
    if (!alerta?.epiId) return;
    let vivo = true;
    setEpi(null); setErro(null); setCa(alerta.ca ?? ''); setValidade('');
    epiApi.obter(alerta.epiId)
      .then((e) => { if (vivo) { setEpi(e); setCa(e.ca ?? ''); } })
      .catch((e) => { if (vivo) setErro(mensagemErro(e)); });
    return () => { vivo = false; };
  }, [alerta]);
  if (!alerta || alerta.epiId == null) return null;
  const hoje = hojeISO();

  async function salvar() {
    if (!epi) return;
    if (!ca.trim()) { setErro('Informe o número do CA.'); return; }
    if (!validade) { setErro('Informe a nova validade do CA.'); return; }
    if (validade <= hoje) { setErro('A nova validade precisa ser depois de hoje.'); return; }
    setSalvando(true); setErro(null);
    try {
      await epiApi.atualizar(epi.id, {
        codigo: epi.codigo, descricao: epi.descricao, categoria: epi.categoria, ca: ca.trim(), validadeCa: validade,
        estoqueMinimo: epi.estoqueMinimo, estoqueMaximo: epi.estoqueMaximo, valorUnitario: epi.valorUnitario,
        observacoes: epi.observacoes, codigoBarras: null, catalogoId: null, // null = mantém o atual
      });
      avisar(`CA de ${epi.descricao} atualizado · válido até ${dataBr(validade)}`);
      onSalvo();
      onFechar();
    } catch (e) {
      setErro(mensagemErro(e));
    } finally {
      setSalvando(false);
    }
  }

  return (
    <FormModal titulo={`Atualizar CA · ${alerta.descricao ?? alerta.referencia}`} aberto salvando={salvando || !epi} onFechar={onFechar} onSalvar={salvar}>
      <p className="inteiro modal-acao__resumo">
        CA atual <strong>{alerta.ca ?? '—'}</strong>
        {alerta.validadeCa && <> · {alerta.validadeCa < hoje ? 'venceu em' : 'vence em'} <strong>{dataBr(alerta.validadeCa)}</strong></>}
      </p>
      <Campo label="Número do CA *">
        <input required maxLength={20} value={ca} onChange={(e) => setCa(e.target.value)} disabled={!epi} autoFocus />
      </Campo>
      <Campo label="Nova validade *">
        <input type="date" required min={hoje} value={validade} onChange={(e) => setValidade(e.target.value)} disabled={!epi} />
      </Campo>
      {!epi && !erro && <p className="inteiro modal-acao__resumo">Carregando o cadastro do item…</p>}
      {erro && <div className="alerta alerta--estoque inteiro" role="alert">{erro}</div>}
    </FormModal>
  );
}
