package app.anots.android.ui.main

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SpaceDashboard
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.anots.android.AppContainer
import app.anots.android.ui.editor.NoteEditorScreen
import app.anots.android.ui.home.FavoritesScreen
import app.anots.android.ui.home.HomeScreen
import app.anots.android.ui.home.SearchScreen
import app.anots.android.ui.notes.NoteTypeSheet
import app.anots.android.ui.notes.SpacePickerDialog
import app.anots.android.ui.settings.AccountScreen
import app.anots.android.ui.settings.AppearanceScreen
import app.anots.android.ui.settings.ArchiveScreen
import app.anots.android.ui.settings.DevicesScreen
import app.anots.android.ui.settings.SecurityScreen
import app.anots.android.ui.settings.SettingsScreen
import app.anots.android.ui.settings.StorageScreen
import app.anots.android.ui.settings.SyncScreen
import app.anots.android.ui.settings.TrashScreen
import app.anots.android.ui.spaces.SpaceEditScreen
import app.anots.android.ui.spaces.SpaceScreen
import app.anots.android.ui.spaces.SpacesScreen
import app.anots.android.ui.theme.AppBackground
import app.anots.core.model.Block
import app.anots.core.model.NoteContent
import app.anots.core.model.NoteType
import app.anots.core.vault.Library
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.util.UUID

object Routes {
    const val HOME = "home"
    const val SPACES = "spaces"
    const val FAVORITES = "favorites"
    const val SEARCH = "search"
    const val SETTINGS = "settings"
    const val SPACE = "space/{id}"
    const val SPACE_EDIT = "space-edit/{id}"
    const val NOTE = "note/{id}"
    const val TRASH = "trash"
    const val ARCHIVE = "archive"
    const val DEVICES = "devices"
    const val SYNC = "sync"
    const val SECURITY = "security"
    const val APPEARANCE = "appearance"
    const val ACCOUNT = "account"
    const val STORAGE = "storage"
    fun space(id: String) = "space/$id"
    fun spaceEdit(id: String) = "space-edit/$id"
    fun note(id: String) = "note/$id"
}

/** Shared handles for screens inside the unlocked area. */
class MainCtx(
    val c: AppContainer,
    val lib: Library,
    val nav: NavHostController,
    val snackbar: SnackbarHostState,
    val newNote: (spaceId: String?) -> Unit,
)

val LocalMain = staticCompositionLocalOf<MainCtx> { error("no MainCtx") }

private data class Tab(val route: String, val label: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)

private val tabs = listOf(
    Tab(Routes.HOME, "Início", Icons.Outlined.Home),
    Tab(Routes.SPACES, "Espaços", Icons.Outlined.SpaceDashboard),
    Tab(Routes.FAVORITES, "Favoritos", Icons.Outlined.Star),
    Tab(Routes.SEARCH, "Pesquisa", Icons.Outlined.Search),
    Tab(Routes.SETTINGS, "Ajustes", Icons.Outlined.Settings),
)

/** Builds the initial blocks for each note type. */
fun starterContent(type: NoteType, now: Long): NoteContent {
    val id = { UUID.randomUUID().toString() }
    val blocks: List<Block> = when (type) {
        NoteType.FREE, NoteType.VISUAL, NoteType.JOURNAL -> listOf(Block.Paragraph(id()))
        NoteType.CHECKLIST -> listOf(Block.Check(id()))
        NoteType.LIST -> listOf(Block.Bullet(id()))
        NoteType.TABLE -> listOf(Block.Table(id(), listOf(listOf("", "", ""), listOf("", "", ""), listOf("", "", ""))), Block.Paragraph(id()))
        NoteType.CODE -> listOf(Block.Code(id()), Block.Paragraph(id()))
    }
    val title = if (type == NoteType.JOURNAL) java.text.DateFormat.getDateInstance(java.text.DateFormat.LONG).format(java.util.Date(now)) else ""
    return NoteContent(type = type, title = title, blocks = blocks, createdAt = now, updatedAt = now,
        journalDate = if (type == NoteType.JOURNAL) LocalDate.now().toString() else null)
}

