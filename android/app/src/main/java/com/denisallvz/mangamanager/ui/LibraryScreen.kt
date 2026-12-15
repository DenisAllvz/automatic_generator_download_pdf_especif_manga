package com.denisallvz.mangamanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Manga
import com.denisallvz.mangamanager.data.Updater
import com.denisallvz.mangamanager.work.Jobs
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(sharedLink: MutableState<String?>, openManga: (String) -> Unit, openReader: (String, String) -> Unit) {
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val check by Updater.progress.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var adding by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    val shared by sharedLink
    LaunchedEffect(shared) { if (shared != null) adding = true }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Biblioteca", when {
            check.running -> "Verificando ${check.done + 1} de ${check.total}: ${check.current}"
            mangas.isEmpty() -> "Nenhuma obra ainda"
            else -> "${mangas.size} obra(s) · ${mangas.sumOf { it.downloadedCount }} capítulo(s) no aparelho"
        }) {
            FilledTonalIconButton(onClick = { Jobs.checkNow(context) }, enabled = !check.running && mangas.isNotEmpty()) {
                if (check.running) SmallSpinner() else Icon(Icons.Outlined.Refresh, "Verificar capítulos novos")
            }
            Button(onClick = { adding = true }) {
                Icon(Icons.Outlined.Add, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Adicionar obra")
            }
        }

        if (mangas.isEmpty()) {
            EmptyState("Sua biblioteca está vazia",
                "Cole o link de uma obra do MangaLivre, FlorManga ou MangaDex.\nDica: no navegador, use Compartilhar → Manga Manager.") {
                Button(onClick = { adding = true }) { Text("Adicionar primeira obra") }
            }
        } else {
            if (mangas.size > 6) OutlinedTextField(query, { query = it }, singleLine = true,
                leadingIcon = { Icon(Icons.Outlined.Search, null) }, placeholder = { Text("Buscar na biblioteca") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp))
            val reading = mangas.filter { it.lastReadAt > 0 && it.continueChapter != null }.sortedByDescending { it.lastReadAt }
            val shown = mangas.filter { query.isBlank() || it.title.contains(query, ignoreCase = true) }
                .sortedWith(compareByDescending<Manga> { it.newCount > 0 }.thenByDescending { maxOf(it.lastReadAt, it.addedAt) })
            LazyVerticalGrid(GridCells.Adaptive(150.dp), contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                if (reading.isNotEmpty() && query.isBlank()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Column {
                            Text("Continuar lendo", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(vertical = 8.dp))
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                items(reading.take(10), key = { it.id }) { m -> ContinueCard(m) { c -> openReader(m.id, c) } }
                            }
                            Text("Todas as obras", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.padding(top = 20.dp))
                        }
                    }
                }
                items(shown, key = { it.id }) { m -> MangaCard(m) { openManga(m.id) } }
            }
        }
    }

    if (adding) AddDialog(initial = shared.orEmpty(), onDismiss = { adding = false; sharedLink.value = null },
        onAdded = { adding = false; sharedLink.value = null; openManga(it) })
}

@Composable
private fun MangaCard(m: Manga, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box {
            Cover(m, Modifier.fillMaxWidth().aspectRatio(0.7f))
            Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (m.newCount > 0) Pill("${m.newCount} novo${if (m.newCount > 1) "s" else ""}", Ink.onAccent, Ink.accent)
                if (m.downloadedCount > 0) Pill("${m.downloadedCount} ⬇", Ink.text, Ink.bg.copy(alpha = .8f))
            }
        }
        Spacer(Modifier.height(8.dp))
        TitleText(m.title)
        Text(if (m.unread == 0) "Tudo lido" else "${m.unread} não lido(s) de ${m.chapters.size}",
            color = if (m.lastError.isNotBlank()) Ink.warning else Ink.muted, fontSize = 12.sp)
    }
}

@Composable
private fun ContinueCard(m: Manga, onRead: (String) -> Unit) {
    val chapter = m.continueChapter ?: return
    Row(Modifier.width(300.dp).background(Ink.surface, RoundedCornerShape(12.dp)).clickable { onRead(chapter.id) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Cover(m, Modifier.size(56.dp, 78.dp), corner = 8)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            TitleText(m.title, lines = 1)
            Text(chapter.title, color = Ink.muted, fontSize = 12.sp, maxLines = 1)
            if (chapter.lastPage > 0 && chapter.pageCount > 0)
                Text("Página ${chapter.lastPage + 1} de ${chapter.pageCount}", color = Ink.accent, fontSize = 12.sp)
        }
        Icon(Icons.Outlined.PlayArrow, "Ler", tint = Ink.accent)
    }
}

@Composable
fun AddDialog(initial: String, onDismiss: () -> Unit, onAdded: (String) -> Unit) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(initial) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Adicionar obra") },
        text = {
            Column {
                Text("Cole o link da página da obra (ou de um capítulo). A biblioteca guarda a lista de capítulos e você escolhe o que baixar.",
                    color = Ink.muted, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(url, { url = it; error = "" }, singleLine = true, enabled = !busy,
                    placeholder = { Text("https://…") }, modifier = Modifier.fillMaxWidth())
                if (url.isBlank()) TextButton(onClick = { clipboard.getText()?.text?.let { url = it.trim() } }) { Text("Colar da área de transferência") }
                if (busy) Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    SmallSpinner(); Spacer(Modifier.width(10.dp)); Text("Lendo a obra e os capítulos…", color = Ink.muted)
                }
                if (error.isNotBlank()) Text(error, color = Ink.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
        },
        confirmButton = {
            Button(enabled = !busy && url.isNotBlank(), onClick = {
                busy = true; error = ""
                scope.launch {
                    try { onAdded(Updater.add(context, url).id) } catch (e: Exception) { error = e.message ?: "Falha ao ler o link." }
                    busy = false
                }
            }) { Text("Adicionar") }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !busy) { Text("Cancelar") } },
        containerColor = Ink.surface,
    )
}
