-- Acentuação e padronização das descrições de EPI vindas da planilha original (rótulos de dashboards e comprovantes).
-- Só altera linhas que ainda estão com o texto antigo: não sobrescreve descrições já editadas no sistema.
UPDATE epi SET descricao = CONCAT('Calça cargo com refletivo', SUBSTRING(descricao, 26)) WHERE BINARY LEFT(descricao, 25) = BINARY 'Calca cargo com refletivo';
UPDATE epi SET descricao = CONCAT('Camiseta manga longa', SUBSTRING(descricao, 21)) WHERE BINARY LEFT(descricao, 20) = BINARY 'Camiseta mang. longa';
UPDATE epi SET descricao = CONCAT('Capa de Chuva', SUBSTRING(descricao, 14)) WHERE BINARY LEFT(descricao, 13) = BINARY 'Capa De Chuva';
UPDATE epi SET descricao = CONCAT('Carneira p/ Capacete', SUBSTRING(descricao, 20)) WHERE BINARY LEFT(descricao, 19) = BINARY 'Carneira P/Capacete';
UPDATE epi SET descricao = CONCAT('Colete de Segurança', SUBSTRING(descricao, 20)) WHERE BINARY LEFT(descricao, 19) = BINARY 'Colete de Seguranca';
UPDATE epi SET descricao = CONCAT('Creme p/ Mãos', SUBSTRING(descricao, 13)) WHERE BINARY LEFT(descricao, 12) = BINARY 'Creme P/Maos';
UPDATE epi SET descricao = CONCAT('Garrafa Térmica 5L', SUBSTRING(descricao, 19)) WHERE BINARY LEFT(descricao, 18) = BINARY 'Garrafa Termica 5L';
UPDATE epi SET descricao = CONCAT('Jugular p/ Capacete', SUBSTRING(descricao, 19)) WHERE BINARY LEFT(descricao, 18) = BINARY 'Jugular P/Capacete';
UPDATE epi SET descricao = CONCAT('Lente p/ Solda Retangular', SUBSTRING(descricao, 25)) WHERE BINARY LEFT(descricao, 24) = BINARY 'Lente P/Solda Retangular';
UPDATE epi SET descricao = CONCAT('Luva Algodão PVC', SUBSTRING(descricao, 17)) WHERE BINARY LEFT(descricao, 16) = BINARY 'Luva Algodao PVC';
UPDATE epi SET descricao = CONCAT('Luva Anti-Vibração', SUBSTRING(descricao, 19)) WHERE BINARY LEFT(descricao, 18) = BINARY 'Luva Anti-Vibracao';
UPDATE epi SET descricao = CONCAT('Luva Nitrílica', SUBSTRING(descricao, 15)) WHERE BINARY LEFT(descricao, 14) = BINARY 'Luva Nitrilica';
UPDATE epi SET descricao = CONCAT('Macacão com Faixa Refletiva', SUBSTRING(descricao, 28)) WHERE BINARY LEFT(descricao, 27) = BINARY 'Macacão Com Faixa Refletiva';
UPDATE epi SET descricao = CONCAT('Máscara PFF2', SUBSTRING(descricao, 13)) WHERE BINARY LEFT(descricao, 12) = BINARY 'Mascara PFF2';
UPDATE epi SET descricao = CONCAT('Óculos Branco', SUBSTRING(descricao, 14)) WHERE BINARY LEFT(descricao, 13) = BINARY 'Oculos Branco';
UPDATE epi SET descricao = CONCAT('Óculos de Solda', SUBSTRING(descricao, 16)) WHERE BINARY LEFT(descricao, 15) = BINARY 'Oculos De Solda';
UPDATE epi SET descricao = CONCAT('Óculos Escuro', SUBSTRING(descricao, 14)) WHERE BINARY LEFT(descricao, 13) = BINARY 'Oculos Escuro';
UPDATE epi SET descricao = CONCAT('Perneira 3 Talas', SUBSTRING(descricao, 15)) WHERE BINARY LEFT(descricao, 14) = BINARY 'Perneira 3Tala';
UPDATE epi SET descricao = CONCAT('Protetor Auricular Concha', SUBSTRING(descricao, 25)) WHERE BINARY LEFT(descricao, 24) = BINARY 'Protetor P/Ouvido Concha';
UPDATE epi SET descricao = CONCAT('Protetor Auricular Plug', SUBSTRING(descricao, 23)) WHERE BINARY LEFT(descricao, 22) = BINARY 'Protetor P/Ouvido Plug';
UPDATE epi SET descricao = CONCAT('Tela de Proteção Facial', SUBSTRING(descricao, 24)) WHERE BINARY LEFT(descricao, 23) = BINARY 'Tela de protecao facial';
UPDATE epi SET descricao = CONCAT('Touca Árabe', SUBSTRING(descricao, 12)) WHERE BINARY LEFT(descricao, 11) = BINARY 'Touca Arabe';
UPDATE epi SET descricao = CONCAT('Bota de Segurança', SUBSTRING(descricao, 18)) WHERE BINARY LEFT(descricao, 17) = BINARY 'Bota de Seguranca';
