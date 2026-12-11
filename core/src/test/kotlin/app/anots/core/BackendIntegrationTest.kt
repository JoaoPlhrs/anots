package app.anots.core

import app.anots.core.api.ApiClient
import app.anots.core.api.ApiException
import app.anots.core.api.DeviceInfo
import app.anots.core.api.SessionTokenProvider
import app.anots.core.auth.AccountService
import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.RecoveryKey
import app.anots.core.crypto.VaultKeys
import app.anots.core.crypto.WrongSecretException
import app.anots.core.model.AttachmentRef
import app.anots.core.model.Block
import app.anots.core.model.NoteContent
import app.anots.core.model.SpaceMeta
import app.anots.core.sync.SyncEngine
import app.anots.core.sync.asSyncApi
import app.anots.core.vault.ConflictResolver
import app.anots.core.vault.Library
import app.anots.core.vault.RecordCodec
import app.anots.core.vault.VaultService
import app.anots.core.crypto.Bytes
import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * End-to-end acceptance tests against a real local backend (wrangler dev / workerd + D1 + R2).
 * Run with: scripts/integration-test.sh  (sets ANOTS_BACKEND_URL)
 */
class BackendIntegrationTest {
    private val url = System.getenv("ANOTS_BACKEND_URL").orEmpty()

    @Before
    fun requireBackend() = assumeTrue("ANOTS_BACKEND_URL not set", url.isNotBlank())

    private class Phone(url: String, val name: String) {
        var token: String? = null
        var invalidated = false
        val api = ApiClient(url, object : SessionTokenProvider {
            override fun token() = token
            override fun onSessionInvalid() { invalidated = true }
        })
        val account = AccountService(api)
        val vaultService = VaultService(api, Argon2Params.VAULT)
        val store = InMemoryLocalStore()
        val engine = SyncEngine(api.asSyncApi(), store)
        lateinit var lib: Library
        val device = DeviceInfo("", name, "android")

        fun open(vmk: ByteArray) { lib = Library(store, VaultKeys(vmk)) }

        suspend fun sync() {
            engine.sync()
            if (ConflictResolver(store, lib, name).resolve() > 0) engine.sync()
        }
    }

    private fun user() = "it" + System.nanoTime().toString().takeLast(10)

