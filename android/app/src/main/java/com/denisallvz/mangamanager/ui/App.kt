package com.denisallvz.mangamanager.ui

import androidx.compose.foundation.background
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
    fun badge(t: Tab) = when (t) {
        Tab.UPDATES -> newCount
        Tab.DOWNLOADS -> tasks.size
        else -> 0
    }

    val content: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            when (tab) {
                Tab.LIBRARY -> LibraryScreen(sharedLink, openManga, openReader)
                Tab.UPDATES -> UpdatesScreen(openManga, openReader)
                Tab.DOWNLOADS -> DownloadsScreen()
                Tab.FRIENDS -> FriendsScreen(openManga)
                Tab.SETTINGS -> SettingsScreen()
            }
        }
    }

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
                                icon = { TabIcon(t, badge(t)) }, label = { Text(t.label) },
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
                            icon = { TabIcon(t, badge(t)) }, label = { Text(t.label) },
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
