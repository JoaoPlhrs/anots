# Arquitetura

## Visão geral

```
┌──────────────── Celular A ────────────────┐        ┌──────── Cloudflare (Free) ────────┐
│ Compose UI ─ EditorState / LibrarySnapshot│        │ Worker "anots-api" (TypeScript)    │
│        │                                  │  HTTPS │  /v1/auth/*   contas e sessões     │
│ Library (core) ── cifra/decifra ──────────┼───────▶│  /v1/vault    envelope do cofre    │
│        │                                  │        │  /v1/sync/*   registros cifrados   │
│ RoomLocalStore (só ciphertext)            │        │  /v1/attachments/*  blobs cifrados │
│ AttachmentFiles (só ciphertext)           │        │        │                 │         │
│ SyncEngine (core) + WorkManager           │        │   D1 (SQLite)        R2 (objetos)  │
│ Android Keystore: token, chave biométrica │        └────────────────────────────────────┘
└───────────────────────────────────────────┘                       ▲
┌──────────────── Celular B (igual) ────────┐                       │
└───────────────────────────────────────────┴───────────────────────┘
```

- **`core/`** (Kotlin JVM, sem Android): `crypto` (AES-256-GCM, Argon2id, HKDF, chave de
  recuperação), `model` (documento em blocos), `vault` (`Library`, `VaultService`,
  `ConflictResolver`, `RecordCodec`), `sync` (`SyncEngine`, interface `LocalStore`), `api`
  (DTOs e `ApiClient` OkHttp), `auth` (regras de usuário/senha, derivação da chave de login).
  É o código que o desktop (Fase 2) reutilizará.
- **`app/`** (Android): UI Compose, Room como `LocalStore`, arquivos cifrados de anexos,
  `AppSession` (máquina de estados de login/cofre/bloqueio), `SyncManager` (WorkManager +
  sincronização imediata com debounce), Keystore e biometria.
- **`backend/`**: um Worker sem estado. D1 guarda contas, sessões, dispositivos, envelope do
  cofre e registros cifrados; R2 guarda anexos cifrados em `a/<accountId>/<attachmentId>`.

## Hierarquia de chaves

```
senha do cofre ──Argon2id(64 MiB, t=3)──▶ KEK_senha ─┐
chave de recuperação (256 bits) ──HKDF──▶ KEK_rec  ──┼─ embrulham ─▶ VMK (256 bits, aleatória)
                                                     │
VMK ──HKDF("space-meta")──────▶ chave dos metadados de espaço (nome, ícone, cor, tags…)
VMK ──HKDF("space-key-wrap")──▶ embrulha a chave de conteúdo de cada espaço
VMK ──HKDF("protected-space")─┐
senha do espaço ──Argon2id────┴─HKDF─▶ embrulha a chave de um espaço protegido
chave do espaço ──▶ cifra as notas daquele espaço
chave por arquivo (aleatória, guardada dentro da nota cifrada) ──▶ cifra cada anexo
```

- Formato AEAD: `0x01 || nonce(12) || ciphertext || tag(16)`, nonce aleatório por mensagem,
  AAD = `anots/v1/<tipo>/<id>` — um ciphertext não pode ser trocado de registro sem falhar.
- **Senha de login ≠ senha do cofre.** A senha de login só autentica a conta; a do cofre nunca
  sai do aparelho. Trocar a senha do cofre só reembrulha a VMK (nada é recriptografado) e o
  envelope novo vai para o servidor com controle de versão otimista (`baseVersion`).
- A chave de recuperação é exibida **uma única vez**; sem senha e sem chave o cofre é
  irrecuperável (não existe recuperação pelo servidor, por definição).
- Biometria é conveniência local: a VMK é cifrada por uma chave do Keystore que exige
  BIOMETRIC_STRONG e é invalidada quando uma nova digital/rosto é cadastrado.

## Contas e login

- **Usuário + senha** (sem e-mail): o app pede `prelogin(usuario)` → recebe sal e parâmetros,
  deriva `authKey = Argon2id("anots-login:" + senha, sal)` e envia só `authKey`. O servidor guarda
  `HMAC-SHA256(PEPPER, authKey)`. Para usuários inexistentes o `prelogin` devolve um sal falso
  determinístico (HMAC do nome), então a resposta é igual e não revela se o usuário existe.
  Motivo de o Argon2id ficar no cliente: o Workers Free limita 10 ms de CPU por requisição, o que
  torna Argon2id no servidor inviável sem pagar; ver [SECURITY.md](SECURITY.md).
