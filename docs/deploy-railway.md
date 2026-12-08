# Deploy: backend + MySQL no Railway, frontend na Vercel

```
Navegador ──► Vercel (frontend) ──/api──► Railway (Spring Boot) ──rede interna──► Railway (MySQL)
```

## 1. MySQL (Railway)

No projeto do Railway: **+ Create → Database → MySQL**. Espere ficar ativo (verde).

## 2. Backend (Railway)

1. **+ Create → GitHub Repo →** `TransJobes` (autorize o Railway no GitHub se ele pedir).
2. No serviço criado, **Settings**:
   - **Root Directory:** deixe **vazio**. O `Dockerfile` fica na raiz do repositório e o Railway o encontra sozinho.
   - **Networking → Generate Domain** (porta `8080`, se perguntar). Anote o endereço, ex.: `https://transjobes-production.up.railway.app`
3. Aba **Variables** do backend (**Raw Editor**). Cole e troque os valores marcados:

```env
DB_URL=jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=America/Sao_Paulo&characterEncoding=UTF-8
DB_USER=${{MySQL.MYSQLUSER}}
DB_PASSWORD=${{MySQL.MYSQLPASSWORD}}
JWT_SECRET=<base64 de 64 bytes aleatórios>
BIOMETRIA_CHAVE=<base64 de 32 bytes aleatórios>
ADMIN_PASSWORD=<senha forte do administrador>
CORS_ORIGINS=https://<seu-site>.vercel.app
```

> `${{MySQL....}}` são referências do Railway ao serviço chamado **MySQL**. Se você renomeou o serviço do banco,
> troque `MySQL` pelo nome dele.
> Para gerar as chaves: `node -e "console.log(require('crypto').randomBytes(64).toString('base64'))"` (troque 64 por 32 para a biometria).
> **Não troque `BIOMETRIA_CHAVE` depois de cadastrar rostos**: os descritores ficam cifrados com ela.

4. **Deploy.** Nos logs devem aparecer `Successfully applied 7 migrations` e `Started TransjobesEpiApplication`.
   Teste: abrir `https://<backend>.up.railway.app/swagger-ui.html`.

Login inicial: `admin@transjobes.com.br` com a senha de `ADMIN_PASSWORD`.

## 3. Frontend (Vercel)

1. Em `frontend/vercel.json`, adicione **antes** da regra existente a regra que repassa a API para o Railway:

```json
{ "source": "/api/:path*", "destination": "https://<backend>.up.railway.app/api/:path*" }
```

2. Na Vercel: **Settings → General → Root Directory = `frontend`** (Framework: Vite).
   **Settings → Environment Variables:** remova `VITE_DEMO`, se existir (com ela o site usa dados de demonstração).
3. Faça `git push`; a Vercel publica sozinha.

Como o navegador só fala com o domínio da Vercel, não há CORS envolvido. `CORS_ORIGINS` fica configurado mesmo assim,
para quem chamar a API direto.

## Problemas comuns

| Sintoma | Causa provável |
|---|---|
| Login: "Não foi possível concluir a operação" | regra `/api` ausente em `vercel.json`, ou backend fora do ar |
| Log: `Communications link failure` | variáveis `DB_*` erradas, ou o serviço do banco não se chama `MySQL` |
| Log: `Illegal base64 character` / `WeakKeyException` | `JWT_SECRET` ou `BIOMETRIA_CHAVE` não estão em base64 |
| Build: "Railpack não conseguiu preparar a compilação" | o Railway não achou o `Dockerfile`: **Root Directory** deve estar vazio |
| 404 ao recarregar `/estoque` | `vercel.json` fora da pasta configurada como Root Directory |
