-- =====================================================================
-- V9 – Catálogo de EPIs do Book Rumo (CA, validade, SAP) e código de barras
--   1. catalogo_epi: itens do "BOOK DE EPIS - RUMO x TRANSJOBES" (id = ID do item no book).
--      Só a ESTRUTURA: os dados entram pela importação do epis.json (Estoque de EPIs > Importar Book Rumo),
--      porque o book é documento interno da Rumo e o repositório é público.
--   2. epi.codigo_barras (único) e epi.catalogo_id (vínculo do item do estoque com o item do book).
-- Reimportar o book atualiza CA/validade/nomes e NUNCA apaga códigos de barras já cadastrados.
-- =====================================================================

CREATE TABLE catalogo_epi (
    id                        BIGINT       NOT NULL PRIMARY KEY COMMENT 'ID do item no Book de EPIs da Rumo',
    tipo                      VARCHAR(60)  NOT NULL,
    epi                       VARCHAR(255) NOT NULL,
    nome_sap                  VARCHAR(255) NOT NULL,
    ca                        VARCHAR(20)  NULL COMMENT 'CA principal (o primeiro de cas)',
    cas                       VARCHAR(120) NULL COMMENT 'todos os CAs do item, separados por /',
    exige_ca                  BOOLEAN      NOT NULL DEFAULT TRUE COMMENT 'FALSE = NA no book (uniformes, peças de reposição)',
    validade_ca               DATE         NULL,
    sap_ferrovia              VARCHAR(120) NULL COMMENT 'códigos SAP Ferrovia, separados por /',
    fabricante_ref            VARCHAR(255) NULL,
    periodicidade_troca_dias  INT          NULL,
    codigo_barras             VARCHAR(64)  NULL,
    ativo                     BOOLEAN      NOT NULL DEFAULT TRUE COMMENT 'FALSE = saiu do book na última importação',
    atualizado_em             DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_catalogo_codigo_barras UNIQUE (codigo_barras)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_catalogo_ca ON catalogo_epi (ca);

ALTER TABLE epi
    ADD COLUMN codigo_barras VARCHAR(64) NULL COMMENT 'código de barras do produto (leitor ou digitado)',
    ADD COLUMN catalogo_id   BIGINT      NULL COMMENT 'item do Book Rumo de onde vieram CA e validade',
    ADD CONSTRAINT uk_epi_codigo_barras UNIQUE (codigo_barras),
    ADD CONSTRAINT fk_epi_catalogo FOREIGN KEY (catalogo_id) REFERENCES catalogo_epi (id);
