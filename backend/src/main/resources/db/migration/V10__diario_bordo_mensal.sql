-- Lançamento mensal do diário de bordo (modelo Trans Jobes):
--  * assinatura: quem assinou/conferiu a linha do diário físico;
--  * destino passa a guardar a descrição completa (local e serviço realizado).
ALTER TABLE diario_bordo
    ADD COLUMN assinatura VARCHAR(120) NULL AFTER observacoes,
    MODIFY COLUMN destino VARCHAR(255) NULL;
