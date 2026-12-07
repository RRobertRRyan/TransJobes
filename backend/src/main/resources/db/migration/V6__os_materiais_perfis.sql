-- =====================================================================
-- V6 – Fluxo OS × requisição de materiais (perfis, aprovação, custo de peças)
--   1. Novos perfis: MANUTENCAO (técnico/planejador) e SOLICITANTE (operador que relata o problema)
--   2. Requisição: SOLICITADA (aguarda aprovação, sem reserva) e REJEITADA; trilha de quem analisou,
--      cancelou e alterou
--   3. OS: custo de peças = compras externas (manual) + materiais baixados do almoxarifado (automático)
-- =====================================================================

-- ---------------------------------------------------------------- 1. perfis
ALTER TABLE usuario DROP CHECK ck_usuario_perfil;
ALTER TABLE usuario
    ADD CONSTRAINT ck_usuario_perfil CHECK (perfil IN ('ADMIN','ALMOXARIFE','MANUTENCAO','SOLICITANTE','CONSULTA'));

-- ---------------------------------------------------------------- 2. requisição
ALTER TABLE requisicao_material DROP CHECK ck_req_status;
ALTER TABLE requisicao_material
    ADD COLUMN analisado_por_id     BIGINT        NULL COMMENT 'quem aprovou/rejeitou a solicitação',
    ADD COLUMN analisado_em         DATETIME      NULL,
    ADD COLUMN cancelado_por_id     BIGINT        NULL,
    ADD COLUMN motivo_cancelamento  VARCHAR(255)  NULL COMMENT 'motivo do cancelamento ou da rejeição',
    ADD COLUMN atualizado_por_id    BIGINT        NULL,
    ADD COLUMN atualizado_em        DATETIME      NULL,
    ADD CONSTRAINT fk_req_analisado  FOREIGN KEY (analisado_por_id)  REFERENCES usuario (id),
    ADD CONSTRAINT fk_req_cancelado  FOREIGN KEY (cancelado_por_id)  REFERENCES usuario (id),
    ADD CONSTRAINT fk_req_atualizado FOREIGN KEY (atualizado_por_id) REFERENCES usuario (id),
    ADD CONSTRAINT ck_req_status CHECK (status IN ('SOLICITADA','AGUARDANDO_RETIRADA','RETIRADO','CANCELADA','REJEITADA'));

-- ---------------------------------------------------------------- 3. custo de peças
-- custo_pecas passa a ser o TOTAL calculado pela aplicação: custo_pecas_externo + soma das retiradas.
ALTER TABLE ordem_servico
    ADD COLUMN custo_pecas_externo DECIMAL(12,2) NOT NULL DEFAULT 0 COMMENT 'compras externas/avulsas (fora do almoxarifado)';

UPDATE ordem_servico o
   SET o.custo_pecas_externo = GREATEST(0, o.custo_pecas - COALESCE(
       (SELECT SUM(r.valor_total) FROM requisicao_material r
         WHERE r.ordem_servico_id = o.id AND r.status = 'RETIRADO'), 0));

ALTER TABLE ordem_servico ADD CONSTRAINT ck_os_custo_externo CHECK (custo_pecas_externo >= 0);
