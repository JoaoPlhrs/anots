# Anots

Aplicativo Android de anotações pessoais com **criptografia de ponta a ponta**, organização em
**espaços** e sincronização entre vários celulares usando o **plano gratuito da Cloudflare**
(Workers + D1 + R2).

O servidor só recebe dados já cifrados no aparelho. Títulos, conteúdo, nomes e descrições de
espaços, etiquetas e anexos nunca saem do celular em texto puro.

| Pasta | O que é |
|---|---|
| `core/` | Biblioteca Kotlin/JVM pura: criptografia, modelo de documento, motor de sincronização, cliente da API. Sem dependência de Android (reaproveitável no desktop na Fase 2). |
| `app/` | App Android (Kotlin, Jetpack Compose, Room, WorkManager, Android Keystore, BiometricPrompt, Credential Manager). |
| `backend/` | Cloudflare Worker em TypeScript com D1 (metadados e registros cifrados) e R2 (anexos cifrados). |
| `scripts/` | `integration-test.sh`: sobe o Worker local e roda dois "celulares" simulados contra ele. |
| `docs/` | [Arquitetura](docs/ARCHITECTURE.md) · [Segurança](docs/SECURITY.md) · [Testes](docs/TESTING.md) · [Cloudflare (limites e deploy)](docs/CLOUDFLARE.md) |

## Requisitos

- JDK 17+ (testado com 21)
- Android SDK com `platforms;android-37.2` e `build-tools;37.0.0` (`local.properties` com `sdk.dir=...`)
- Node.js 20+ (para o backend)

## Rodar tudo localmente

### 1. Backend local (sem conta Cloudflare)

```bash
cd backend && npm install --legacy-peer-deps
```

```bash
cd backend && cp .dev.vars.example .dev.vars && npm run migrate:local && npm run dev
```

O Worker fica em `http://localhost:8787` com D1 e R2 simulados localmente (`.wrangler/state`).
`.dev.vars` guarda o `PEPPER` de desenvolvimento e **não é versionado**.

### 2. App Android

```bash
./gradlew :app:assembleDebug
```

O build de debug aponta para `http://10.0.2.2:8787` (o `localhost` do computador visto pelo
emulador). Para um celular real na mesma rede ou para o servidor publicado:

```bash
./gradlew :app:assembleDebug -Panots.apiBaseUrl=https://anots-api.SEU-SUBDOMINIO.workers.dev
```

Login com Google precisa de um *Web client ID* do Google Cloud (veja
[docs/CLOUDFLARE.md](docs/CLOUDFLARE.md#login-com-google)):

```bash
./gradlew :app:assembleRelease -Panots.apiBaseUrl=https://... -Panots.googleWebClientId=XXXX.apps.googleusercontent.com
```

Sem esse ID o botão do Google aparece desativado com a explicação; usuário e senha funcionam
normalmente. Nenhum segredo do backend vai para o app: `apiBaseUrl` e o client ID do Google são
valores públicos.

### 3. Testes

```bash
./gradlew :core:test :app:testDebugUnitTest
```

```bash
cd backend && npm run typecheck && npm test
```

```bash
./scripts/integration-test.sh
```

O último sobe o Worker real (`wrangler dev`) com D1/R2 locais e executa o cenário de dois
celulares de ponta a ponta. Detalhes em [docs/TESTING.md](docs/TESTING.md).

## Publicar no Cloudflare (gratuito)

Resumo (passo a passo completo em [docs/CLOUDFLARE.md](docs/CLOUDFLARE.md)):

```bash
cd backend && npx wrangler login
```

```bash
cd backend && npx wrangler d1 create anots
```

Copie o `database_id` exibido para `backend/wrangler.toml`, depois:

```bash
cd backend && npx wrangler r2 bucket create anots-attachments
```

```bash
cd backend && openssl rand -base64 32 | tr -d '\n' | npx wrangler secret put PEPPER
```

```bash
cd backend && npm run migrate:remote && npm run deploy
```

Nada disso ativa plano pago. Se o limite diário gratuito for atingido, a Cloudflare recusa
requisições até 00:00 UTC; o app mostra o aviso e continua funcionando offline.

## O que está pronto (MVP) e o que fica para depois

Pronto: contas (usuário+senha e/ou Google, sem e-mail, vinculação sem duplicar), cofre com senha
própria e chave de recuperação, espaços (inclusive protegidos por senha), 7 tipos de nota, editor
rico em blocos, anexos e imagens cifrados, sincronização local-first com conflitos preservados,
lixeira de 30 dias, arquivo, favoritos, fixados, etiquetas, pesquisa local, seleção múltipla,
dispositivos conectados, cota, exportação, exclusão de conta, temas.

Depois do MVP (planejado, não implementado): pareamento direto por Nearby Connections/QR,
aplicativo desktop (o `core/` já é independente de Android), capa de espaço com imagem, widgets,
pesquisa em notas de espaços bloqueados sem desbloquear (por definição impossível sem índice
cifrado). Veja a seção "Limitações conhecidas" em [docs/SECURITY.md](docs/SECURITY.md).
