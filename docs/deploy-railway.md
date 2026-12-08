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

### Encarregados e fotos das solicitações

Acrescente no **Raw Editor** do backend (uma senha forte e diferente para cada encarregado, mín. 12 caracteres):

```env
ENCARREGADO_THIAGO_SENHA=<senha do Thiago Castro>
ENCARREGADO_FRANCINEUTO_SENHA=<senha do Francineuto>
ENCARREGADO_INOCENCIA_SENHA=<senha do encarregado da Equipe Inocência>
```

| Login | Equipe |
|---|---|
| `thiago.castro@transjobes.com.br` | Equipe Itiquira - MT (Thiago Castro) |
| `francineuto@transjobes.com.br` | Equipe Itiquira - MT (Francineuto) |
| `encarregado.inocencia@transjobes.com.br` | Equipe Inocência - MS |

As contas são criadas no próximo deploy (sem a variável, a conta não é criada e o log avisa). A senha só vale no
primeiro acesso: entregue a cada um e peça para trocar em **menu do usuário → Trocar senha**.
Depois, em **Funcionários**, coloque no campo **Setor / equipe** de cada colaborador o nome exato da equipe dele:
é isso que define quem cada encarregado enxerga.

**Fotos (obrigatório para não perdê-las):** o disco do contêiner é apagado a cada deploy. No serviço do backend,
**+ New → Volume**, com **Mount path `/data`**. O `Dockerfile` já grava as fotos em `/data/anexos` (`ANEXOS_DIR`).
Como o contêiner roda com usuário sem privilégios e o Railway monta o volume como root, adicione também a variável
`RAILWAY_RUN_UID=0`.

> **Não defina `SPRING_PROFILES_ACTIVE=dev`** no Railway. Fora do perfil dev o backend recusa iniciar se
> `JWT_SECRET`/`BIOMETRIA_CHAVE` forem os valores públicos de desenvolvimento, se `JWT_SECRET` tiver menos de
> 32 bytes ou se `ADMIN_PASSWORD` tiver menos de 12 caracteres. A mensagem do log diz o que corrigir.
>
> Opcionais: `SWAGGER_ENABLED=true` (documentação da API; desligada por padrão em produção),
> `LOGIN_MAX_TENTATIVAS` (padrão 5) e `LOGIN_BLOQUEIO_MINUTOS` (padrão 15).

4. **Deploy.** Nos logs devem aparecer `Successfully applied 7 migrations` e `Started TransjobesEpiApplication`.
   Teste: `https://<backend>.up.railway.app/api/auth/me` deve responder **401** (API no ar, exigindo login).

Login inicial: `admin@transjobes.com.br` com a senha de `ADMIN_PASSWORD`.

### Recomendado: usuário do banco com privilégio mínimo

`MYSQLUSER` do Railway é o **root**. Crie um usuário só para a aplicação (aba **Data → Query** do MySQL, ou
qualquer cliente conectado com root):

```sql
CREATE USER 'transjobes_app'@'%' IDENTIFIED BY '<senha forte e aleatória>';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX, DROP, REFERENCES ON railway.* TO 'transjobes_app'@'%';
FLUSH PRIVILEGES;
```

(`CREATE/ALTER/INDEX/DROP/REFERENCES` são para o Flyway aplicar migrations. Troque `railway` pelo valor de
`MYSQLDATABASE`, se for outro.) Depois, no backend: `DB_USER=transjobes_app` e `DB_PASSWORD=<a senha acima>`.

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
| Log: `Configuração insegura para produção` | alguma variável usa valor de desenvolvimento ou é fraca: o log lista quais |
| Log: `Encarregado ... NÃO criado` | falta a variável `ENCARREGADO_*_SENHA` ou ela tem menos de 12 caracteres |
| Encarregado não vê nenhum colaborador | o **Setor / equipe** dos colaboradores não é igual ao nome da equipe dele |
| Fotos somem depois de um deploy | falta o Volume montado em `/data` |
| Log: `Falha ao gravar anexo` | volume sem permissão de escrita: defina `RAILWAY_RUN_UID=0` |
| Login: "Muitas tentativas" (429) | 5 senhas erradas seguidas: espere 15 minutos ou reinicie o backend |
| 404 ao recarregar `/estoque` | `vercel.json` fora da pasta configurada como Root Directory |
