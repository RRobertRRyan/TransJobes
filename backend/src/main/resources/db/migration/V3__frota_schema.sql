-- =====================================================================
-- ERP Transjobes - Módulo de Gestão de Frotas (UC.003 / UC.004)
-- =====================================================================

CREATE TABLE veiculo (
    id                      BIGINT AUTO_INCREMENT PRIMARY KEY,
    frota_numero            VARCHAR(10)  NOT NULL,
    tipo                    VARCHAR(10)  NOT NULL COMMENT 'VEICULO (km) ou MAQUINA (horas)',
    equipamento             VARCHAR(120) NOT NULL,
    marca                   VARCHAR(60)  NULL,
    modelo                  VARCHAR(60)  NULL,
    ano_fabricacao          INT          NULL,
    placa                   VARCHAR(10)  NULL,
    ativo                   BOOLEAN      NOT NULL DEFAULT TRUE,
    medidor_atual           DOUBLE       NULL COMMENT 'hodômetro (km) ou horímetro (h)',
    data_ultima_revisao     DATE         NULL,
    medidor_ultima_revisao  DOUBLE       NULL,
    intervalo_revisao       INT          NOT NULL,
    validade_revisao_meses  INT          NOT NULL DEFAULT 6,
    observacoes             VARCHAR(255) NULL,
    criado_em               DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em           DATETIME     NULL,
    CONSTRAINT uk_veiculo_frota UNIQUE (frota_numero),
    CONSTRAINT uk_veiculo_placa UNIQUE (placa),
    CONSTRAINT ck_veiculo_tipo CHECK (tipo IN ('VEICULO','MAQUINA'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE diario_bordo (
    id                 BIGINT AUTO_INCREMENT PRIMARY KEY,
    data               DATE          NOT NULL,
    veiculo_id         BIGINT        NOT NULL,
    funcionario_id     BIGINT        NULL,
    motorista_nome     VARCHAR(120)  NULL,
    medidor_saida      DOUBLE        NOT NULL,
    medidor_retorno    DOUBLE        NULL COMMENT 'NULL = veículo ainda em uso',
    destino            VARCHAR(120)  NULL,
    litros             DOUBLE        NOT NULL DEFAULT 0,
    valor_combustivel  DECIMAL(12,2) NOT NULL DEFAULT 0,
    origem             VARCHAR(12)   NOT NULL DEFAULT 'DIARIO',
    observacoes        VARCHAR(255)  NULL,
    criado_em          DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT fk_diario_veiculo FOREIGN KEY (veiculo_id) REFERENCES veiculo (id),
    CONSTRAINT fk_diario_funcionario FOREIGN KEY (funcionario_id) REFERENCES funcionario (id),
    CONSTRAINT ck_diario_medidor CHECK (medidor_retorno IS NULL OR medidor_retorno >= medidor_saida)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_diario_data    ON diario_bordo (data);
CREATE INDEX ix_diario_veiculo ON diario_bordo (veiculo_id, data);

CREATE TABLE diario_entrega (
    id          BIGINT AUTO_INCREMENT PRIMARY KEY,
    veiculo_id  BIGINT     NOT NULL,
    mes         VARCHAR(7) NOT NULL COMMENT 'yyyy-MM',
    entregue    BOOLEAN    NOT NULL,
    CONSTRAINT fk_entrega_veiculo FOREIGN KEY (veiculo_id) REFERENCES veiculo (id),
    CONSTRAINT uk_entrega_veiculo_mes UNIQUE (veiculo_id, mes)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE ordem_servico (
    id              BIGINT AUTO_INCREMENT PRIMARY KEY,
    numero          INT           NOT NULL,
    data_abertura   DATE          NOT NULL,
    solicitante     VARCHAR(120)  NOT NULL,
    descricao       VARCHAR(255)  NOT NULL,
    veiculo_id      BIGINT        NOT NULL,
    tipo            VARCHAR(12)   NOT NULL DEFAULT 'CORRETIVA',
    status          VARCHAR(15)   NOT NULL DEFAULT 'PENDENTE',
    prioridade      INT           NULL,
    data_conclusao  DATE          NULL,
    custo_pecas     DECIMAL(12,2) NOT NULL DEFAULT 0,
    custo_mao_obra  DECIMAL(12,2) NOT NULL DEFAULT 0,
    observacoes     VARCHAR(255)  NULL,
    criado_em       DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_os_numero UNIQUE (numero),
    CONSTRAINT fk_os_veiculo FOREIGN KEY (veiculo_id) REFERENCES veiculo (id),
    CONSTRAINT ck_os_status CHECK (status IN ('PENDENTE','EM_ANDAMENTO','CONCLUIDA','CANCELADA')),
    CONSTRAINT ck_os_tipo CHECK (tipo IN ('CORRETIVA','PREVENTIVA')),
    CONSTRAINT ck_os_prioridade CHECK (prioridade IS NULL OR prioridade BETWEEN 1 AND 3)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_os_status ON ordem_servico (status);