- **Google**: Credential Manager com nonce de uso único emitido e assinado pelo servidor. O
  Worker valida a assinatura RS256 com o JWKS do Google, `aud`, `iss`, `exp` e o nonce. Um `sub`
  desconhecido **não cria conta automaticamente**: o servidor responde `signup_required` com um
  ticket assinado; o app pergunta se a pessoa quer criar uma conta nova ou entrar na existente e
  vincular o Google depois (evita contas duplicadas).
- Vincular/desvincular Google e usuário+senha a uma mesma conta, mantendo sempre ao menos um
  método. Operações sensíveis exigem reautenticação recente (15 min): `POST /v1/account/reauth`.
- Sessões: token opaco aleatório; o D1 guarda apenas o SHA-256. Cada sessão pertence a um
  dispositivo (id gerado pelo servidor). Validade deslizante de 60 dias; revogação imediata por
  dispositivo. No aparelho o token fica cifrado pelo Keystore.
- Anti-força-bruta: janelas por usuário (5/15 min), por IP (30/15 min), cadastro por IP
  (10/h), Google por IP e reautenticação por conta, com chaves HMAC (o IP não é guardado em claro).

## Modelo de dados

Registro sincronizado (`records` no D1, `records` no Room):

| campo | conteúdo |
|---|---|
| `id` | UUID aleatório |
| `kind` | `space` ou `note` |
| `keyId` | id do espaço cuja chave cifra a nota (agrupa notas por espaço) |
| `payload` | ciphertext base64url (nulo em tombstone) |
| `deleted` | tombstone |
| `rev` | revisão global por conta, atribuída pelo servidor |

O conteúdo decifrado de uma nota (`NoteContent`) é um documento em **blocos estruturados**
(parágrafo com estilo/alinhamento/recuo, listas, checklist, citação, divisória, código, imagem,
arquivo, tabela) com marcas inline por intervalo (negrito, itálico, sublinhado, tachado, código,
link, cor, destaque). Nunca HTML arbitrário.

## Sincronização (local-first)

1. Toda edição é gravada **primeiro no Room**, cifrada, com `dirty = true` e `localSeq`.
2. `SyncEngine.sync()`: envia anexos pendentes → `GET /v1/sync/changes?since=cursor` (páginas de
   200) → `POST /v1/sync/push` em lotes de ≤ 40 registros / ≤ 2 MB (D1 Free permite 50 consultas
   por invocação) → nova leitura se o servidor avançou.
3. Concorrência otimista: cada push leva `baseRev`. Se o servidor já tem uma revisão mais nova, a
   resposta é `conflict`: o app guarda a versão local como `ConflictEntry`, aplica a remota e o
   `ConflictResolver` (com o cofre aberto) cria uma **cópia** "(conflito – aparelho, data)" no
   mesmo espaço. **Nenhuma versão é descartada em silêncio.** Exclusão vs. edição mantém a edição.
4. Exclusão definitiva gera tombstone que se propaga; a lixeira remove de vez após 30 dias
   (configurável).
5. Gatilhos: alteração local (debounce de 1,5 s), abertura do app, WorkManager a cada 15 min com
   rede, e botão "Sincronizar agora". Falhas usam backoff exponencial; erros de cota não perdem
   nada (os dados ficam locais e o status mostra o motivo).
6. No editor aberto, uma versão remota que chega enquanto há edições não salvas faz o app salvar
   as edições locais como cópia de conflito antes de mostrar a remota.

## Cotas e limites aplicados pelo servidor

`backend/wrangler.toml` (`[vars]`): 20 MiB por anexo, 1 GiB de anexos por conta, 9 GiB no total
(abaixo dos 10 GB-mês gratuitos do R2), 5.000 anexos e 50.000 registros por conta, 256 KiB por
registro cifrado. Limites da plataforma estão em [CLOUDFLARE.md](CLOUDFLARE.md).

## Pós-MVP: pareamento direto e desktop

- **Nearby Connections / QR**: plano é transferir o envelope do cofre e um "convite" de sessão
  entre dois celulares próximos, autenticando o canal com um código curto comparado visualmente
  (SAS) e cifrando com X25519 + AES-GCM. A sincronização em si continua pela nuvem (ou, no futuro,
  aparelho-a-aparelho reutilizando `SyncEngine` com outra implementação de `SyncApi`). Não foi
  implementado no MVP.
- **Desktop**: `core/` não depende de Android; um app Compose Multiplatform/JVM implementaria
  `LocalStore` (SQLite) e um armazenamento seguro do token específico do sistema.
