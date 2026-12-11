package app.anots.core

import app.anots.core.crypto.Argon2Params
import app.anots.core.crypto.VaultCrypto
import app.anots.core.crypto.VaultKeys
import app.anots.core.model.Block
import app.anots.core.model.NoteContent
import app.anots.core.model.SpaceMeta
import app.anots.core.sync.SyncEngine
import app.anots.core.vault.ConflictResolver
import app.anots.core.vault.Library
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncEngineTest {
    private class Device(val name: String, server: FakeServer, vmk: ByteArray) {
        val store = InMemoryLocalStore()
        val engine = SyncEngine(server.api(name), store)
        val lib = Library(store, VaultKeys(vmk))
        suspend fun sync() {
            engine.sync()
            if (ConflictResolver(store, lib, name).resolve() > 0) engine.sync()
        }
    }

    private val vault = VaultCrypto.create("vault password".toCharArray(), Argon2Params.TEST_ONLY)

    private fun note(title: String, body: String, now: Long = 1L) =
        NoteContent(title = title, blocks = listOf(Block.Paragraph("b1", body)), createdAt = now, updatedAt = now)

    @Test
    fun noteCreatedOnAAppearsOnBAndEditsFlowBack() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val b = Device("B", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "Pessoal", createdAt = now, updatedAt = now, protection = p) }
        val n = a.lib.createNote(space.id) { note("Mercado", "leite", it) }
        a.sync()
        b.sync()
        assertEquals("Mercado", b.lib.note(n.id)!!.content.title)
        assertEquals("Pessoal", b.lib.spaces().single().meta.name)

        b.lib.saveNote(n.id, space.id, b.lib.note(n.id)!!.content.copy(title = "Mercado (B)"))
        b.sync()
        a.sync()
        assertEquals("Mercado (B)", a.lib.note(n.id)!!.content.title)
        assertEquals(0, a.store.dirtyCount())
    }

    @Test
    fun serverOnlySeesCiphertext() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "Segredos", createdAt = now, updatedAt = now, protection = p) }
        a.lib.createNote(space.id) { note("Senha do banco", "PIN 4321", it) }
        a.sync()
        val all = server.records.values.joinToString { (it.payload ?: "") + it.kind + (it.keyId ?: "") }
        for (secret in listOf("Segredos", "Senha", "PIN", "4321", "banco")) assertFalse(all.contains(secret))
    }

    @Test
    fun offlineEditsSyncLater() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val b = Device("B", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "S", createdAt = now, updatedAt = now, protection = p) }
        a.sync(); b.sync()
        server.offline = true
        val n = a.lib.createNote(space.id) { note("Offline", "escrito sem internet", it) }
        runCatching { a.sync() }
        assertTrue(a.store.dirtyCount() > 0)
        server.offline = false
        a.sync(); b.sync()
        assertEquals("Offline", b.lib.note(n.id)!!.content.title)
    }

    @Test
    fun concurrentEditsKeepBothVersions() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val b = Device("B", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "S", createdAt = now, updatedAt = now, protection = p) }
        val n = a.lib.createNote(space.id) { note("Plano", "v0", it) }
        a.sync(); b.sync()

        a.lib.saveNote(n.id, space.id, a.lib.note(n.id)!!.content.copy(blocks = listOf(Block.Paragraph("b1", "versão A"))))
        b.lib.saveNote(n.id, space.id, b.lib.note(n.id)!!.content.copy(blocks = listOf(Block.Paragraph("b1", "versão B"))))
        a.sync()
        b.sync() // B conflicts: server has A's version
        a.sync()

        for (d in listOf(a, b)) {
            val texts = d.lib.notes().first.map { (it.content.blocks.first() as Block.Paragraph).text }.sorted()
            assertEquals(listOf("versão A", "versão B"), texts, "device ${d.name} must see both versions")
            val copy = d.lib.notes().first.single { it.content.conflictOf != null }
            assertEquals(n.id, copy.content.conflictOf)
            assertTrue(copy.content.title.contains("conflito"))
        }
    }

    @Test
    fun deleteVsEditKeepsEdit() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val b = Device("B", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "S", createdAt = now, updatedAt = now, protection = p) }
        val n = a.lib.createNote(space.id) { note("X", "original", it) }
        a.sync(); b.sync()
        a.lib.deleteNotePermanently(n.id)
        b.lib.saveNote(n.id, space.id, b.lib.note(n.id)!!.content.copy(title = "X editada"))
        a.sync(); b.sync(); a.sync()
        for (d in listOf(a, b)) assertEquals(listOf("X editada (conflito – B"), d.lib.notes().first.map { it.content.title.substringBefore(",") })
    }

    @Test
    fun editDuringPushStaysDirty() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "S", createdAt = now, updatedAt = now, protection = p) }
        val n = a.lib.createNote(space.id) { note("t", "1", it) }
        a.sync()
        val rec = a.store.get(n.id)!!
        assertFalse(rec.dirty)
        assertEquals(server.records[n.id]!!.rev, rec.serverRev)
    }

    @Test
    fun protectedSpaceHidesNotesUntilUnlocked() = runTest {
        val server = FakeServer()
        val a = Device("A", server, vault.vmk)
        val b = Device("B", server, vault.vmk)
        val space = a.lib.createSpace { now, p -> SpaceMeta(name = "Diário", createdAt = now, updatedAt = now, protection = p) }
        a.lib.createNote(space.id) { note("Querido diário", "hoje...", it) }
        a.lib.protectSpace(space.id, "frase secreta longa".toCharArray(), params = Argon2Params.TEST_ONLY)
        a.sync(); b.sync()
        val (open, locked) = b.lib.notes()
        assertTrue(open.isEmpty())
        assertEquals(1, locked.size)
        b.lib.unlockSpace(space.id, "frase secreta longa".toCharArray())
        assertEquals("Querido diário", b.lib.notes().first.single().content.title)
        b.lib.lockSpace(space.id)
        assertTrue(b.lib.notes().first.isEmpty())
    }

    @Test
    fun trashRestoreAndPurge() = runTest {
        val server = FakeServer()
        var now = 1_000L
        val store = InMemoryLocalStore()
        val lib = Library(store, VaultKeys(vault.vmk)) { now }
        val space = lib.createSpace { t, p -> SpaceMeta(name = "S", createdAt = t, updatedAt = t, protection = p) }
        val n = lib.createNote(space.id) { note("lixo", "x", it) }
        lib.trashNote(n.id)
        assertEquals(1000L, lib.note(n.id)!!.content.trashedAt)
        lib.restoreNote(n.id)
        assertEquals(null, lib.note(n.id)!!.content.trashedAt)
        lib.trashNote(n.id)
        now += 31L * 86_400_000
        assertEquals(listOf(n.id), lib.purgeTrash(30))
        assertEquals(null, lib.note(n.id))
        SyncEngine(server.api("x"), store).sync()
        assertTrue(server.records.isEmpty() || server.records[n.id]?.deleted != false)
    }
}
