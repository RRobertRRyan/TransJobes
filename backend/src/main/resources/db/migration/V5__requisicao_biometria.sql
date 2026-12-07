-- =====================================================================
-- ERP Transjobes - Requisição de materiais por OS + retirada com biometria facial
--   1. funcionario_biometria : descritor facial (criptografado) + consentimento LGPD + PIN de contingência
--   2. requisicao_material   : pedido de itens do almoxarifado vinculado a uma OS
--   3. requisicao_item       : itens/quantidades (saldo fica RESERVADO até a retirada)
--   4. biometria_log         : trilha de auditoria de todas as tentativas de retirada
--   5. epi.saldo_reservado e vínculo da saída (movimentacao) com OS/requisição
-- =====================================================================

-- ---------------------------------------------------------------- 1. biometria
-- Tabela separada do cadastro: o descritor nunca é carregado nas listagens de funcionários
-- e não é exposto por nenhuma API. Não há foto: só o vetor numérico (128 posições),
-- cifrado com AES-256-GCM pela aplicação (DescritorFacialConverter).
CREATE TABLE funcionario_biometria (
    id                     BIGINT AUTO_INCREMENT PRIMARY KEY,
    funcionario_id         BIGINT        NOT NULL,
    descritor_cifrado      TEXT          NOT NULL COMMENT 'AES-GCM(JSON float[128]) em Base64',
    modelo                 VARCHAR(40)   NOT NULL COMMENT 'modelo que gerou o descritor (ex.: face-api/resnet-128)',
    amostras               INT           NOT NULL,
    pin_hash               VARCHAR(100)  NULL COMMENT 'BCrypt do PIN usado na contingência',
    consentimento_em       DATETIME      NOT NULL,
    consentimento_versao   VARCHAR(20)   NOT NULL COMMENT 'versão do termo LGPD aceito',
    registrado_por_id      BIGINT        NULL,
    criado_em              DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    atualizado_em          DATETIME      NULL,
    CONSTRAINT uk_biometria_funcionario UNIQUE (funcionario_id),
    CONSTRAINT fk_biometria_funcionario FOREIGN KEY (funcionario_id) REFERENCES funcionario (id),
    CONSTRAINT fk_biometria_usuario FOREIGN KEY (registrado_por_id) REFERENCES usuario (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- 2/3. requisição de materiais
CREATE TABLE requisicao_material (
    id                         BIGINT AUTO_INCREMENT PRIMARY KEY,
    ordem_servico_id           BIGINT        NOT NULL,
    status                     VARCHAR(20)   NOT NULL DEFAULT 'AGUARDANDO_RETIRADA',
    funcionario_autorizado_id  BIGINT        NULL COMMENT 'NULL = qualquer funcionário ativo com biometria',
    observacoes                VARCHAR(255)  NULL,
    criado_por_id              BIGINT        NULL,
    criado_em                  DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    -- preenchidos na retirada
    retirado_em                DATETIME      NULL,
    retirado_por_id            BIGINT        NULL COMMENT 'funcionário autenticado',
    metodo_validacao           VARCHAR(15)   NULL,
    score_biometrico           DECIMAL(5,4)  NULL,
    atendido_por_id            BIGINT        NULL COMMENT 'usuário do almoxarifado',
    autorizado_por_id          BIGINT        NULL COMMENT 'supervisor (contingência)',
    justificativa              VARCHAR(255)  NULL,
    valor_total                DECIMAL(14,2) NULL,
    cancelado_em               DATETIME      NULL,
    CONSTRAINT fk_req_os FOREIGN KEY (ordem_servico_id) REFERENCES ordem_servico (id),
    CONSTRAINT fk_req_autorizado FOREIGN KEY (funcionario_autorizado_id) REFERENCES funcionario (id),
    CONSTRAINT fk_req_retirado FOREIGN KEY (retirado_por_id) REFERENCES funcionario (id),
    CONSTRAINT fk_req_criado_por FOREIGN KEY (criado_por_id) REFERENCES usuario (id),
    CONSTRAINT fk_req_atendido_por FOREIGN KEY (atendido_por_id) REFERENCES usuario (id),
    CONSTRAINT fk_req_autorizado_por FOREIGN KEY (autorizado_por_id) REFERENCES usuario (id),
    CONSTRAINT ck_req_status CHECK (status IN ('AGUARDANDO_RETIRADA','RETIRADO','CANCELADA')),
    CONSTRAINT ck_req_metodo CHECK (metodo_validacao IS NULL OR metodo_validacao IN ('FACIAL','CONTINGENCIA'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_req_status ON requisicao_material (status);
CREATE INDEX ix_req_os     ON requisicao_material (ordem_servico_id);

CREATE TABLE requisicao_item (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    requisicao_id    BIGINT        NOT NULL,
    epi_id           BIGINT        NOT NULL,
    quantidade       INT           NOT NULL,
    valor_unitario   DECIMAL(12,2) NULL COMMENT 'congelado no momento da retirada',
    movimentacao_id  BIGINT        NULL COMMENT 'saída gerada na retirada',
    CONSTRAINT fk_reqitem_req FOREIGN KEY (requisicao_id) REFERENCES requisicao_material (id) ON DELETE CASCADE,
    CONSTRAINT fk_reqitem_epi FOREIGN KEY (epi_id) REFERENCES epi (id),
    CONSTRAINT fk_reqitem_mov FOREIGN KEY (movimentacao_id) REFERENCES movimentacao (id),
    CONSTRAINT ck_reqitem_qtd CHECK (quantidade > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

-- ---------------------------------------------------------------- 4. auditoria
CREATE TABLE biometria_log (
    id               BIGINT AUTO_INCREMENT PRIMARY KEY,
    data_hora        DATETIME      NOT NULL,
    evento           VARCHAR(30)   NOT NULL COMMENT 'CADASTRO, REVOGACAO, RETIRADA_FACIAL, RETIRADA_CONTINGENCIA',
    sucesso          BOOLEAN       NOT NULL,
    funcionario_id   BIGINT        NULL,
    requisicao_id    BIGINT        NULL,
    usuario_id       BIGINT        NULL COMMENT 'operador logado',
    supervisor_id    BIGINT        NULL,
    score            DECIMAL(5,4)  NULL,
    distancia        DECIMAL(6,4)  NULL,
    motivo           VARCHAR(255)  NULL,
    ip               VARCHAR(45)   NULL
    -- sem FKs de propósito: o log precisa sobreviver à exclusão/anonimização dos cadastros
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_biolog_requisicao ON biometria_log (requisicao_id, data_hora);

-- ---------------------------------------------------------------- 5. estoque reservado e vínculo da saída
ALTER TABLE epi
    ADD COLUMN saldo_reservado INT NOT NULL DEFAULT 0 COMMENT 'comprometido com requisições aguardando retirada' AFTER saldo_atual,
    ADD CONSTRAINT ck_epi_reservado CHECK (saldo_reservado >= 0);

ALTER TABLE movimentacao
    ADD COLUMN ordem_servico_id BIGINT       NULL AFTER registrado_por_id,
    ADD COLUMN requisicao_id    BIGINT       NULL AFTER ordem_servico_id,
    ADD COLUMN metodo_validacao VARCHAR(15)  NULL AFTER requisicao_id,
    ADD COLUMN score_biometrico DECIMAL(5,4) NULL AFTER metodo_validacao,
    ADD CONSTRAINT fk_mov_os FOREIGN KEY (ordem_servico_id) REFERENCES ordem_servico (id),
    ADD CONSTRAINT fk_mov_requisicao FOREIGN KEY (requisicao_id) REFERENCES requisicao_material (id);

CREATE INDEX ix_mov_os ON movimentacao (ordem_servico_id);