    @Test
    fun fullTwoPhoneScenario() = runBlocking {
        val username = user()
        val loginPw = "senha de login longa".toCharArray()
        val vaultPw = "frase do cofre diferente".toCharArray()

        // Phone A: sign up (no e-mail), create the vault.
        val a = Phone(url, "Celular A")
        val sa = a.account.signup(username, loginPw.copyOf(), a.device)
        a.token = sa.token
        val nv = a.vaultService.create(vaultPw.copyOf())
        val recoveryText = RecoveryKey.format(nv.recoveryKey)
        a.open(nv.vmk)

        // 1. Create a space + note on A.
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "Pessoal", createdAt = now, updatedAt = now, protection = p) }
        val note = a.lib.createNote(space.id) { now ->
            NoteContent(title = "Lista secreta", blocks = listOf(Block.Check("c1", "comprar pão", checked = false)), createdAt = now, updatedAt = now)
        }
        a.sync()

        // Phone B: log in with the same account; login alone does NOT decrypt anything.
        val b = Phone(url, "Celular B")
        val sb = b.account.login(username.uppercase(), loginPw.copyOf(), b.device)
        assertEquals(sa.accountId, sb.accountId)
        b.token = sb.token
        assertFailsWith<WrongSecretException> { b.vaultService.unlock("senha errada!!".toCharArray()) }
        b.open(b.vaultService.unlock(vaultPw.copyOf()))
        b.sync()
        assertEquals("Lista secreta", b.lib.note(note.id)!!.content.title)

        // 2. Edit on B, change returns to A.
        b.lib.saveNote(note.id, space.id, b.lib.note(note.id)!!.content.copy(title = "Lista editada no B"))
        b.sync(); a.sync()
        assertEquals("Lista editada no B", a.lib.note(note.id)!!.content.title)

        // 3. Offline edits on A (server unreachable) are kept and synced later.
        val offline = Phone("http://127.0.0.1:9", "offline").also { it.token = a.token }
        val offEngine = SyncEngine(offline.api.asSyncApi(), a.store)
        val offNote = a.lib.createNote(space.id) { now -> NoteContent(title = "Escrita sem internet", createdAt = now, updatedAt = now) }
        assertTrue(runCatching { offEngine.sync() }.isFailure)
        assertTrue(a.store.dirtyCount() > 0)
        a.sync(); b.sync()
        assertEquals("Escrita sem internet", b.lib.note(offNote.id)!!.content.title)

        // 4. Server only holds ciphertext.
        val raw = a.api.changes(0, 1000).changes.joinToString(" ") { (it.payload ?: "") + " " + it.kind }
        for (secret in listOf("Lista", "secreta", "pão", "Pessoal", "Escrita")) assertFalse(raw.contains(secret), secret)

        // 8. Simultaneous edits: both versions survive.
        a.lib.saveNote(note.id, space.id, a.lib.note(note.id)!!.content.copy(blocks = listOf(Block.Paragraph("p", "versão do A"))))
        b.lib.saveNote(note.id, space.id, b.lib.note(note.id)!!.content.copy(blocks = listOf(Block.Paragraph("p", "versão do B"))))
        a.sync(); b.sync(); a.sync()
        for (p in listOf(a, b)) {
            val texts = p.lib.notes().first.flatMap { n -> n.content.blocks.filterIsInstance<Block.Paragraph>().map { it.text } }.sorted()
            assertEquals(listOf("versão do A", "versão do B"), texts, p.name)
        }

        // Encrypted attachment round trip through R2.
        val fileKey = RecordCodec.newFileKey()
        val attId = java.util.UUID.randomUUID().toString()
        val plain = "conteúdo da imagem".toByteArray()
        a.store.attachments[attId] = RecordCodec.encryptAttachment(fileKey, attId, plain)
        a.store.pending += attId
        a.lib.saveNote(offNote.id, space.id, a.lib.note(offNote.id)!!.content.copy(
            attachments = listOf(AttachmentRef(attId, "foto.jpg", "image/jpeg", plain.size.toLong(), Bytes.b64(fileKey))),
        ))
        a.sync(); b.sync()
        val ref = b.lib.note(offNote.id)!!.content.attachments.single()
        val box = b.api.downloadAttachment(ref.id)!!
        assertFalse(String(box, Charsets.ISO_8859_1).contains("conteúdo"))
        assertEquals("conteúdo da imagem", String(RecordCodec.decryptAttachment(Bytes.unb64(ref.fileKey), ref.id, box)))

        // 9. Protected space: B sees nothing until it knows the space password.
        val diary = a.lib.createSpace { now, p -> SpaceMeta(name = "Diário", createdAt = now, updatedAt = now, protection = p) }
        a.lib.createNote(diary.id) { now -> NoteContent(title = "Querido diário", createdAt = now, updatedAt = now) }
        a.lib.protectSpace(diary.id, "segredo do diário".toCharArray(), params = Argon2Params.VAULT)
        a.sync(); b.sync()
        val (open, locked) = b.lib.notes(diary.id)
        assertTrue(open.isEmpty())
        assertEquals(1, locked.size)

        // 10. Recovery key unlocks on a third phone; then the vault password is changed.
        val c = Phone(url, "Celular C")
        c.token = c.account.login(username, loginPw.copyOf(), c.device).token
        val vmkC = c.vaultService.unlockWithRecovery(recoveryText.lowercase())
        c.open(vmkC)
        c.vaultService.changePassword(vmkC, "nova frase do cofre".toCharArray())
        assertFailsWith<WrongSecretException> { a.vaultService.unlock(vaultPw.copyOf()) }
        a.vaultService.unlock("nova frase do cofre".toCharArray())

        // 7. Revoke B from A: B can no longer sync.
        val devices = a.api.devices().devices
        assertEquals(3, devices.size)
        val bId = devices.single { it.name == "Celular B" }.id
        a.api.revokeDevice(bId)
        val err = assertFailsWith<ApiException> { b.sync() }
        assertEquals(401, err.status)
        assertTrue(b.invalidated)
    }

    @Test
    fun accountsAreIsolated() = runBlocking {
        val a = Phone(url, "A").apply { token = account.signup(user(), "senha de login longa".toCharArray(), device).token }
        val e = Phone(url, "Evil").apply { token = account.signup(user(), "outra senha longa!".toCharArray(), device).token }
        a.open(a.vaultService.create("cofre do usuario A".toCharArray()).vmk)
        e.open(e.vaultService.create("cofre do atacante".toCharArray()).vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "A", createdAt = now, updatedAt = now, protection = p) }
        val n = a.lib.createNote(space.id) { now -> NoteContent(title = "privado", createdAt = now, updatedAt = now) }
        a.sync()
        // The attacker reuses the victim's ids with arbitrary base revisions.
        e.store.records[n.id] = a.store.get(n.id)!!.copy(dirty = true, serverRev = 1, localSeq = 1)
        e.store.records[n.id] = e.store.get(n.id)!!.copy(deleted = true, payload = null, dirty = true, localSeq = 2)
        e.engine.sync()
        // The attacker only ever touches rows in its own namespace (composite key account_id + id).
        val aChanges = a.api.changes(0, 100).changes
        assertTrue(aChanges.none { it.deviceId != null && it.deviceId != aChanges.first().deviceId })
        assertEquals(false, aChanges.single { it.id == n.id }.deleted)
        a.sync()
        assertEquals("privado", a.lib.note(n.id)!!.content.title)
        // And even with the ciphertext in hand, the attacker's vault keys cannot open it.
        assertTrue(e.lib.notes().first.none { it.id == n.id })
    }
}
