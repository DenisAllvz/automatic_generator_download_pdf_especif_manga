package com.denisallvz.mangamanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CollectionsBookmark
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Group
import androidx.compose.material.icons.outlined.NewReleases
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Arrangement
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.denisallvz.mangamanager.data.Downloads
import com.denisallvz.mangamanager.data.Library

enum class Tab(val key: String, val label: String, val icon: ImageVector) {
    LIBRARY("library", "Biblioteca", Icons.Outlined.CollectionsBookmark),
    UPDATES("updates", "Novidades", Icons.Outlined.NewReleases),
    DOWNLOADS("downloads", "Downloads", Icons.Outlined.Download),
    FRIENDS("friends", "Amigos", Icons.Outlined.Group),
    SETTINGS("settings", "Ajustes", Icons.Outlined.Settings),
}

@Composable
fun App(activity: MainActivity) {
    val nav = rememberNavController()
    var tab by rememberSaveable { mutableStateOf(Tab.LIBRARY) }
    val requested by activity.requestedTab
    LaunchedEffect(requested) {
        requested?.let { key ->
            Tab.entries.firstOrNull { it.key == key }?.let { tab = it; nav.popBackStack("home", false) }
            activity.requestedTab.value = null
        }
    }
    val context = androidx.compose.ui.platform.LocalContext.current
    val chapterRequest by activity.requestedChapter
    LaunchedEffect(chapterRequest) {
        val (url, mangaId, chapterId) = chapterRequest ?: return@LaunchedEffect
        activity.requestedChapter.value = null
        openSharedChapter(context, url, mangaId, chapterId) { m, c -> nav.navigate("reader/$m/$c") }
    }
    NavHost(nav, startDestination = "home", modifier = Modifier.fillMaxSize().background(Ink.bg)) {
        composable("home") {
            Home(tab, onTab = { tab = it }, sharedLink = activity.sharedLink, openManga = { nav.navigate("manga/$it") },
                openReader = { m, c -> nav.navigate("reader/$m/$c") })
        }
        composable("manga/{id}", arguments = listOf(navArgument("id") { type = NavType.StringType })) { entry ->
            MangaScreen(entry.arguments!!.getString("id")!!, onBack = { nav.popBackStack() },
                openReader = { m, c -> nav.navigate("reader/$m/$c") })
        }
        composable("reader/{manga}/{chapter}", arguments = listOf(
            navArgument("manga") { type = NavType.StringType }, navArgument("chapter") { type = NavType.StringType },
        )) { entry ->
            ReaderScreen(entry.arguments!!.getString("manga")!!, entry.arguments!!.getString("chapter")!!,
                onClose = { nav.popBackStack() },
                openChapter = { m, c -> nav.navigate("reader/$m/$c") { popUpTo("reader/{manga}/{chapter}") { inclusive = true } } })
        }
    }
}

@Composable
private fun Home(
    tab: Tab, onTab: (Tab) -> Unit, sharedLink: androidx.compose.runtime.MutableState<String?>,
    openManga: (String) -> Unit, openReader: (String, String) -> Unit,
) {
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val newCount = mangas.sumOf { it.newCount }
    val events by com.denisallvz.mangamanager.data.Community.events.collectAsStateWithLifecycle()
    val seenAt by com.denisallvz.mangamanager.data.Community.seenAt.collectAsStateWithLifecycle()
    val unseen = events.count { it.createdAt > seenAt && it.uid != com.denisallvz.mangamanager.data.Community.myUid }
    fun badge(t: Tab) = when (t) {
        Tab.UPDATES -> newCount
        Tab.DOWNLOADS -> tasks.size
        Tab.FRIENDS -> unseen
        else -> 0
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            when (tab) {
                Tab.LIBRARY -> LibraryScreen(sharedLink, openManga, openReader)
                Tab.UPDATES -> UpdatesScreen(openManga, openReader)
                Tab.DOWNLOADS -> DownloadsScreen()
                Tab.FRIENDS -> FriendsScreen(openManga, openReader)
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }

    UpdatePrompt()
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink.bg).safeDrawingPadding()) {
        if (maxWidth >= 600.dp) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(containerColor = Ink.surface, modifier = Modifier.fillMaxHeight(), header = {
                    Box(Modifier.padding(top = 12.dp, bottom = 20.dp).size(44.dp)
                        .background(Ink.accent, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                        Text("M", color = Ink.onAccent, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp)
                    }
                }) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Tab.entries.forEach { t ->
                            NavigationRailItem(
                                selected = tab == t, onClick = { onTab(t) },
                                icon = { TabIcon(t, badge(t)) }, label = { Text(t.label, maxLines = 1, softWrap = false, fontSize = (11f / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)).sp) },
                                colors = NavigationRailItemDefaults.colors(indicatorColor = Ink.accentSoft,
                                    selectedIconColor = Ink.accent, selectedTextColor = Ink.accent,
                                    unselectedIconColor = Ink.muted, unselectedTextColor = Ink.muted),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                content(Modifier.weight(1f).fillMaxHeight())
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                content(Modifier.weight(1f))
                NavigationBar(containerColor = Ink.surface) {
                    Tab.entries.forEach { t ->
                        NavigationBarItem(selected = tab == t, onClick = { onTab(t) },
                            icon = { TabIcon(t, badge(t)) }, label = { Text(t.label, maxLines = 1, softWrap = false, fontSize = (11f / maxOf(1f, androidx.compose.ui.platform.LocalDensity.current.fontScale)).sp) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = Ink.accentSoft,
                                selectedIconColor = Ink.accent, selectedTextColor = Ink.accent,
                                unselectedIconColor = Ink.muted, unselectedTextColor = Ink.muted))
                    }
                }
            }
        }
    }
}