@Composable
fun MainScaffold(c: AppContainer, lib: Library) {
    val nav = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val snap by rememberLibrary(c, lib)
    var pendingSpace by remember { mutableStateOf<String?>(null) }
    var typeSheet by remember { mutableStateOf(false) }
    var pickSpaceFor by remember { mutableStateOf<NoteType?>(null) }

    fun create(spaceId: String, type: NoteType) {
        scope.launch {
            runCatching { lib.createNote(spaceId) { now -> starterContent(type, now) } }
                .onSuccess { nav.navigate(Routes.note(it.id)) }
                .onFailure { snackbar.showSnackbar("Desbloqueie o espaço antes de criar notas nele.") }
        }
    }

    val ctx = remember(lib) {
        MainCtx(c, lib, nav, snackbar) { spaceId ->
            pendingSpace = spaceId
            typeSheet = true
        }
    }

    if (typeSheet) {
        NoteTypeSheet(onPick = { type ->
            typeSheet = false
            val sid = pendingSpace
            if (sid != null) create(sid, type) else pickSpaceFor = type
        }, onDismiss = { typeSheet = false })
    }
    pickSpaceFor?.let { type ->
        val s = snap
        if (s != null) {
            val usable = s.visibleSpaces.filter { !it.isProtected || it.id in s.unlockedSpaces }
            if (usable.size == 1) {
                pickSpaceFor = null
                create(usable.first().id, type)
            } else {
                SpacePickerDialog("Em qual espaço?", s.visibleSpaces, s.unlockedSpaces + s.visibleSpaces.filter { !it.isProtected }.map { it.id },
                    onPick = { pickSpaceFor = null; create(it.id, type) }, onDismiss = { pickSpaceFor = null })
            }
        }
    }

    val backStack by nav.currentBackStackEntryAsState()
    val route = backStack?.destination?.route
    val isTab = tabs.any { it.route == route }
    val wide = LocalConfiguration.current.screenWidthDp >= 720

    CompositionLocalProvider(LocalMain provides ctx) {
        AppBackground {
            Row(Modifier.fillMaxSize()) {
                if (wide && isTab) {
                    NavigationRail(containerColor = androidx.compose.ui.graphics.Color.Transparent) {
                        tabs.forEach { t ->
                            NavigationRailItem(selected = route == t.route, onClick = { navigateTab(nav, t.route) },
                                icon = { Icon(t.icon, contentDescription = null) }, label = { Text(t.label) })
                        }
                    }
                }
                Scaffold(
                    containerColor = androidx.compose.ui.graphics.Color.Transparent,
                    snackbarHost = { SnackbarHost(snackbar) },
                    floatingActionButton = {
                        if (isTab && route != Routes.SETTINGS) {
                            ExtendedFloatingActionButton(
                                onClick = { pendingSpace = null; typeSheet = true },
                                icon = { Icon(Icons.Outlined.Add, contentDescription = null) },
                                text = { Text("Nova nota") },
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    },
                    bottomBar = {
                        if (isTab && !wide) {
                            NavigationBar(containerColor = app.anots.android.ui.theme.LocalGlass.current.glassStrong) {
                                tabs.forEach { t ->
                                    NavigationBarItem(selected = route == t.route, onClick = { navigateTab(nav, t.route) },
                                        icon = { Icon(t.icon, contentDescription = null) }, label = { Text(t.label) })
                                }
                            }
                        }
                    },
                ) { pad ->
                    Box(Modifier.padding(pad)) {
                        val s = snap
                        NavHost(nav, startDestination = Routes.HOME) {
                            composable(Routes.HOME) { if (s != null) HomeScreen(s) }
                            composable(Routes.SPACES) { if (s != null) SpacesScreen(s) }
                            composable(Routes.FAVORITES) { if (s != null) FavoritesScreen(s) }
                            composable(Routes.SEARCH) { if (s != null) SearchScreen(s) }
                            composable(Routes.SETTINGS) { SettingsScreen() }
                            composable(Routes.SPACE, listOf(navArgument("id") { type = NavType.StringType })) {
                                if (s != null) SpaceScreen(s, it.arguments?.getString("id")!!)
                            }
                            composable(Routes.SPACE_EDIT, listOf(navArgument("id") { type = NavType.StringType })) {
                                if (s != null) SpaceEditScreen(s, it.arguments?.getString("id")!!)
                            }
                            composable(Routes.NOTE, listOf(navArgument("id") { type = NavType.StringType })) {
                                NoteEditorScreen(it.arguments?.getString("id")!!, s)
                            }
                            composable(Routes.TRASH) { if (s != null) TrashScreen(s) }
                            composable(Routes.ARCHIVE) { if (s != null) ArchiveScreen(s) }
                            composable(Routes.DEVICES) { DevicesScreen() }
                            composable(Routes.SYNC) { SyncScreen() }
                            composable(Routes.SECURITY) { SecurityScreen() }
                            composable(Routes.APPEARANCE) { AppearanceScreen() }
                            composable(Routes.ACCOUNT) { AccountScreen() }
                            composable(Routes.STORAGE) { StorageScreen() }
                        }
                    }
                }
            }
        }
    }
}

private fun navigateTab(nav: NavHostController, route: String) {
    nav.navigate(route) {
        popUpTo(Routes.HOME) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
