# Segurança

## Modelo de ameaça

| Adversário | O que consegue | O que não consegue |
|---|---|---|
| Operador do servidor / vazamento do D1 e R2 | Ver ids aleatórios, tipo (espaço/nota), a qual espaço cada nota pertence (`keyId`), tamanhos, horários de alteração, número de dispositivos e nomes dos dispositivos, nome de usuário de login | Ler títulos, conteúdo, nomes de espaços, etiquetas, anexos; derivar a senha do cofre; recuperar o cofre |
| Atacante na rede | Nada além de metadados de tráfego (TLS obrigatório em release; cleartext só em debug para 10.0.2.2/localhost) | Ler ou alterar dados (AES-GCM com AAD) |
| Quem rouba o celular bloqueado | Banco Room e arquivos cifrados | Abrir o cofre sem a senha do cofre (ou biometria do dono) |
| Quem pega o celular desbloqueado com o app aberto | O que estiver visível até o bloqueio automático | Espaços protegidos bloqueados; capturas de tela (FLAG_SECURE) |
| App malicioso no aparelho | — (dados no armazenamento interno; `allowBackup=false`; regras de extração excluem tudo) | Ler o banco/token; o token é selado pelo Keystore |
| Força bruta online de login | 5 tentativas por usuário a cada 15 min, 30 por IP | Enumerar usuários (prelogin responde igual para inexistentes) |

## Decisões e justificativas

- **Criptografia real, sem ofuscação**: AES-256-GCM (JCA) com nonce aleatório de 96 bits por
  mensagem; Argon2id (BouncyCastle) com vetor de teste conhecido verificado nos testes;
  HKDF-SHA256 para separar chaves por finalidade. Nada de Base64 como "proteção".
- **Argon2id no cliente para o login**: o Workers Free tem limite de 10 ms de CPU por requisição,
  insuficiente para Argon2id com memória adequada. O cliente envia `authKey` (saída do Argon2id
  com 46 MiB, t=2) e o servidor guarda `HMAC(PEPPER, authKey)`. Um vazamento do D1 sem o `PEPPER`
  não permite testar senhas offline; com o `PEPPER`, cada palpite ainda custa um Argon2id
  completo. A senha do cofre usa parâmetros maiores (64 MiB, t=3) e é independente.
- **Sem recuperação pelo servidor**: é consequência da criptografia ponta a ponta e está
  explicado na criação do cofre (caixa de confirmação obrigatória) e na tela da chave de
  recuperação.
- **Espaços protegidos**: chave própria embrulhada por uma chave derivada de VMK **e** de uma
  senha do espaço (Argon2id). Não aceitamos PIN curto como única proteção (mínimo de 10
  caracteres, mesma política das demais senhas). Enquanto bloqueado, o espaço não mostra nomes de
  notas, prévias nem resultados de pesquisa — só "N notas protegidas". Bloqueio automático por
  espaço (1/5/15/60 min) e ao bloquear o cofre.
- **Sessões revogáveis**: token aleatório, só o hash no D1, revogação por dispositivo e
  "encerrar todas as outras sessões". Um aparelho revogado perde o acesso na próxima requisição
  e mostra um aviso; os dados locais continuam cifrados.
- **Google sem duplicidade**: conta nova só por confirmação explícita; vínculo exige
  reautenticação recente e falha com `google_already_linked` se o `sub` já pertence a outra conta.
- **Sem dados privados em logs**: nem o backend nem o app registram conteúdo, títulos, senhas,
  tokens ou chaves. O Worker não usa `console.log` com dados de requisição. Não há analytics nem
  relatório de falhas de terceiros.
- **Memória**: senhas são lidas como `CharArray` e zeradas após o uso; chaves derivadas são
  zeradas (`Bytes.wipe`) após o uso; o cofre bloqueado descarta todas as chaves e apaga arquivos
  temporários decifrados (`cache/open`) e o cache de imagens.
- **Tela**: FLAG_SECURE ligado por padrão (impede screenshots e oculta a prévia em "Recentes";
  em Android 13+ também `setRecentsScreenshotEnabled(false)`). Pode ser desligado em Segurança.
- **Imagens**: são re-codificadas em JPEG (máx. 2048 px) antes de cifrar, o que remove EXIF
  (inclusive localização GPS).
- **Exportação**: gera um ZIP **sem** criptografia somente após um aviso explícito; nunca é feita
  automaticamente.
- **Links**: só `http(s)`, `mailto:` e `tel:`; abrir pede confirmação mostrando o endereço.
- **Segredos**: `PEPPER` só existe como *secret* do Worker (`wrangler secret put`). O app contém
  apenas a URL pública da API e o *client ID* público do Google. `.dev.vars` é ignorado pelo git.

## Riscos conhecidos e mitigação

| Risco | Situação / mitigação |
|---|---|
| Metadados visíveis ao servidor (contagem, tamanhos, horários, agrupamento por espaço) | Aceito no MVP. Padding de tamanho e ids de espaço ocultos são melhorias possíveis. |
| Nome de usuário em claro no servidor | Necessário para login sem e-mail; não é dado privado do cofre. |
| Senha do cofre fraca | Política mínima (10 caracteres, variedade) + Argon2id 64 MiB. |
| Perda da senha do cofre e da chave de recuperação | Irrecuperável por projeto; avisos claros na criação. |
| Celular com root/malware com acesso à memória do app enquanto desbloqueado | Fora do alcance de qualquer app; bloqueio automático reduz a janela. |
| Cota gratuita esgotada (D1/Workers/R2) | Requisições falham sem custo; o app continua offline e sincroniza depois. Limites do servidor ficam abaixo do gratuito. |
| `GOOGLE_JWKS_OVERRIDE` | Variável só para testes automatizados; **nunca** defina em produção. |
| `BasicTextField(TextFieldValue)` está marcado como obsoleto no Compose atual | Funciona; migrar o editor para `TextFieldState` está na lista de melhorias. |

## Limitações conhecidas do MVP

- Pareamento por Nearby Connections/QR e app desktop: planejados, não implementados.
- Capa de espaço com imagem: o modelo suporta (`coverAttachment`), a UI ainda não.
- Exclusão definitiva de um espaço é imediata (com confirmação); notas individuais passam pela
  lixeira.
- Anexos órfãos só são apagados do R2 quando todos os espaços estão desbloqueados (para não apagar
  um anexo usado por uma cópia da nota em um espaço que o app não consegue ler naquele momento).
- `targetSdk` 36 (compila com SDK 37.2); subir para 37 após testar as mudanças de comportamento.
