package com.denisallvz.mangamanager.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.denisallvz.mangamanager.data.Chapter
import com.denisallvz.mangamanager.data.Downloads
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Manga
import com.denisallvz.mangamanager.data.PdfExport
import com.denisallvz.mangamanager.data.ReadingMode
import com.denisallvz.mangamanager.data.TaskState
import com.denisallvz.mangamanager.data.Updater
import kotlinx.coroutines.launch

private enum class Filter(val label: String) { ALL("Todos"), UNREAD("Não lidos"), DOWNLOADED("Baixados") }

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MangaScreen(id: String, onBack: () -> Unit, openReader: (String, String) -> Unit) {
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    val manga = mangas.firstOrNull { it.id == id }
    if (manga == null) { androidx.compose.runtime.LaunchedEffect(Unit) { onBack() }; return }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var newestFirst by rememberSaveable { mutableStateOf(true) }
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var refreshing by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var chooseMode by remember { mutableStateOf(false) }
    var recommend by remember { mutableStateOf(false) }
    val inGroup = com.denisallvz.mangamanager.data.Community.group.collectAsState().value != null
    var pdfChapter by remember { mutableStateOf<Chapter?>(null) }
    val taskById = tasks.associateBy { it.chapterId }

    val exportPdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
        val chapter = pdfChapter ?: return@rememberLauncherForActivityResult
        if (uri != null) scope.launch {
            val ok = runCatching { PdfExport.export(context, manga.id, chapter.id, uri) }.isSuccess
            Toast.makeText(context, if (ok) "PDF salvo" else "Não foi possível gerar o PDF", Toast.LENGTH_SHORT).show()
        }
    }

    val chapters = manga.chapters.let { if (newestFirst) it.reversed() else it }.filter {
        when (filter) { Filter.ALL -> true; Filter.UNREAD -> !it.read; Filter.DOWNLOADED -> it.downloaded }
    }

    Column(Modifier.fillMaxSize().background(Ink.bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar") }
            Spacer(Modifier.weight(1f))
            IconButton(enabled = !refreshing, onClick = {
                refreshing = true
                scope.launch {
                    val n = Updater.refresh(context, manga)
                    refreshing = false
                    val err = Library.manga(manga.id)?.lastError.orEmpty()
                    Toast.makeText(context, if (err.isNotBlank()) err else if (n == 0) "Nenhum capítulo novo" else "$n capítulo(s) novo(s)", Toast.LENGTH_SHORT).show()
                }
            }) { if (refreshing) SmallSpinner() else Icon(Icons.Outlined.Refresh, "Verificar capítulos novos") }
            IconButton(onClick = {
                if (inGroup) recommend = true
                else Toast.makeText(context, "Entre num grupo na aba Amigos para compartilhar obras.", Toast.LENGTH_LONG).show()
            }) { Icon(androidx.compose.material.icons.Icons.Outlined.Share, "Compartilhar com o grupo") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Mais opções") }
                DropdownMenu(menu, { menu = false }) {
                    if (inGroup) DropdownMenuItem(text = { Text("Compartilhar com o grupo…") }, onClick = { menu = false; recommend = true })
                    DropdownMenuItem(text = { Text("Modo de leitura…") }, onClick = { menu = false; chooseMode = true })
                    DropdownMenuItem(text = { Text("Marcar tudo como lido") }, onClick = {
                        menu = false; Library.update(manga.id) { m -> m.copy(chapters = m.chapters.map { it.copy(read = true, isNew = false) }) }
                    })
                    DropdownMenuItem(text = { Text("Marcar tudo como não lido") }, onClick = {
                        menu = false; Library.update(manga.id) { m -> m.copy(chapters = m.chapters.map { it.copy(read = false, lastPage = 0) }) }
                    })
                    DropdownMenuItem(text = { Text(if (manga.checkUpdates) "Não verificar na checagem semanal" else "Incluir na checagem semanal") }, onClick = {
                        menu = false; Library.update(manga.id) { it.copy(checkUpdates = !it.checkUpdates) }
                    })
                    DropdownMenuItem(text = { Text("Apagar capítulos baixados") }, onClick = {
                        menu = false; manga.chapters.filter { it.downloaded }.forEach { Library.deleteChapterFiles(manga.id, it.id) }
                    })
                    HorizontalDivider()
                    DropdownMenuItem(text = { Text("Remover da biblioteca", color = Ink.danger) }, onClick = { menu = false; confirmRemove = true })
                }
            }
        }

        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = 32.dp)) {
            item { MangaHeader(manga, openReader, tasks.count { it.mangaId == manga.id }) }
            item {
                Text("${manga.chapters.size} capítulos", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 20.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(androidx.compose.foundation.rememberScrollState()).padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Filter.entries.forEach { f ->
                        FilterChip(selected = filter == f, onClick = { filter = f }, label = { Text(f.label, softWrap = false) },
                            modifier = Modifier.padding(end = 6.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Ink.accentSoft, selectedLabelColor = Ink.accent))
                    }
                    IconButton(onClick = { newestFirst = !newestFirst }) {
                        Icon(Icons.AutoMirrored.Outlined.Sort, if (newestFirst) "Mais novos primeiro" else "Mais antigos primeiro")
                    }
                }
            }
            items(chapters, key = { it.id }) { c ->
                ChapterRow(manga, c, taskById[c.id]?.let { t -> Triple(t.state, t.done, t.total) },
                    onOpen = { openReader(manga.id, c.id) },
                    onDownload = { Downloads.enqueue(context, manga.id, listOf(c.id)) },
                    onExportPdf = { pdfChapter = c; exportPdf.launch("${manga.title} - ${c.title}.pdf") })
                HorizontalDivider(color = Ink.border)
            }
        }
    }

    if (confirmRemove) AlertDialog(onDismissRequest = { confirmRemove = false },
        title = { Text("Remover \"${manga.title}\"?") },
        text = { Text("A obra sai da biblioteca e os ${manga.downloadedCount} capítulo(s) baixado(s) são apagados do tablet.") },
        confirmButton = { Button(onClick = { confirmRemove = false; Downloads.tasks.value.filter { it.mangaId == manga.id }.forEach { Downloads.cancel(it.chapterId) }; Library.remove(manga.id); onBack() }) { Text("Remover") } },
        dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancelar") } }, containerColor = Ink.surface)

    if (recommend) RecommendDialog(manga) { recommend = false }

    if (chooseMode) AlertDialog(onDismissRequest = { chooseMode = false }, title = { Text("Modo de leitura desta obra") },
        text = {
            Column {
                val current = manga.readingMode
                ModeOption("Padrão do app (${Library.settings.value.readingMode.label})", current == null) {
                    Library.update(manga.id) { it.copy(readingMode = null) }; chooseMode = false
                }
                ReadingMode.entries.forEach { mode ->
                    ModeOption(mode.label, current == mode) { Library.update(manga.id) { it.copy(readingMode = mode) }; chooseMode = false }
                }
            }
        }, confirmButton = {}, containerColor = Ink.surface)
}

