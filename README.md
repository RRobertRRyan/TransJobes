# Transjobes · Controle de EPIs e Gestão de Frotas

Módulos do **ERP Transjobes** para gerenciar a entrada e a saída de EPIs, o cadastro de funcionários,
os valores de cada movimentação e qual funcionário fez cada pedido. Inclui também a **Gestão de Frotas**:
veículos e máquinas, diário de bordo (saídas e retornos), ordens de serviço e revisões preventivas. Foi feito com base no
*Documento de Requisitos ERP Transjobes v2.0* (UC.001 – Gestão de Estoque e Almoxarifado)
e nas planilhas *Controle de EPI/Uniforme* e *Gestão de Frotas*.

| Camada   | Tecnologia                                                    |
|----------|---------------------------------------------------------------|
| Backend  | Java 17 · Spring Boot 3.5 · Spring Data JPA · Spring Security (JWT) · Flyway · OpenAPI |
| Frontend | React 18 · TypeScript · Vite · React Router · Recharts · Lucide |
| Banco    | MySQL 8                                                       |

---

## Arquitetura MVC

```
                ┌──────────────── VIEW ────────────────┐
                │  frontend/ (React + TypeScript)      │
                │  pages/ · components/ · api/         │
                └──────────────┬───────────────────────┘
                               │ HTTP/JSON (REST + JWT)
┌──────────────────────────────▼──────────────────────────────────────┐
│ backend/  br.com.transjobes.epi                                     │
│  controller/  → recebe a requisição, valida DTO, devolve JSON        │
│  service/     → regras de negócio (saldo, estorno, KPIs)             │
│  repository/  → acesso a dados (Spring Data JPA + Specifications)    │
│  model/       → MODEL: entidades JPA (Epi, Funcionario, Movimentacao)│
│  dto/ · security/ · exception/                                       │
└──────────────────────────────┬──────────────────────────────────────┘
                               │ JPA / Flyway
                         ┌─────▼─────┐
                         │  MySQL 8  │
                         └───────────┘
```

```
transjobes-erp/
├── .vscode/                     # extensões recomendadas, tarefas e depuração
├── docker-compose.yml               # MySQL 8 pronto para uso
├── backend/
│   ├── pom.xml
│   └── src/main/
│       ├── java/br/com/transjobes/epi/
│       │   ├── controller/          # Auth, Epi, Funcionario, Movimentacao, Dashboard
│       │   ├── service/             # regras de negócio + DashboardService (BI)
│       │   ├── repository/          # interfaces JPA + filtros dinâmicos
│       │   ├── model/               # entidades e enums
│       │   ├── dto/                 # objetos de entrada/saída (records)
│       │   ├── security/            # JWT, RBAC, CORS, admin inicial
│       │   └── exception/           # tratamento global de erros
│       └── resources/
│           ├── application.yml
│           └── db/migration/        # V1 schema · V2 dados migrados da planilha
└── frontend/
    └── src/
        ├── pages/                   # Visão Geral, Estoque, Entradas, Saídas, Funcionários, Login
        ├── pages/frota/             # Painel da Frota, Veículos, Diário de Bordo, Ordens de Serviço
        ├── mock/                    # modo demonstração (dados das planilhas em memória)
        ├── components/              # layout (Sidebar/Topbar), ui (tabela, modal, KPI), charts
        ├── api/                     # cliente HTTP e serviços REST
        ├── context/                 # autenticação e tema claro/escuro
        ├── hooks/ · utils/ · types/
        └── styles/global.css        # identidade visual (verde #00A54F)
```

---

## Como rodar no VS Code

### Opção 1 — Só o frontend (mais rápido, sem backend e sem banco)

**Precisa apenas do Node.js 20+** (nodejs.org).

1. Extraia o zip e, no VS Code, abra a pasta **`transjobes-erp`** (**File → Open Folder…**).
   Aceite a sugestão de instalar as extensões recomendadas.