@Composable
private fun TabIcon(t: Tab, count: Int) {
    if (count > 0) BadgedBox(badge = { Badge(containerColor = Ink.accent, contentColor = Ink.onAccent) { Text("$count") } }) {
        Icon(t.icon, t.label)
    } else Icon(t.icon, t.label)
}

/** Ao abrir o app, procura versão nova no GitHub (no máximo a cada 12 h) e oferece atualizar. */
@Composable
private fun UpdatePrompt() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val state by com.denisallvz.mangamanager.data.AppUpdate.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { com.denisallvz.mangamanager.data.AppUpdate.check(context, auto = true) }
    var hidden by rememberSaveable { mutableStateOf<String?>(null) }
    when (val s = state) {
        is com.denisallvz.mangamanager.data.AppUpdate.State.Available -> if (hidden != s.release.version) UpdateDialog(
            s.release, onLater = { hidden = s.release.version },
            onUpdate = { scope.launch { com.denisallvz.mangamanager.data.AppUpdate.downloadAndInstall(context, s.release) } })
        is com.denisallvz.mangamanager.data.AppUpdate.State.Downloading -> androidx.compose.material3.AlertDialog(
            onDismissRequest = {}, confirmButton = {}, containerColor = Ink.surface,
            title = { Text("Baixando a versão ${s.release.version}") },
            text = {
                Column {
                    androidx.compose.material3.LinearProgressIndicator(
                        progress = { if (s.total > 0) s.done / s.total.toFloat() else 0f }, color = Ink.accent,
                        modifier = Modifier.padding(vertical = 8.dp))
                    Text("${formatBytes(s.done)} de ${formatBytes(s.total)}", color = Ink.muted, fontSize = 13.sp)
                }
            })
        else -> {}
    }
}

@Composable
fun UpdateDialog(release: com.denisallvz.mangamanager.data.AppUpdate.Release, onLater: () -> Unit, onUpdate: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val needsPermission = !com.denisallvz.mangamanager.data.AppUpdate.canInstall(context)
    androidx.compose.material3.AlertDialog(onDismissRequest = onLater, containerColor = Ink.surface,
        title = { Text("Versão ${release.version} disponível") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Você está na ${com.denisallvz.mangamanager.data.AppUpdate.currentVersion(context)}. A atualização instala por cima e mantém a biblioteca e os capítulos baixados.",
                    color = Ink.muted, fontSize = 13.sp)
                if (release.notes.isNotBlank()) Text(release.notes.take(1500), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                if (needsPermission) Text("Na primeira vez o Android pede para permitir que o Manga Manager instale apps. Permita, volte e toque em Atualizar de novo.",
                    color = Ink.warning, fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = { androidx.compose.material3.Button(onClick = onUpdate) { Text("Atualizar agora") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onLater) { Text("Depois") } })
}


/** Abre um capítulo vindo da comunidade; se a obra não está na biblioteca, adiciona antes. */
suspend fun openSharedChapter(context: android.content.Context, url: String, mangaId: String, chapterId: String,
                              openReader: (String, String) -> Unit) {
    var manga = Library.manga(mangaId) ?: Library.mangaByUrl(url)
    if (manga == null && url.isNotBlank()) {
        android.widget.Toast.makeText(context, "Adicionando a obra à sua biblioteca…", android.widget.Toast.LENGTH_SHORT).show()
        manga = runCatching { com.denisallvz.mangamanager.data.Updater.add(context, url) }.getOrNull()
    }
    if (manga == null) {
        android.widget.Toast.makeText(context, "Não consegui abrir esse capítulo", android.widget.Toast.LENGTH_LONG).show(); return
    }
    val chapter = manga.chapters.firstOrNull { it.id == chapterId } ?: manga.chapters.firstOrNull()
    if (chapter != null) openReader(manga.id, chapter.id)
}
