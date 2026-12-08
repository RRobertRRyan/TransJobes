# Segurança no dia a dia: VS Code, GitHub e produção

Guia curto para quem mexe no código do ERP Transjobes. As proteções automáticas estão em:

| Arquivo | O que protege |
|---|---|
| `.gitignore` | `.env`, chaves/certificados, dumps de banco, planilhas exportadas, fotos (`dados/`), builds e caches não entram no Git |
| `.dockerignore` | lista de permissão: só `backend/pom.xml` e `backend/src` (sem testes) entram na imagem; nada de `.env` ou config local |
| `.env.example` | documenta todas as variáveis sem nenhum valor real |
| `.vscode/settings.json` | esconde/protege arquivos gerados, bloqueia push forçado, formatação consistente |
| `.vscode/extensions.json` | extensões oficiais recomendadas (inclui SonarLint para achar falhas de segurança ao digitar) |
| `.editorconfig` | mesma formatação em qualquer editor |
| `.github/workflows/ci.yml` | a cada push/PR: testes do backend, build do frontend, `npm audit`, arquivos proibidos, segredos fixos e gitleaks |
| `.gitleaks.toml` | regras do gitleaks; libera só as senhas públicas de desenvolvimento (recusadas em produção) |
| `.github/dependabot.yml` | PRs semanais de atualização (Maven, npm, Actions, imagens Docker) |

## Checklist diário no VS Code

- [ ] Rodar local com o perfil **dev** (o `launch.json` já ativa). Nunca coloque segredo de produção no `application-dev.yml`, no `launch.json` ou no `tasks.json`.
- [ ] Segredo local novo? Vai no `.env` (ignorado). Documente só o **nome** no `.env.example`.
- [ ] Antes do commit, olhe a aba **Source Control**: nenhum `.env`, `.sql` (fora das migrations), `.xlsx`, `.csv`, foto ou dump.
- [ ] Nada de `log` com senha, token, CPF ou valores de pessoa. E-mail só mascarado em log de login.
- [ ] Teste com dados fictícios (CPF de teste, nomes inventados). Planilhas reais exportadas ficam fora da pasta do projeto.
- [ ] Atenção aos avisos do **SonarLint** (sublinhado azul) antes de enviar.
- [ ] Prefira PR em vez de push direto na `main` e espere o CI ficar verde.

## Checklist no GitHub

- [ ] **Repositório privado** (Settings → General → Danger Zone → Change visibility). O código tem nomes e matrículas de funcionários e dados de compras nos dados iniciais.
- [ ] **Push protection** pessoal: Settings da sua conta → Code security → *Push protection for yourself*. Bloqueia o push de um token/chave reconhecido.
- [ ] Repositório público: *Secret scanning* e *Push protection* vêm ligados de graça (Settings → Code security). Em repositório **privado** com plano gratuito eles não existem; o gitleaks do CI cobre essa falta.
- [ ] **Dependabot alerts** e **Dependabot security updates** ligados (Settings → Code security).
- [ ] **Proteção da `main`** (Settings → Rules → Rulesets, ou Branches): exigir PR, exigir os checks `Backend`, `Frontend` e `Segredos e arquivos proibidos`, bloquear force push e exclusão. Em repositório privado isso exige GitHub Pro; no gratuito, mantenha a disciplina de PR e de CI verde.
- [ ] **2FA** ligado na conta e tokens pessoais (PAT) com validade curta e escopo mínimo.
- [ ] Revise os PRs do Dependabot: CI verde, então faça o merge. Versão "major" pede um teste manual.

## Variáveis do ambiente em uso (produção)

| Onde | O quê |
|---|---|
| **Railway** → backend → Variables | `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `BIOMETRIA_CHAVE`, `ADMIN_PASSWORD`, `CORS_ORIGINS`, `ENCARREGADO_*_SENHA`, `RAILWAY_RUN_UID=0`; Volume em `/data` |
| **Vercel** | nenhum segredo (todo `VITE_*` fica público no JavaScript) |
| **GitHub Actions** | nenhum segredo (o CI não faz deploy) |

O backend **se recusa a subir** em produção se `JWT_SECRET`, `BIOMETRIA_CHAVE` ou as senhas estiverem vazios, fracos ou iguais aos de desenvolvimento (`ValidadorConfiguracaoSegura`).

Gerar chaves:
```bash
node -e "console.log(require('crypto').randomBytes(64).toString('base64'))"   # JWT_SECRET
node -e "console.log(require('crypto').randomBytes(32).toString('base64'))"   # BIOMETRIA_CHAVE (exatamente 32 bytes)
```

## Se um segredo foi parar num commit

Considere o segredo **vazado** a partir do push, mesmo que você apague o arquivo no commit seguinte. O histórico e os clones continuam com ele.

1. **Troque o segredo primeiro** (é o que realmente resolve):
   - `JWT_SECRET`: gere outro no Railway. Todos precisam logar de novo.
   - `DB_PASSWORD`: troque no MySQL do Railway e na variável.
   - `ADMIN_PASSWORD` e senhas de encarregado: troque pelo "Trocar senha" no sistema. A variável só vale na 1ª criação.
   - `BIOMETRIA_CHAVE`: **cuidado**. Ela cifra os rostos cadastrados. Trocar exige recadastrar a biometria de todos (revogue e cadastre de novo).
   - Token do GitHub ou de outro serviço: revogue no painel do serviço.
2. Tire do código: mova para variável de ambiente, inclua no `.gitignore` e faça commit.
3. **Limpar o histórico** (opcional depois da troca; reescreve a `main`):
   ```bash
   pip install git-filter-repo
   git clone --mirror https://github.com/RRobertRRyan/TransJobes.git
   cd TransJobes.git
   git filter-repo --replace-text ../segredos.txt     # uma linha por valor: VALOR==>***REMOVIDO***
   # ou, para apagar um arquivo de todo o histórico:  git filter-repo --invert-paths --path caminho/do/arquivo
   git push --force --mirror
   ```
   Depois, todos clonam de novo. Se o repositório era público, peça ao suporte do GitHub para limpar o cache de visualizações dos commits antigos.
4. Repositório público: veja se o GitHub abriu um alerta em Security → Secret scanning e feche-o como "revoked".

## Situação do histórico (auditoria de 08/12/2026)

- Nenhum `.env`, chave privada, certificado, dump ou planilha real foi versionado.
- **No histórico**: as chaves e senhas **de desenvolvimento** (`JWT_SECRET`/`BIOMETRIA_CHAVE` de dev, `admin123`, `encarregado123`, `transjobes123`). Elas são públicas de propósito e o backend as recusa em produção, então não precisam ser trocadas, desde que nenhuma instalação de produção as tenha usado.
- **Dados pessoais**: `V2__dados_iniciais.sql`, `V4__frota_dados_iniciais.sql` e `frontend/src/mock/dados.json` têm nomes e matrículas reais de funcionários, além de compras, fornecedores e veículos. Não há CPF. Com o repositório público isso é exposição de dados (LGPD). A medida é deixar o repositório **privado**. A V2 e a V4 já foram aplicadas em produção e não podem ser editadas (o Flyway recusaria o checksum).
