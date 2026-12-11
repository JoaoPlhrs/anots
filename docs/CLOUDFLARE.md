# Cloudflare: limites gratuitos e publicação

## Limites do plano gratuito (verificados em dezembro de 2026)

| Serviço | Limite gratuito relevante | Como o Anots se mantém dentro |
|---|---|---|
| Workers | 100.000 requisições/dia; 10 ms de CPU por requisição; acima do limite diário a Cloudflare responde erro (1027) — não cobra | Sincronização com debounce e lotes; Argon2id no cliente (10 ms de CPU não comportam Argon2id no servidor); sessão só é "tocada" a cada 10 min |
| D1 | 500 MB por banco, 5 GB no total; 50 consultas por invocação do Worker; limites diários de linhas lidas/escritas. Desde 01/09/2026, ao exceder o limite diário as consultas **falham** até 00:00 UTC (sem cobrança) | Push em lotes de ≤ 40 registros; ≤ 256 KiB por registro; ≤ 50.000 registros por conta; o app trata a falha como "limite do serviço" e mantém tudo local |
| R2 | (pela especificação do projeto) 10 GB-mês de armazenamento, 1 milhão de operações classe A e 10 milhões classe B por mês, sem custo de saída | 20 MiB por arquivo, 1 GiB por conta, 9 GiB no total (`GLOBAL_QUOTA_BYTES`), 5.000 arquivos por conta; downloads só quando a imagem/arquivo é aberto |

Fontes:
[Workers – limites](https://developers.cloudflare.com/workers/platform/limits),
[D1 – limites](https://developers.cloudflare.com/d1/platform/limits),
[D1 – aplicação dos limites do plano gratuito (01/09/2026)](https://developers.cloudflare.com/changelog/post/2026-09-01-d1-free-tier-limit-enforcement/).
Os números do R2 não puderam ser confirmados na documentação a partir deste ambiente; confira em
<https://developers.cloudflare.com/r2/pricing/> antes de publicar e ajuste `GLOBAL_QUOTA_BYTES`
se necessário.

Nada no projeto ativa recursos pagos. Se algum limite for atingido, o servidor responde
`503 service_quota` (ou `507` para armazenamento global) e o app mostra: "O limite gratuito do
serviço foi atingido. Tente novamente mais tarde; nada foi perdido."

Capacidade aproximada: com sincronização a cada edição (debounce 1,5 s) e a cada 15 min em
segundo plano, um usuário ativo gera algumas centenas de requisições por dia; o plano gratuito
comporta dezenas de usuários pessoais com folga. Para muitos usuários seria preciso o plano pago —
decisão do dono do projeto, nunca automática.

## Publicação passo a passo

1. Conta Cloudflare gratuita e `npx wrangler login` (dentro de `backend/`).
2. Banco D1:
   ```bash
   cd backend && npx wrangler d1 create anots
   ```
   Copie o `database_id` para `backend/wrangler.toml` (o id não é segredo).
3. Bucket R2:
   ```bash
   cd backend && npx wrangler r2 bucket create anots-attachments
   ```
   O R2 pode pedir para ativar o serviço no painel; o plano gratuito continua sem cobrança enquanto
   o uso estiver dentro do limite. Não cadastre forma de pagamento se não quiser risco de cobrança.
4. Segredo `PEPPER` (32 bytes aleatórios; nunca versionar, nunca colocar no app):
   ```bash
   cd backend && openssl rand -base64 32 | tr -d '\n' | npx wrangler secret put PEPPER
   ```
   Trocar o `PEPPER` depois invalida todos os logins por senha (os usuários precisariam entrar com
   Google ou recriar a senha), então guarde-o com cuidado.
5. Tabelas e deploy:
   ```bash
   cd backend && npm run migrate:remote && npm run deploy
   ```
6. Confira: `https://anots-api.<subdominio>.workers.dev/health` deve responder `{"ok":true}`.
7. Gere o app apontando para essa URL (veja o README).

## Login com Google

1. No Google Cloud Console crie um projeto e, em *APIs e serviços › Credenciais*, um **ID do
   cliente OAuth do tipo "Aplicativo da Web"** (é o que o Credential Manager usa como
   `serverClientId`) e um do tipo **Android** com o pacote `app.anots` e o SHA-1 do seu
   certificado de assinatura.
2. Coloque o client ID **Web** em `GOOGLE_CLIENT_IDS` no `wrangler.toml` (valor público) e faça
   `npm run deploy`.
3. Gere o app com `-Panots.googleWebClientId=<o mesmo client ID web>`.

Sem esses passos o servidor responde `google_not_configured` e o app desativa o botão.

## Desenvolvimento local

`npm run dev` usa D1 e R2 simulados (Miniflare) em `backend/.wrangler/state`, sem conta
Cloudflare. `./scripts/integration-test.sh` cria um estado temporário, um `PEPPER` aleatório e
remove tudo ao terminar.
