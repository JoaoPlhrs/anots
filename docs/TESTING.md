# Testes

## Automatizados

| Comando | O que cobre |
|---|---|
| `./gradlew :core:test` | Criptografia (AES-GCM, adulteração, AAD, Argon2id com vetor conhecido, HKDF, chave de recuperação com checksum), cofre (criar, abrir, senha errada, troca de senha, recuperação, nova chave de recuperação), espaços protegidos, regras de usuário/senha, motor de sincronização com dois aparelhos e servidor simulado: só ciphertext no servidor, offline, edições concorrentes mantêm as duas versões, exclusão vs. edição, espaço protegido em outro aparelho, limpeza da lixeira. |
| `./gradlew :app:testDebugUnitTest` | Editor: intervalos de formatação (digitar, apagar, colar, colorir, link), Enter/Backspace entre blocos, listas, desfazer/refazer, exportação Markdown. **Testes de UI com Robolectric** que renderizam o editor real (Compose + Room + criptografia), digitam título e texto, usam a barra de ferramentas e verificam o que foi salvo cifrado. |
| `cd backend && npm test` | 18 testes do Worker em Miniflare (D1 + R2 locais): cadastro/login, usuário inexistente indistinguível, bloqueio por tentativas, sessões e revogação, reautenticação, Google (assinatura, `aud`, nonce de uso único, sem duplicar conta, vínculo), envelope do cofre com versão, sincronização com conflito, limites de tamanho/cota, anexos, isolamento entre contas, exclusão de conta. |
| `cd backend && npm run typecheck` | Tipos do Worker. |
| `./scripts/integration-test.sh` | Sobe `wrangler dev` real com D1/R2 locais e roda `BackendIntegrationTest` (Kotlin) com **dois celulares simulados** usando o mesmo `core` do app: cadastro sem e-mail, login no segundo aparelho (que nada decifra sem a senha do cofre), criar/editar nos dois sentidos, edições offline, servidor só com ciphertext, edições simultâneas preservadas, anexo cifrado pelo R2, espaço protegido, chave de recuperação num terceiro aparelho + troca da senha do cofre, revogação de aparelho e isolamento entre contas. |

Sem `ANOTS_BACKEND_URL` o teste de integração é ignorado em `./gradlew :core:test`, então o
comando funciona sem servidor.

Também conferidos: `./gradlew :app:lintDebug` (0 erros) e `./gradlew :app:assembleRelease`
(R8/minificação).

## Roteiro com dois celulares reais

Pré-requisito: backend publicado (ver [CLOUDFLARE.md](CLOUDFLARE.md)) e APK instalado nos dois
aparelhos com `-Panots.apiBaseUrl=https://anots-api.<subdominio>.workers.dev`.

1. **Cadastro (A)**: criar conta com usuário e senha → criar senha do cofre → anotar a chave de
   recuperação (aparece uma vez) → o espaço "Pessoal" aparece.
2. **Segundo aparelho (B)**: entrar com o mesmo usuário → digitar a senha do cofre → as notas de A
   aparecem. Ajustes › Dispositivos conectados mostra os dois.
3. **Edição**: escrever em A, ver "Sincronizado" no topo do editor; puxar a lista em B (ou abrir o
   app) e conferir. Repetir de B para A.
4. **Offline**: modo avião em A, criar e editar notas ("Salvo localmente"), reativar a rede e
   verificar que chegam em B.
5. **Conflito**: modo avião nos dois, editar a mesma nota de formas diferentes, reativar a rede →
   aparece uma cópia "(conflito – aparelho, data)"; nada é perdido.
6. **Exclusão**: mover para a lixeira em A → some em B e aparece na lixeira de B; restaurar em B.
7. **Espaço protegido**: em A, Editar espaço › Proteger com senha → em B o espaço mostra só
   "notas protegidas"; desbloquear com a senha do espaço; esperar o bloqueio automático.
8. **Anexos**: inserir foto (câmera e galeria) e PDF em A; abrir em B (download e decifragem).
9. **Google**: em A, Conta › Vincular Conta Google; sair; entrar com Google → mesma conta, sem
   duplicar. Tentar entrar com outra Conta Google → o app pergunta antes de criar conta nova.
10. **Revogação**: em A, desconectar B → B mostra "Este aparelho foi desconectado" e para de
    sincronizar.
11. **Senha do cofre**: trocar em A → B ainda abre com a senha antiga até buscar o envelope novo,
    e passa a exigir a nova (o app tenta o envelope do servidor quando a senha local falha).
12. **Recuperação**: em B, "Esqueci a senha" › chave de recuperação → abre o cofre.
13. **Privacidade**: tentar captura de tela (bloqueada), ver a prévia em Recentes (em branco),
    deixar o app em segundo plano além do tempo de bloqueio → pede senha/biometria.
14. **Cota**: Ajustes › Armazenamento mostra o uso; tentar anexo > 20 MB → mensagem clara.
15. **Exportação**: Ajustes › Exportar notas → aviso de arquivo sem criptografia → ZIP com
    Markdown e anexos.
16. **Exclusão da conta**: Conta › Excluir conta → confirmar → dados apagados do servidor e do
    aparelho; B perde a sessão.
