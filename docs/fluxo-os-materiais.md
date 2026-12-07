# Fluxo OS × Requisição de Materiais × Retirada Biométrica

Regras de negócio, interface e integridade de dados entre Ordem de Serviço (OS), reserva de estoque e baixa
por biometria facial. Implementado em `V6__os_materiais_perfis.sql`, `RequisicaoService`, `OrdemServicoService`,
`SecurityConfig` e, no frontend, em `components/requisicao/` e `pages/frota/OrdensServicoPage.tsx`.

## 1. Requisição opcional (OS sem travas para diagnóstico)

| Regra | Detalhe |
|---|---|
| R1.1 | A OS pode ser aberta **sem nenhum material**. A seção "Materiais / peças" vem recolhida e marcada como *opcional*. |
| R1.2 | Corretiva sem diagnóstico: abre como `PENDENTE`, e as peças são requisitadas depois (ação **Materiais** na lista ou no modal de edição da OS). |
| R1.3 | Linhas de item deixadas em branco são **descartadas**, não bloqueiam o salvamento. Só bloqueia: quantidade ≤ 0 ou acima do disponível (para quem reserva). |
| R1.4 | Só OS `PENDENTE` ou `EM_ANDAMENTO` recebem requisições. |

## 2. Perfis e permissões

| Perfil | Abrir OS | Editar OS / custos | Pedir materiais | Reserva na hora | Aprovar / rejeitar | Alterar / cancelar itens | Retirada (baixa) |
|---|---|---|---|---|---|---|---|
| `SOLICITANTE` (operador) | ✔ (sempre `PENDENTE`, sem custos) | — | ✔ → `SOLICITADA` | — | — | — | — |
| `MANUTENCAO` (técnico/planejador) | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | — |
| `ALMOXARIFE` | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ |
| `ADMIN` | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ | ✔ + autoriza contingência |
| `CONSULTA` | — | — | — | — | — | — | — |

- R2.1 O que o `SOLICITANTE` envia é forçado no servidor: status `PENDENTE`, custos zerados e requisição `SOLICITADA` (**sem reservar estoque**).
- R2.2 `SOLICITADA` só reserva quando alguém de manutenção/almoxarifado **aprova**. A disponibilidade é conferida nesse momento. A rejeição exige motivo.
- R2.3 Retirada (baixa) é exclusiva do almoxarifado (`ADMIN`/`ALMOXARIFE`). A contingência exige um supervisor `ADMIN`.
- R2.4 As permissões são aplicadas no backend (`SecurityConfig` + serviço). O frontend só esconde o que o perfil não pode fazer.

## 3. Custo de peças automático

```
Custo de peças (real) = Almoxarifado baixado (automático) + Compras externas/avulsas (digitado)
Custo total da OS     = Custo de peças + Mão de obra
Reservado/solicitado  = Σ qtd × valor unitário atual dos itens ainda não retirados   (estimativa, NÃO entra no custo)
```

- R3.1 O campo manual "Custo de peças" deixou de existir. O único valor de peças digitado é **Compras externas / avulsas**.
- R3.2 Na retirada (facial ou contingência), o valor de cada item é **congelado** (`requisicao_item.valor_unitario`) e somado ao custo da OS.
- R3.3 Ao salvar a OS, o servidor recalcula: `custo_pecas = custo_pecas_externo + Σ valor_total das requisições RETIRADO`. O valor baixado não pode ser sobrescrito pelo formulário.
- R3.4 A migração V6 converte o histórico: `custo_pecas_externo = custo_pecas − valor já retirado` (mínimo 0).

## 4. Gestão de materiais após a abertura

- R4.1 Na edição da OS e no modal **Materiais**, para requisições ainda não retiradas (`SOLICITADA` / `AGUARDANDO_RETIRADA`), é possível:
  - adicionar itens;
  - alterar quantidades;
  - substituir um item por outro;
  - remover itens;
  - trocar o colaborador autorizado;
  - cancelar com motivo;
  - criar uma nova requisição.
- R4.2 As ações são aplicadas **na hora**, sem esperar o botão Salvar da OS, e refletem imediatamente no saldo reservado.
- R4.3 Na edição de uma requisição já reservada, só a **diferença** é reservada ou liberada. A validação acontece antes de qualquer alteração (tudo ou nada).
- R4.4 `RETIRADO` é imutável. Para corrigir, registre uma devolução em Saídas. As saídas geradas pela OS também não podem ser editadas.
- R4.5 Concluir ou cancelar a OS cancela automaticamente as requisições não retiradas e libera as reservas. O formulário avisa antes de salvar.
- R4.6 Não é possível excluir uma OS com retirada. Nesse caso, cancele a OS.

## Estados da requisição

```
SOLICITANTE ──► SOLICITADA ──aprovar──► AGUARDANDO_RETIRADA ──facial/contingência──► RETIRADO (imutável)
                    │  └─rejeitar──► REJEITADA        │
                    └──────cancelar──────► CANCELADA ◄─┘ (libera reserva)
MANUTENCAO/ALMOX/ADMIN ──────────────────► AGUARDANDO_RETIRADA (reserva na criação)
```

## Integridade (backend / banco)

| Ponto | Garantia |
|---|---|
| Concorrência no estoque | `EpiRepository.travar` (`PESSIMISTIC_WRITE`), travas em ordem crescente de id para evitar deadlock |
| Reserva nunca negativa | `CHECK (saldo_reservado >= 0)` em `epi` + `Math.max(0, …)` no serviço |
| Saída avulsa não consome reserva | ENTREGA manual bloqueada se o saldo ficar abaixo de `saldo_reservado` |
| EPI reservado | não pode ser excluído enquanto houver reserva |
| Status válidos | `ck_req_status` (5 estados), `ck_usuario_perfil` (5 perfis), `ck_os_custo_externo >= 0` |
| Rastreabilidade | `criado_por`, `atualizado_por/em`, `analisado_por/em`, `cancelado_por/em`, `motivo_cancelamento`, saída ligada a OS + requisição + método + score; `biometria_log` sem FK (sobrevive a exclusões) |
| Comprovante | regenerado do registro a qualquer momento (Histórico, Saídas, Materiais da OS), com código de verificação `REQ{id}-OS{nº}-{aaaammddhhmm}` |

## API nova / alterada

| Método | Rota | Perfis |
|---|---|---|
| `POST` | `/api/requisicoes` `{ordemServicoId, itens, funcionarioAutorizadoId, observacoes}` | todos, menos CONSULTA |
| `PUT` | `/api/requisicoes/{id}` `{itens, funcionarioAutorizadoId, observacoes}` | ADMIN, ALMOXARIFE, MANUTENCAO |
| `POST` | `/api/requisicoes/{id}/aprovar` | ADMIN, ALMOXARIFE, MANUTENCAO |
| `POST` | `/api/requisicoes/{id}/rejeitar` `{motivo}` | ADMIN, ALMOXARIFE, MANUTENCAO |
| `POST` | `/api/requisicoes/{id}/cancelar` `{motivo?}` | ADMIN, ALMOXARIFE, MANUTENCAO |
| `POST/PUT` | `/api/frota/ordens` | passa a receber `custoPecasExterno` (não mais `custoPecas`). A resposta traz `custoPecasExterno`, `custoPecasAlmoxarifado`, `custoPecasReservado` e `requisicoesAguardandoAprovacao` |

Para criar usuários `MANUTENCAO` / `SOLICITANTE`, use a tabela `usuario` (coluna `perfil`) até existir uma tela de usuários.