2. Abra o terminal (``Ctrl+` ``) e rode:
   ```bash
   cd frontend
   npm install      # só na primeira vez
   npm run dev
   ```
3. O navegador abre em **http://localhost:5173**. O login já vem preenchido
   (`admin@transjobes.com.br` / `admin123`).

Nesse modo, o React usa um "servidor" em memória (`frontend/src/mock/`) com os dados das planilhas
e as mesmas regras do backend. O topo mostra o selo **Modo demonstração**.
**As alterações somem ao recarregar a página.**

Se preferir, use **Terminal → Run Task…** e escolha *1. Instalar dependências* e depois
*2. Rodar frontend*.

### Opção 2 — Sistema completo (Spring Boot + MySQL)

**Precisa de** Java 17+, Maven 3.9+ (ou as extensões Java/Spring do VS Code), Node 20+ e Docker
(ou um MySQL 8 local).

```bash
# 1) Banco de dados (na pasta raiz). Na primeira vez: copie .env.example para .env e preencha
#    MYSQL_PASSWORD e MYSQL_ROOT_PASSWORD (o perfil dev espera MYSQL_PASSWORD=transjobes123,
#    ou defina DB_PASSWORD com a senha escolhida).
docker compose up -d

# 2) Backend → http://localhost:8080   (Swagger: /swagger-ui.html, só no perfil dev)
cd backend
mvn spring-boot:run -Dspring-boot.run.profiles=dev
#   No VS Code dá para usar o Spring Boot Dashboard (ícone 🍃) ou F5 em "Backend · Spring Boot".
#   O Flyway cria as tabelas e carrega os dados de EPIs e da frota.

# 3) Frontend ligado à API (outro terminal) → http://localhost:5173
cd frontend
npm run dev:api
```

As mesmas etapas estão em **Terminal → Run Task…**, nas tarefas que começam com "Sistema completo".

**Login inicial (perfil dev):** `admin@transjobes.com.br` / `admin123`.
Encarregados (perfil dev): `thiago.castro@`, `francineuto@` e `encarregado.inocencia@transjobes.com.br`, senha
`encarregado123`. Para eles enxergarem colaboradores, preencha o **Setor / equipe** em Funcionários.

> **Encarregados de equipe (perfil `ENCARREGADO`).** Cada encarregado tem login próprio e vê **só a sua equipe**:
> pede EPIs/materiais para um colaborador dela, anexa fotos do EPI a trocar e acompanha o status. O servidor filtra
> pela equipe e **não envia valores (R$)**, fornecedores, auditoria nem dados de outras equipes. O almoxarifado
> confere as fotos em **Solicitações das equipes**, aprova (reserva) ou rejeita, e a retirada segue pela biometria.
> As fotos ficam em pasta privada (`ANEXOS_DIR`) e só são servidas com login, dentro do escopo.

> **Segurança.** As senhas e chaves de desenvolvimento ficam só em `application-dev.yml` e valem apenas com o
> perfil `dev`. Sem ele (produção), `DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `BIOMETRIA_CHAVE` e
> `ADMIN_PASSWORD` são obrigatórias, e o backend **se recusa a iniciar** se alguma for um valor público de
> desenvolvimento ou fraca. Lista completa em [.env.example](.env.example). Nunca ative o perfil `dev` em produção.

| Comando (pasta `frontend`) | O que faz |
|---|---|
| `npm run dev` | Frontend sozinho, com os dados das planilhas em memória (modo demonstração) |
| `npm run dev:api` | Frontend usando a API real em `localhost:8080` |
| `npm run build` | Gera a versão de produção em `frontend/dist` |

### Publicar na internet

Backend + MySQL no Railway e frontend na Vercel: passo a passo em [docs/deploy-railway.md](docs/deploy-railway.md).

### Problemas comuns

| Erro | Solução |
|---|---|
| `npm` não é reconhecido | Instale o Node.js e **feche e abra o VS Code**. |
| `ENOENT ... package.json` | O terminal não está na pasta `frontend`. Rode `cd frontend`. |
| PowerShell: "execução de scripts foi desabilitada" | Rode `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` ou use o terminal **Command Prompt**. |
| `Cannot find module 'tailwindcss'` | Já está corrigido no `vite.config.ts` (`css: { postcss: {} }`). Confira se está usando esta versão. |
| `npm audit` mostra vulnerabilidades | São avisos das ferramentas de desenvolvimento. **Não** rode `npm audit fix --force`. |
| Backend: `Communications link failure` | O MySQL não está rodando. Rode `docker compose up -d`. |
| Lombok: "getX não existe" | Instale o Extension Pack for Java e rode *Java: Clean Java Language Server Workspace*. |

## Funcionalidades

**Telas (menu lateral):**
- **Visão Geral (Resumo Executivo):** 6 KPIs (valor em estoque, custo das entregas com variação,
  itens entregues, funcionários atendidos, EPIs abaixo do mínimo e CAs vencidos ou a vencer),
  a tendência mensal, o custo por categoria, os 5 EPIs de maior custo e os alertas.
- **Estoque de EPIs:** dashboard por categoria e situação, filtros (busca, categoria, status),
  cadastro com CA, validade, mínimo, máximo e valor.
- **Entradas:** compras com NF e fornecedor. Dashboard com o valor comprado, compras por fornecedor
  e unidades recebidas × entregues.
- **Saídas:** entregas, devoluções e baixas, com o **funcionário requisitante**. Abas por tipo,
  ranking dos funcionários que mais pediram e dos EPIs de maior valor.
- **Funcionários:** cadastro, custo por pessoa e por cargo, e a **ficha individual de EPI** (imprimível).

**Em todas as abas:** editar (lápis), excluir (lixeira) e salvar (formulário em modal),
filtros por período e exportação para Excel (.xlsx, com filtro, cabeçalho fixo e colunas de data/moeda reais).

**Topo da tela:** botão de modo claro/escuro e a conta logada (nome, perfil, e-mail e Sair).

### Gestão de Frotas (menu lateral → "Gestão de Frotas")

- **Painel da Frota:** frotas ativas, OS abertas, revisões a vencer e vencidas, km rodados (e horas das
  máquinas) e custo de combustível. Gráficos de custos mensais (combustível e manutenção), diários
  entregues × não entregues, quantidade rodada por frota, revisões e OS por status. Também tem a tabela
  de km/horas trabalhados com o consumo médio, e a **grade de entrega dos diários**: clique na célula
  para marcar "Entregue" ou "Não entregue".
- **Veículos e Máquinas:** cadastro com frota nº, tipo (veículo em km ou máquina em horas), marca,
  modelo, ano, placa, hodômetro/horímetro e dados da revisão. A ação 🔧 registra uma revisão realizada.
- **Diário de Bordo:** **saída** (km/h inicial, motorista, destino) e **retorno** (km/h final),
  com o abastecimento. Uma saída sem retorno aparece como **Em uso**, e o botão ↩ registra o retorno.
- **Ordens de Serviço:** abertura, prioridade (1 urgente, 2 alta, 3 normal), status (pendente,
  em andamento, concluída, cancelada), custos de peças e mão de obra, e dias em aberto. O botão ✓ conclui a OS.

| Regra da frota | Comportamento |
|---|---|
| Revisão | Vence pela **data** (validade de 6 meses) ou pelo **km/horímetro** (10.000 km ou 250 h), o que vier primeiro. Fica "Em atenção" quando faltam 30 dias ou 10% do intervalo. |
| Diário de bordo | O retorno não pode ser menor que a saída. Um lançamento aceita no máximo 2.000 km ou 24 h. O retorno atualiza o hodômetro/horímetro e marca o diário do mês como entregue. |
| OS preventiva | Ao concluir, registra a revisão no veículo com o km/horímetro atual. |
| Exclusão | Veículo com diários ou OS é **inativado**. Sem histórico, é excluído. |

### Regras de negócio

| Tipo        | Efeito no saldo | Regras |
|-------------|-----------------|--------|
| `ENTRADA`   | soma            | NF/pedido obrigatório. Atualiza o preço de referência do EPI. |
| `ENTREGA`   | subtrai         | Funcionário ativo obrigatório. **Bloqueia se o saldo for insuficiente** (UC.001-A1). |
| `DEVOLUCAO` | soma            | Item em condições de uso volta ao estoque. |
| `BAIXA`     | não altera      | Descarte do item usado recolhido (dano, lote vencido). Registra a perda. |

- Editar ou excluir uma movimentação **estorna** o efeito anterior no saldo, na mesma transação.
- EPI: exclusão lógica (RF.001). Código e descrição são únicos (RNF.001).
- Funcionário com histórico é **inativado**, não apagado, para preservar a ficha (NR-6).
- Perfis (RNF.008): `ADMIN` e `ALMOXARIFE` (almoxarifado e retiradas), `MANUTENCAO` (OS e reservas), `SOLICITANTE` (abre OS e pede materiais, sujeito a aprovação) e `CONSULTA` (só visualiza). Regras completas em [docs/fluxo-os-materiais.md](docs/fluxo-os-materiais.md).

### API REST (resumo)

| Método | Rota | Descrição |
|---|---|---|
| POST | `/api/auth/login` | Autenticação (JWT) |
| GET | `/api/auth/me` | Conta logada |
| GET/POST/PUT/DELETE | `/api/epis` | CRUD de EPIs (`?busca&categoria&status`) |
| GET/POST/PUT/DELETE | `/api/funcionarios` | CRUD de funcionários (`?busca&cargo&ativo`) |
| GET | `/api/funcionarios/{id}/ficha` | Ficha individual de EPI |
| GET/POST/PUT/DELETE | `/api/movimentacoes` | Entradas e saídas (`?inicio&fim&tipos&epiId&funcionarioId&categoria&busca`) |
| GET | `/api/dashboard/visao-geral` | KPIs + tendência |
| GET | `/api/dashboard/estoque` | Indicadores de estoque |
| GET | `/api/dashboard/movimentacoes` | Indicadores de entradas/saídas |
| GET | `/api/dashboard/funcionarios` | Indicadores por funcionário |
| GET/POST/PUT/DELETE | `/api/frota/veiculos` | Veículos e máquinas (`?busca&tipo&ativo&revisao`) |
| POST | `/api/frota/veiculos/{id}/revisao` | Registrar revisão preventiva |
| PUT | `/api/frota/veiculos/{id}/diarios/{yyyy-MM}` | Marcar o diário do mês como entregue ou não |
| GET/POST/PUT/DELETE | `/api/frota/diarios` | Diário de bordo (`?inicio&fim&veiculoId&tipo&emUso`) |
| GET/POST/PUT/DELETE | `/api/frota/ordens` | Ordens de serviço (`?status&veiculoId&inicio&fim&busca`) |
| GET | `/api/frota/dashboard` | Indicadores de frota & OS (`?inicio&fim&tipo`) |

---

## Sobre os dados migrados

`V2__dados_iniciais.sql` traz os dados da planilha *Controle de EPI/Uniforme* (posição de 01/05/2026):
o catálogo de 49 EPIs, os funcionários e todas as entregas, devoluções e baixas.

- A planilha não registrava compras, e o saldo de alguns itens ficava negativo
  (ex.: Capacete Amarelo −8). Como o sistema não aceita saldo negativo, a migração gera
  **entradas de implantação** (01/09/2025) e **entradas de reposição** antes das entregas que
  faltariam saldo. Elas aparecem com a observação "Saldo de implantação" ou "Reposição de estoque",
  com NFs e fornecedores fictícios. Substitua pelos dados reais de compra quando tiver.
- A Bota nº37 tinha o código "22/1", que conflitava com a Touca Árabe (22). Ela ficou com o código **48**.
- Funcionários que aparecem nas movimentações mas não estavam no cadastro foram incluídos com
  cargo "Não informado". Quem não tinha matrícula ganhou uma provisória (901, 902, 903).
  Fernando Antonio Paulo de Souza aparecia com a matrícula 3, já usada por João Belo Alves Junior,
  e ficou com a 903.

## Sobre os dados da frota migrados

`V4__frota_dados_iniciais.sql` traz os dados da planilha *Gestão de Frotas* (posição de 01/05/2026):
67 veículos e máquinas (24 ativos), a grade de entrega dos diários (out/25 a jun/26), as revisões
preventivas e as OS 96 e 168.

- **Diário de bordo:** entram os 197 lançamentos diários das máquinas que estão na planilha. As frotas
  que só aparecem no *Relatório de Consumo/Veículos* entram com um lançamento **consolidado por mês**
  (km inicial e final, litros e valor), marcado como "Consolidado mensal".
- **Linhas descartadas:** 23 linhas com km/horímetro inconsistente não foram migradas, por exemplo
  retorno menor que a saída, ou "81503" onde deveria ser "8150,3". São 13 lançamentos diários e
  10 meses consolidados.
- **Revisões vencidas:** as datas de revisão são as da planilha. Por isso, hoje elas aparecem como
  vencidas. Registre as revisões feitas depois disso pela ação 🔧.
- **Motorista:** o motorista "João Belo" foi associado ao funcionário João Belo Alves Junior (matrícula 3).

## Próximos passos sugeridos
- Requisição de compra automática quando o saldo ficar abaixo do mínimo (RF.005 / UC.002).
- Alertas por e-mail de estoque mínimo e de CA vencendo (RNF.002).
- Exportação em XLSX e PDF (RNF.007) e assinatura digital na ficha de EPI.
- Gestão de usuários pela interface (hoje há apenas o admin inicial).
