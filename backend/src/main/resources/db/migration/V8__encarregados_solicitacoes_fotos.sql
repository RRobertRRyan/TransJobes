-- =====================================================================
-- V8 – Encarregados de equipe: solicitação de EPIs/materiais com foto do EPI a substituir
--   1. Perfil ENCARREGADO e vínculo do usuário com a sua equipe (usuario.setor)
--   2. Requisição sem OS (pedido da equipe), com setor/equipe e tipo (ENTREGA ou TROCA)
--   3. requisicao_anexo: metadados das fotos (o arquivo fica no armazenamento configurado em ANEXOS_DIR)
-- Os usuários dos encarregados NÃO são criados aqui (sem senha no repositório): ver EncarregadosInitializer.
-- =====================================================================

-- ---------------------------------------------------------------- 1. perfil e equipe do usuário
ALTER TABLE usuario DROP CHECK ck_usuario_perfil;
ALTER TABLE usuario
    ADD COLUMN setor VARCHAR(80) NULL COMMENT 'equipe sob responsabilidade (perfil ENCARREGADO)',
    ADD CONSTRAINT ck_usuario_perfil
        CHECK (perfil IN ('ADMIN','ALMOXARIFE','MANUTENCAO','SOLICITANTE','CONSULTA','ENCARREGADO')),
    ADD CONSTRAINT ck_usuario_encarregado_setor CHECK (perfil <> 'ENCARREGADO' OR setor IS NOT NULL);

-- ---------------------------------------------------------------- 2. requisição de equipe (sem OS)
ALTER TABLE requisicao_material DROP FOREIGN KEY fk_req_os;
ALTER TABLE requisicao_material
    MODIFY COLUMN ordem_servico_id BIGINT NULL COMMENT 'NULL = solicitação de equipe (encarregado)',
    ADD COLUMN setor VARCHAR(80) NULL COMMENT 'equipe/setor do pedido (justificativa de saídas por equipe)',
    ADD COLUMN tipo  VARCHAR(10) NOT NULL DEFAULT 'ENTREGA' COMMENT 'ENTREGA = primeira entrega · TROCA = substituição',
    ADD CONSTRAINT fk_req_os FOREIGN KEY (ordem_servico_id) REFERENCES ordem_servico (id),
    ADD CONSTRAINT ck_req_tipo CHECK (tipo IN ('ENTREGA','TROCA'));

CREATE INDEX ix_req_setor ON requisicao_material (setor, criado_em);

-- ---------------------------------------------------------------- 3. fotos anexadas
CREATE TABLE requisicao_anexo (
    id                  BIGINT AUTO_INCREMENT PRIMARY KEY,
    requisicao_id       BIGINT        NOT NULL,
    nome_original       VARCHAR(150)  NOT NULL COMMENT 'nome enviado pelo usuário (só exibição, nunca usado no caminho)',
    content_type        VARCHAR(30)   NOT NULL COMMENT 'tipo detectado pelo conteúdo (assinatura do arquivo)',
    chave_armazenamento VARCHAR(80)   NOT NULL COMMENT 'nome aleatório do arquivo no armazenamento',
    tamanho_bytes       BIGINT        NOT NULL,
    sha256              CHAR(64)      NOT NULL COMMENT 'integridade da evidência',
    enviado_em          DATETIME      NOT NULL,
    enviado_por_id      BIGINT        NULL,
    CONSTRAINT uk_anexo_chave UNIQUE (chave_armazenamento),
    CONSTRAINT fk_anexo_req FOREIGN KEY (requisicao_id) REFERENCES requisicao_material (id) ON DELETE CASCADE,
    CONSTRAINT fk_anexo_usuario FOREIGN KEY (enviado_por_id) REFERENCES usuario (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE INDEX ix_anexo_req ON requisicao_anexo (requisicao_id);
