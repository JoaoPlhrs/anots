package app.anots.android

import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import app.anots.android.session.ThemeMode
import app.anots.android.ui.editor.NoteEditorScreen
import app.anots.android.ui.main.LocalMain
import app.anots.android.ui.main.MainCtx
import app.anots.android.ui.main.starterContent
import app.anots.android.ui.theme.AnotsTheme
import app.anots.core.crypto.Bytes
import app.anots.core.crypto.VaultKeys
import app.anots.core.model.Block
import app.anots.core.model.NoteType
import app.anots.core.model.SpaceMeta
import app.anots.core.vault.Library
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

/**
 * Renders the real editor (Compose + Room + encryption) on the JVM with Robolectric and drives it
 * like a user: types a title and text, uses the toolbar and checks what was saved encrypted.
 */
@RunWith(RobolectricTestRunner::class)
class EditorUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun typeFormatAndAutosave() {
        val app = ApplicationProvider.getApplicationContext<AnotsApp>()
        val c = app.container
        val lib = Library(c.store, VaultKeys(Bytes.random(32)))
        val (spaceId, noteId) = runBlocking {
            val s = lib.createSpace { now, p -> SpaceMeta(name = "Teste", createdAt = now, updatedAt = now, protection = p) }
            s.id to lib.createNote(s.id) { now -> starterContent(NoteType.FREE, now) }.id
        }

        compose.setContent {
            val nav = rememberNavController()
            CompositionLocalProvider(LocalMain provides MainCtx(c, lib, nav, SnackbarHostState()) {}) {
                AnotsTheme(ThemeMode.LIGHT, 0xFF4F7CFF) { NoteEditorScreen(noteId, null) }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size >= 2 }

        val fields = compose.onAllNodes(hasSetTextAction())
        fields[0].performTextInput("Lista de compras")
        fields[1].performClick()
        fields[1].performTextInput("Pão")
        // Toolbar: turn the paragraph into a checklist item, then Enter adds another item.
        compose.onNode(hasContentDescription("Checklist")).performScrollTo().performClick()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput("\nLeite")
        compose.waitForIdle()

        runCatching {
            compose.waitUntil(10_000) { runBlocking { lib.note(noteId)?.content?.blocks?.count { it is Block.Check } == 2 } }
        }.onFailure { error("saved: " + runBlocking { lib.note(noteId)?.content }) }
        val saved = runBlocking { lib.note(noteId)!! }
        assertEquals("Lista de compras", saved.content.title)
        val checks = saved.content.blocks.filterIsInstance<Block.Check>()
        assertEquals(listOf("Pão", "Leite"), checks.map { it.text })
        assertEquals(spaceId, saved.spaceId)

        // Stored record is ciphertext only.
        val raw = runBlocking { c.store.get(noteId)!!.payload!! }
        assertTrue("Lista" !in raw && "Leite" !in raw)
    }

    @Test
    fun undoRestoresPreviousText() {
        val app = ApplicationProvider.getApplicationContext<AnotsApp>()
        val c = app.container
        val lib = Library(c.store, VaultKeys(Bytes.random(32)))
        val noteId = runBlocking {
            val s = lib.createSpace { now, p -> SpaceMeta(name = "T", createdAt = now, updatedAt = now, protection = p) }
            lib.createNote(s.id) { now -> starterContent(NoteType.FREE, now) }.id
        }
        compose.setContent {
            val nav = rememberNavController()
            CompositionLocalProvider(LocalMain provides MainCtx(c, lib, nav, SnackbarHostState()) {}) {
                AnotsTheme(ThemeMode.DARK, 0xFF8E6CFF) { NoteEditorScreen(noteId, null) }
            }
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size >= 2 }
        val body = compose.onAllNodes(hasSetTextAction())[1]
        body.performClick()
        body.performTextInput("primeiro")
        compose.mainClock.advanceTimeBy(1_000)
        Thread.sleep(900)
        compose.onAllNodes(hasSetTextAction())[1].performTextInput(" segundo")
        compose.onNode(hasContentDescription("Desfazer")).performClick()
        compose.waitUntil(10_000) {
            runBlocking { (lib.note(noteId)?.content?.blocks?.firstOrNull() as? Block.Paragraph)?.text == "primeiro" }
        }
        assertIs<Block.Paragraph>(runBlocking { lib.note(noteId)!!.content.blocks.first() })
    }
}