/** Compartilha a obra (capa, nome e link) com amigos escolhidos ou com o grupo todo. */
@Composable
private fun RecommendDialog(manga: Manga, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val C = com.denisallvz.mangamanager.data.Community
    val members = C.members.collectAsState().value.filter { it.uid != C.myUid }
    var note by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var chosen by remember { mutableStateOf(setOf<String>()) }
    AlertDialog(onDismissRequest = onDone, title = { Text("Compartilhar ${manga.title}") },
        text = {
            Column(Modifier.verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text("Quem recebe vê a capa e adiciona a obra com um toque. Só quem você escolher é avisado.",
                    color = Ink.muted, fontSize = 13.sp)
                if (members.isEmpty()) Text("Ninguém mais no grupo ainda. Convide amigos na aba Amigos.", color = Ink.faint,
                    fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                members.forEach { p ->
                    Row(Modifier.fillMaxWidth().clickable { chosen = if (p.uid in chosen) chosen - p.uid else chosen + p.uid }
                        .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Checkbox(p.uid in chosen, { chosen = if (it) chosen + p.uid else chosen - p.uid })
                        Avatar(p.photo, p.name, 28)
                        Text("  ${p.name}", maxLines = 1)
                        if (p.library.any { it.url == manga.url }) Text("  · já tem", color = Ink.faint, fontSize = 12.sp)
                    }
                }
                if (members.size > 1) TextButton(onClick = { chosen = if (chosen.size == members.size) emptySet() else members.map { it.uid }.toSet() }) {
                    Text(if (chosen.size == members.size) "Desmarcar todos" else "Marcar todos")
                }
                androidx.compose.material3.OutlinedTextField(note, { note = it.take(300) }, minLines = 2,
                    placeholder = { Text("Por que vale a pena? (opcional)") }, modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
            }
        },
        confirmButton = {
            Button(enabled = !busy && chosen.isNotEmpty(), onClick = {
                busy = true
                scope.launch {
                    // Todos marcados = compartilha com o grupo (quem entrar depois também vê).
                    val to = if (chosen.size == members.size) emptyList() else chosen.toList()
                    val r = runCatching { C.recommend(manga, note, to) }
                    val msg = r.fold({ n -> when (n) { 0 -> "Você já tinha compartilhado com essas pessoas"; -1 -> "Compartilhado com o grupo"; else -> "Compartilhado com $n pessoa(s)" } },
                        { it.message ?: "Falhou" })
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    busy = false; onDone()
                }
            }) { Text("Compartilhar") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancelar") } }, containerColor = Ink.surface)
}

/** Estrelas de 1 a 5. Tocar na mesma nota de novo tira a nota. */
@Composable
fun StarRating(value: Int, size: Int = 28, onChange: (Int) -> Unit) {
    Row {
        (1..5).forEach { i ->
            Text(if (i <= value) "★" else "☆", color = if (i <= value) Ink.warning else Ink.faint, fontSize = size.sp,
                modifier = Modifier.clickable { onChange(if (i == value) 0 else i) }.padding(horizontal = 2.dp))
        }
    }
}

/** Sua nota para a obra e a média do grupo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GroupRating(mangaId: String, chapterId: String = "") {
    val C = com.denisallvz.mangamanager.data.Community
    if (C.group.collectAsState().value == null) return
    val ratings by C.ratings.collectAsState()
    val mine = C.myRating(ratings, mangaId, chapterId)
    val (avg, count) = C.average(ratings, mangaId, chapterId)
    FlowRow(verticalArrangement = Arrangement.Center) {
        StarRating(mine) { C.rate(mangaId, chapterId, it) }
        Text(if (count > 0) "  média do grupo ${"%.1f".format(avg)} ($count)" else "  sem notas no grupo",
            color = Ink.muted, fontSize = 12.sp, softWrap = false)
    }
}

@Composable
fun ModeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        androidx.compose.material3.RadioButton(selected = selected, onClick = onClick)
        Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MangaHeader(manga: Manga, openReader: (String, String) -> Unit, queued: Int) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    // Celular (tela estreita): capa menor ao lado do título e o resto empilhado em largura total.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
    val narrow = maxWidth < 560.dp
    val summary: @Composable () -> Unit = {
            Text(manga.title, fontSize = if (narrow) 20.sp else 26.sp, fontWeight = FontWeight.Bold,
                lineHeight = if (narrow) 24.sp else 30.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(manga.source.ifBlank { manga.url.substringAfter("//").substringBefore("/") }, color = Ink.muted, fontSize = 13.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            FlowRow(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill("${manga.unread} não lidos", Ink.text, Ink.raised)
                Pill("${manga.downloadedCount} baixados", Ink.text, Ink.raised)
                if (manga.newCount > 0) Pill("${manga.newCount} novos")
                if (!manga.checkUpdates) Pill("fora da checagem", Ink.warning, Ink.raised)
            }
    }
    val details: @Composable () -> Unit = {
            Text("Última verificação: ${formatDate(manga.lastChecked, "dd/MM/yyyy HH:mm")}", color = Ink.faint, fontSize = 12.sp,
                modifier = Modifier.padding(top = 8.dp))
            if (manga.lastError.isNotBlank()) Text(manga.lastError, color = Ink.warning, fontSize = 12.sp)
            if (manga.downloadBlocked) BlockedNotice(manga)
            Box(Modifier.padding(top = 6.dp)) { GroupRating(manga.id) }
            Spacer(Modifier.height(14.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                manga.continueChapter?.let { c ->
                    Button(onClick = { openReader(manga.id, c.id) }) {
                        Text(if (c.readAt > 0 || manga.chapters.any { it.read }) "Continuar · ${c.title}" else "Começar a ler", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                val unread = manga.chapters.filter { !it.read && !it.downloaded }
                if (!manga.downloadBlocked) OutlinedButton(enabled = unread.isNotEmpty(), onClick = { Downloads.enqueue(context, manga.id, unread.map { it.id }) }) {
                    Text("Baixar não lidos (${unread.size})")
                }
                val missing = manga.chapters.filter { !it.downloaded }
                if (!manga.downloadBlocked) OutlinedButton(enabled = missing.isNotEmpty(), onClick = { Downloads.enqueue(context, manga.id, missing.map { it.id }) }) {
                    Text("Baixar tudo")
                }
            }
            if (queued > 0) Text("$queued capítulo(s) na fila de download", color = Ink.accent, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
    }
    if (narrow) Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row {
            Cover(manga, Modifier.size(104.dp, 148.dp), corner = 10)
            Column(Modifier.weight(1f).padding(start = 14.dp)) { summary() }
        }
        Column(Modifier.fillMaxWidth().padding(top = 4.dp)) { details() }
    } else Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Cover(manga, Modifier.size(150.dp, 214.dp), corner = 12)
        Column(Modifier.weight(1f).padding(start = 20.dp)) { summary(); details() }
    }
    }
    if (manga.description.isNotBlank()) Text(manga.description, color = Ink.muted, fontSize = 14.sp,
        maxLines = if (expanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 16.dp).animateContentSize().clickable { expanded = !expanded })
}

/** Explica por que a obra não baixa e o que fazer. */
@Composable
private fun BlockedNotice(manga: Manga) {
    val context = LocalContext.current
    Column(Modifier.padding(top = 10.dp).fillMaxWidth()
        .background(Ink.warning.copy(alpha = .10f), androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
        .padding(12.dp)) {
        Text("Esta obra não pode ser baixada, só lida online", color = Ink.warning, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Text("O site ${manga.url.substringAfter("//").substringBefore("/")} usa uma verificação anti-robô que recusa os downloads " +
            "do app, e o app não força a passagem por essa proteção. Toque em um capítulo para ler online no leitor do app. " +
            "Se as páginas não carregarem, o botão de globo no topo do leitor abre a página do próprio site. " +
            "Para ter a obra salva no aparelho, adicione-a por outro site.",
            color = Ink.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        Text("Tentar baixar de novo", color = Ink.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(top = 8.dp).clickable {
                Library.update(manga.id) { it.copy(blockedReason = "") }
                Toast.makeText(context, "Os downloads desta obra foram liberados para uma nova tentativa", Toast.LENGTH_SHORT).show()
            })
    }
}

@Composable
private fun ChapterRow(manga: Manga, c: Chapter, task: Triple<TaskState, Int, Int>?, onOpen: () -> Unit, onDownload: () -> Unit, onExportPdf: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(c.title, color = if (c.read) Ink.faint else Ink.text, fontWeight = if (c.read) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (c.isNew) { Spacer(Modifier.width(8.dp)); Pill("NOVO", Ink.onAccent, Ink.accent) }
                if (c.bookmarked) { Spacer(Modifier.width(6.dp)); Pill("★", Ink.warning, Ink.raised) }
            }
            val sub = buildList {
                if (c.read) add("Lido")
                else if (c.lastPage > 0 && c.pageCount > 0) add("Parou na página ${c.lastPage + 1} de ${c.pageCount}")
                if (c.downloaded) add("${c.pageCount} páginas baixadas")
                if (c.foundAt > 0) add("encontrado em ${formatDate(c.foundAt, "dd/MM")}")
            }.joinToString(" · ")
            if (sub.isNotBlank()) Text(sub, color = Ink.muted, fontSize = 12.sp)
            if (task != null && task.first == TaskState.RUNNING && task.third > 0)
                LinearProgressIndicator(progress = { task.second / task.third.toFloat() }, color = Ink.accent, trackColor = Ink.raised,
                    modifier = Modifier.fillMaxWidth(.5f).padding(top = 6.dp))
        }
        when {
            c.downloaded -> Icon(Icons.Outlined.CheckCircle, "Baixado", tint = Ink.success, modifier = Modifier.padding(12.dp))
            task?.first == TaskState.FAILED -> IconButton(onClick = onDownload) { Icon(Icons.Outlined.ErrorOutline, "Falhou: tentar de novo", tint = Ink.danger) }
            task?.first == TaskState.RUNNING -> Box(Modifier.padding(14.dp)) { SmallSpinner() }
            task != null -> Icon(Icons.Outlined.Schedule, "Na fila", tint = Ink.muted, modifier = Modifier.padding(12.dp))
            manga.downloadBlocked -> Icon(Icons.Outlined.Public, "Leitura online pelo site", tint = Ink.muted, modifier = Modifier.padding(12.dp))
            else -> IconButton(onClick = onDownload) { Icon(Icons.Outlined.Download, "Baixar") }
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Opções do capítulo", tint = Ink.muted) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (c.read) "Marcar como não lido" else "Marcar como lido") }, onClick = {
                    menu = false; Library.updateChapter(manga.id, c.id) { it.copy(read = !c.read, isNew = false, lastPage = if (c.read) 0 else it.lastPage) }
                })
                DropdownMenuItem(text = { Text("Marcar anteriores como lidos") }, onClick = {
                    menu = false
                    val index = manga.chapters.indexOfFirst { it.id == c.id }
                    Library.update(manga.id) { m -> m.copy(chapters = m.chapters.mapIndexed { i, ch -> if (i < index) ch.copy(read = true, isNew = false) else ch }) }
                })
                DropdownMenuItem(text = { Text(if (c.bookmarked) "Tirar dos favoritos" else "Favoritar capítulo") }, onClick = {
                    menu = false; Library.updateChapter(manga.id, c.id) { it.copy(bookmarked = !it.bookmarked) }
                })
                if (c.downloaded) {
                    DropdownMenuItem(text = { Text("Exportar como PDF…") }, onClick = { menu = false; onExportPdf() })
                    DropdownMenuItem(text = { Text("Apagar do tablet") }, onClick = { menu = false; Library.deleteChapterFiles(manga.id, c.id) })
                }
                if (task != null) DropdownMenuItem(text = { Text("Cancelar download") }, onClick = { menu = false; Downloads.cancel(c.id) })
            }
        }
    }
}
