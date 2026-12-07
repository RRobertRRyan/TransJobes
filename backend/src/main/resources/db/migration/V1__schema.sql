-- =====================================================================
-- ERP Transjobes - Módulo de Controle de EPIs e Uniformes
-- Schema MySQL 8 (gerenciado pelo Flyway)
-- =====================================================================

CREATE TABLE usuario (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    nome            VARCHAR(120) NOT NULL,
    email           VARCHAR(120) NOT NULL,
    senha_hash      VARCHAR(100) NOT NULL,
    perfil          VARCHAR(20)  NOT NULL DEFAULT 'ALMOXARIFE',
    ativo           BOOLEAN      NOT NULL DEFAULT TRUE,
    ultimo_acesso   DATETIME     NULL,
    CONSTRAINT uk_usuario_email UNIQUE (email),
    CONSTRAINT ck_usuario_perfil CHECK (perfil IN ('ADMIN','ALMOXARIFE','CONSULTA'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE funcionario (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    matricula       VARCHAR(20)  NOT NULL,
    nome            VARCHAR(120) NOT NULL,
    cpf             VARCHAR(14)  NULL,
    cargo           VARCHAR(80)  NOT NULL,
    setor           VARCHAR(80)  NULL,
    data_admissao   DATE         NULL,
    observacoes     VARCHAR(255) NULL,
    ativo           BOOLEAN      NOT NULL DEFAULT TRUE,
    criado_em       DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em   DATETIME     NULL,
    CONSTRAINT uk_funcionario_matricula UNIQUE (matricula),
    CONSTRAINT uk_funcionario_cpf UNIQUE (cpf)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_funcionario_nome ON funcionario (nome);

CREATE TABLE epi (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    codigo          VARCHAR(20)    NOT NULL,
    descricao       VARCHAR(120)   NOT NULL,
    categoria       VARCHAR(60)    NOT NULL,
    ca              VARCHAR(20)    NULL COMMENT 'Certificado de Aprovação (MTE)',
    validade_ca     DATE           NULL,
    estoque_minimo  INT            NOT NULL DEFAULT 0,
    estoque_maximo  INT            NOT NULL DEFAULT 0,
    valor_unitario  DECIMAL(12,2)  NOT NULL DEFAULT 0,
    saldo_atual     INT            NOT NULL DEFAULT 0,
    observacoes     VARCHAR(255)   NULL,
    ativo           BOOLEAN        NOT NULL DEFAULT TRUE,
    criado_em       DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em   DATETIME       NULL,
    CONSTRAINT uk_epi_codigo UNIQUE (codigo),
    CONSTRAINT uk_epi_descricao UNIQUE (descricao),
    CONSTRAINT ck_epi_estoque CHECK (estoque_maximo >= estoque_minimo AND saldo_atual >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE movimentacao (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    data               DATE           NOT NULL,
    tipo               VARCHAR(15)    NOT NULL,
    epi_id             BIGINT         NOT NULL,
    funcionario_id     BIGINT         NULL COMMENT 'Requisitante (obrigatório exceto em ENTRADA)',
    quantidade         INT            NOT NULL,
    valor_unitario     DECIMAL(12,2)  NOT NULL,
    valor_total        DECIMAL(14,2)  NOT NULL,
    documento          VARCHAR(40)    NULL COMMENT 'NF / pedido de compra',
    fornecedor         VARCHAR(120)   NULL,
    observacoes        VARCHAR(255)   NULL,
    registrado_por_id  BIGINT         NULL,
    criado_em          DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em      DATETIME       NULL,
    CONSTRAINT fk_mov_epi FOREIGN KEY (epi_id) REFERENCES epi (id),
    CONSTRAINT fk_mov_funcionario FOREIGN KEY (funcionario_id) REFERENCES funcionario (id),
    CONSTRAINT fk_mov_usuario FOREIGN KEY (registrado_por_id) REFERENCES usuario (id),
    CONSTRAINT ck_mov_tipo CHECK (tipo IN ('ENTRADA','ENTREGA','DEVOLUCAO','BAIXA')),
    CONSTRAINT ck_mov_qtd CHECK (quantidade > 0),
    CONSTRAINT ck_mov_requisitante CHECK (tipo = 'ENTRADA' OR funcionario_id IS NOT NULL)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_mov_data        ON movimentacao (data);
CREATE INDEX ix_mov_tipo_data   ON movimentacao (tipo, data);
CREATE INDEX ix_mov_epi         ON movimentacao (epi_id);
CREATE INDEX ix_mov_funcionario ON movimentacao (funcionario_id);

-- Visão de apoio para relatórios externos (ficha de EPI)
CREATE VIEW vw_ficha_epi AS
SELECT f.matricula, f.nome AS funcionario, f.cargo,
       m.data, m.tipo, e.codigo, e.descricao AS epi, e.ca,
       m.quantidade, m.valor_unitario, m.valor_total, m.observacoes
  FROM movimentacao m
  JOIN epi e ON e.id = m.epi_id
  JOIN funcionario f ON f.id = m.funcionario_id;
