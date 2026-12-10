package com.denisallvz.mangamanager.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.automirrored.outlined.List
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DownloadDone
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ChromeReaderMode
import androidx.compose.material.icons.outlined.SkipNext
import androidx.compose.material.icons.outlined.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.material.icons.outlined.ZoomOutMap
import androidx.compose.material.icons.outlined.Public
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import coil.compose.AsyncImage
import coil.compose.AsyncImagePainter
import coil.request.ImageRequest
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Community
import com.denisallvz.mangamanager.data.Manga
import com.denisallvz.mangamanager.data.Chapter
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Share
import com.denisallvz.mangamanager.data.Net
import com.denisallvz.mangamanager.data.ReadingMode
import com.denisallvz.mangamanager.data.Sources
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

private val ReaderBar = Color(0xE60A0A0C)

/**
 * Leitor no estilo MangaPlus: fundo preto, páginas centralizadas, controles que somem
 * sozinhos e retomada da última página. Lê do tablet (capítulo baixado) ou online.
 */
@Composable
fun ReaderScreen(mangaId: String, chapterId: String, onClose: () -> Unit, openChapter: (String, String) -> Unit) {
    val context = LocalContext.current
    val manga = remember(mangaId) { Library.manga(mangaId) }
    val chapter = manga?.chapters?.firstOrNull { it.id == chapterId }
    if (manga == null || chapter == null) { LaunchedEffect(Unit) { onClose() }; return }
    val settings = Library.settings.value
    var mode by remember { mutableStateOf(manga.readingMode ?: settings.readingMode) }
    val index = manga.chapters.indexOfFirst { it.id == chapterId }
    val previous = manga.chapters.getOrNull(index - 1)
    val next = manga.chapters.getOrNull(index + 1)

    // ---- tela cheia e tela sempre ligada
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (context as Activity).window
        val controller = WindowCompat.getInsetsController(window, view)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        view.keepScreenOn = settings.keepScreenOn
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()); view.keepScreenOn = false }
    }

    // Plano B para sites que bloqueiam downloads: abrir a própria página do site, como num navegador.
    var siteMode by remember { mutableStateOf(false) }
    if (siteMode && !chapter.downloaded) {
        WebChapterReader(manga, chapter, previous, next, onClose = { siteMode = false }, openChapter)
        return
    }

    // ---- páginas: arquivos locais ou URLs online
    var pages by remember { mutableStateOf<List<Any>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(chapterId) {
        val files = Library.pageFiles(mangaId, chapterId)
        // Size.ORIGINAL: decodifica a página na resolução que veio do site (sem reduzir ao tamanho da tela),
        // assim o zoom mostra todo o detalhe. O arquivo baixado é salvo byte a byte, sem recomprimir.
        if (chapter.downloaded && files.isNotEmpty()) pages = files.map { f ->
            ImageRequest.Builder(context).data(f).size(coil.size.Size.ORIGINAL).build()
        }
        else try {
            val (urls, referer) = Sources.chapterPages(chapter.url)
            pages = urls.map { url ->
                ImageRequest.Builder(context).data(url)
                    .addHeader("Referer", referer.ifBlank { chapter.url }).addHeader("User-Agent", Net.USER_AGENT)
                    .size(coil.size.Size.ORIGINAL).crossfade(true).build()
            }
        } catch (e: Exception) {
            error = e.message ?: "Não foi possível abrir o capítulo."
        }
    }

    val scope = rememberCoroutineScope()
    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var modeMenu by remember { mutableStateOf(false) }
    var chapterList by remember { mutableStateOf(false) }
    // Os controles somem sozinhos, menos com o menu de modo ou a lista de capítulos abertos.
    LaunchedEffect(controls, touch, modeMenu, chapterList) { if (controls && !modeMenu && !chapterList) { delay(4000); controls = false } }
    var current by remember { mutableIntStateOf(chapter.lastPage) }
    var jump by remember { mutableStateOf<Int?>(null) }

    fun save(page: Int, total: Int) {
        val finished = total > 0 && page >= total - 1
        Library.updateChapter(mangaId, chapterId) {
            it.copy(lastPage = page.coerceAtMost((total - 1).coerceAtLeast(0)), readAt = System.currentTimeMillis(), isNew = false,
                read = it.read || finished, pageCount = if (it.pageCount == 0) total else it.pageCount)
        }
        Library.update(mangaId) { it.copy(lastReadAt = System.currentTimeMillis()) }
        Community.publishProgress(force = finished)
    }

    BackHandler { onClose() }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        val list = pages
        when {
            error.isNotBlank() -> Column(Modifier.align(Alignment.Center).padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(error, color = Color.White, textAlign = TextAlign.Center)
                Spacer(Modifier.padding(8.dp))
                OutlinedButton(onClick = onClose) { Text("Voltar") }
            }
            list == null -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = Ink.accent)
                Text(if (chapter.downloaded) "Abrindo…" else "Carregando online (capítulo não baixado)…", color = Color.Gray,
                    modifier = Modifier.padding(top = 12.dp))
            }
            mode == ReadingMode.VERTICAL -> VerticalReader(list, chapter.lastPage.coerceIn(0, list.lastIndex), jump,
                onPage = { current = it; save(it, list.size) }, onTap = { controls = !controls; touch++ },
                footer = { ChapterEnd(manga, chapter, previous, next, { openChapter(mangaId, it) }, { chapterList = true }, onClose) })
            else -> PagedReader(list, chapter.lastPage.coerceIn(0, list.lastIndex), rtl = mode == ReadingMode.RTL, jump,
                onPage = { current = it; save(it, list.size) }, onTap = { controls = !controls; touch++ },
                end = { ChapterEnd(manga, chapter, previous, next, { openChapter(mangaId, it) }, { chapterList = true }, onClose) })
        }

        // ---- controles
        AnimatedVisibility(controls, enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { -it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { -it / 2 }, modifier = Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().background(ReaderBar).safeDrawingPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar", tint = Color.White) }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(manga.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text(chapter.title + if (!chapter.downloaded) " · online" else "", color = Color(0xFF9B9B9B), fontSize = 12.sp, maxLines = 1)
                }
                IconButton(onClick = {
                    scope.launch {
                        controls = false
                        delay(400) // espera os controles sumirem para o print sair limpo
                        runCatching { sharePrint(context as Activity, "${manga.title} · ${chapter.title} · pág. ${current + 1}") }
                            .onFailure { android.widget.Toast.makeText(context, "Não consegui tirar o print", android.widget.Toast.LENGTH_SHORT).show() }
                    }
                }) { Icon(Icons.Outlined.Share, "Mandar print desta página", tint = Color.White) }
                if (manga.downloadBlocked && !chapter.downloaded)
                    IconButton(onClick = { siteMode = true }) { Icon(Icons.Outlined.Public, "Abrir pela página do site", tint = Color.White) }
                Box {
                    IconButton(onClick = { modeMenu = true; touch++ }) { Icon(Icons.AutoMirrored.Outlined.ChromeReaderMode, "Modo de leitura", tint = Color.White) }
                    DropdownMenu(modeMenu, { modeMenu = false }) {
                        ReadingMode.entries.forEach { m ->
                            DropdownMenuItem(text = { Text((if (m == mode) "✓ " else "") + m.label) }, onClick = {
                                modeMenu = false; jump = current; mode = m
                                Library.update(mangaId) { it.copy(readingMode = m) }
                            })
                        }
                    }
                }
            }
        }
        AnimatedVisibility(controls && list != null, enter = fadeIn(tween(220)) + slideInVertically(tween(220)) { it / 2 },
            exit = fadeOut(tween(220)) + slideOutVertically(tween(220)) { it / 2 }, modifier = Modifier.align(Alignment.BottomCenter)) {
            val total = list?.size ?: 1
            var drag by remember { mutableFloatStateOf(-1f) }
            Column(Modifier.fillMaxWidth().background(ReaderBar).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${(if (drag >= 0) drag.toInt() else current) + 1} / $total", color = Color(0xFFD8D8D8),
                        fontWeight = FontWeight.SemiBold, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
                    Slider(value = if (drag >= 0) drag else current.toFloat(), valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
                        onValueChange = { drag = it; touch++ }, onValueChangeFinished = { jump = drag.toInt(); drag = -1f },
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Ink.accent, inactiveTrackColor = Color(0xFF33333A)),
                        modifier = Modifier.weight(1f).graphicsLayer { scaleX = if (mode == ReadingMode.RTL) -1f else 1f })
                }
                // Capítulo anterior · lista de todos os capítulos · próximo capítulo
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    IconButton(enabled = previous != null, onClick = { previous?.let { openChapter(mangaId, it.id) } }) {
                        Icon(Icons.Outlined.SkipPrevious, "Capítulo anterior", tint = if (previous != null) Color.White else Color.DarkGray)
                    }
                    TextButton(onClick = { chapterList = true; touch++ }) {
                        Icon(Icons.AutoMirrored.Outlined.List, null, tint = Color.White)
                        Text("  Capítulos (${index + 1} de ${manga.chapters.size})", color = Color.White, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(enabled = next != null, onClick = { next?.let { openChapter(mangaId, it.id) } }) {
                        Icon(Icons.Outlined.SkipNext, "Próximo capítulo", tint = if (next != null) Color.White else Color.DarkGray)
                    }
                }
            }
        }

        if (chapterList) ChapterListSheet(manga.chapters, chapterId, onDismiss = { chapterList = false; touch++ }) { id ->
            chapterList = false
            if (id != chapterId) openChapter(mangaId, id)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChapterListSheet(chapters: List<com.denisallvz.mangamanager.data.Chapter>, currentId: String,
                             onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = false)
    val currentIndex = chapters.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
    // Abre com o capítulo atual visível, um pouco abaixo do topo.
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (currentIndex - 3).coerceAtLeast(0))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = Color(0xFF141417)) {
        Text("Capítulos", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(state = listState, modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
            items(chapters, key = { it.id }) { c ->
                val isCurrent = c.id == currentId
                Row(Modifier.fillMaxWidth().clickable { onPick(c.id) }
                    .background(if (isCurrent) Ink.accent.copy(alpha = .18f) else Color.Transparent)
                    .padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(c.title, modifier = Modifier.weight(1f), maxLines = 1,
                        color = when { isCurrent -> Color.White; c.read -> Color(0xFF777777); else -> Color(0xFFDDDDDD) },
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal)
                    if (c.downloaded) Icon(Icons.Outlined.DownloadDone, "Baixado", tint = Color(0xFF8A8A8A),
                        modifier = Modifier.padding(start = 8.dp))
                    if (c.read) Icon(Icons.Outlined.CheckCircle, "Lido", tint = Ink.accent, modifier = Modifier.padding(start = 8.dp))
                }
            }
        }
        Spacer(Modifier.padding(8.dp))
    }
}

/**
 * Leitura online pela página do próprio site (WebView, como um navegador comum).
 * Usada quando o site bloqueia downloads automáticos: quem passa pela verificação do site
 * é a pessoa, no navegador, e o app não mexe nisso. O progresso continua sendo marcado.
 */
@Composable
private fun WebChapterReader(manga: com.denisallvz.mangamanager.data.Manga, chapter: com.denisallvz.mangamanager.data.Chapter,
                             previous: com.denisallvz.mangamanager.data.Chapter?, next: com.denisallvz.mangamanager.data.Chapter?,
                             onClose: () -> Unit, openChapter: (String, String) -> Unit) {
    var loading by remember { mutableStateOf(true) }
    var chapterList by remember { mutableStateOf(false) }
    LaunchedEffect(chapter.id) {
        Library.updateChapter(manga.id, chapter.id) { it.copy(readAt = System.currentTimeMillis(), isNew = false) }
        Library.update(manga.id) { it.copy(lastReadAt = System.currentTimeMillis()) }
        Community.publishProgress()
    }
    fun markRead() = Library.updateChapter(manga.id, chapter.id) { it.copy(read = true, isNew = false) }
    fun go(target: com.denisallvz.mangamanager.data.Chapter?) {
        target ?: return
        if (target == next) markRead()
        openChapter(manga.id, target.id)
    }
    BackHandler { onClose() }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(Modifier.fillMaxWidth().background(ReaderBar).safeDrawingPadding().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar", tint = Color.White) }
            Column(Modifier.weight(1f).padding(start = 4.dp)) {
                Text(manga.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                Text(chapter.title + " · online pelo site (download bloqueado)", color = Color(0xFF9B9B9B), fontSize = 12.sp, maxLines = 1)
            }
            IconButton(enabled = previous != null, onClick = { go(previous) }) {
                Icon(Icons.Outlined.SkipPrevious, "Capítulo anterior", tint = if (previous != null) Color.White else Color.DarkGray)
            }
            IconButton(onClick = { chapterList = true }) { Icon(Icons.AutoMirrored.Outlined.List, "Capítulos", tint = Color.White) }
            IconButton(enabled = next != null, onClick = { go(next) }) {
                Icon(Icons.Outlined.SkipNext, "Próximo capítulo", tint = if (next != null) Color.White else Color.DarkGray)
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            androidx.compose.ui.viewinterop.AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    android.webkit.WebView(ctx).apply {
                        setBackgroundColor(android.graphics.Color.BLACK)
                        @android.annotation.SuppressLint("SetJavaScriptEnabled")
                        settings.javaScriptEnabled = true // o próprio site precisa de JavaScript
                        settings.domStorageEnabled = true
                        settings.builtInZoomControls = true
                        settings.displayZoomControls = false
                        settings.useWideViewPort = true
                        webViewClient = object : android.webkit.WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: android.webkit.WebView, request: android.webkit.WebResourceRequest): Boolean {
                                val scheme = request.url.scheme.orEmpty()
                                return scheme != "http" && scheme != "https" // nada de abrir outros apps por links do site
                            }
                            override fun onPageFinished(view: android.webkit.WebView, url: String?) { loading = false }
                        }
                        setOnScrollChangeListener { v, _, y, _, _ ->
                            val web = v as android.webkit.WebView
                            val contentHeight = web.contentHeight * web.scale
                            if (contentHeight > 0 && y + web.height >= contentHeight * 0.97f) markRead()
                        }
                        loadUrl(chapter.url)
                    }
                },
                onRelease = { it.stopLoading(); it.destroy() },
            )
            if (loading) CircularProgressIndicator(color = Ink.accent, modifier = Modifier.align(Alignment.Center))
        }
    }
    if (chapterList) ChapterListSheet(manga.chapters, chapter.id, onDismiss = { chapterList = false }) { id ->
        chapterList = false
        if (id != chapter.id) openChapter(manga.id, id)
    }
}

/**
 * Fim do capítulo: anterior, próximo e lista de capítulos; logo abaixo, a nota do capítulo
 * e os comentários do grupo (rolando mais um pouco).
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun ChapterEnd(manga: Manga, chapter: Chapter, previous: Chapter?, next: Chapter?,
                       open: (String) -> Unit, showList: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().widthIn(max = 760.dp).padding(top = 48.dp, bottom = 96.dp, start = 20.dp, end = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Fim do capítulo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (next == null) Text("Você está em dia com esta obra.", color = Color.Gray, modifier = Modifier.padding(top = 4.dp))
        Spacer(Modifier.padding(6.dp))
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (previous != null) OutlinedButton(onClick = { open(previous.id) }) { Icon(Icons.Outlined.SkipPrevious, null); Text(" Anterior") }
            OutlinedButton(onClick = showList) { Icon(Icons.AutoMirrored.Outlined.List, null); Text(" Capítulos") }
            if (next != null) Button(onClick = { open(next.id) }) { Text("Próximo: ${next.title}", maxLines = 1); Icon(Icons.Outlined.SkipNext, null) }
        }
        TextButton(onClick = onClose, modifier = Modifier.padding(top = 4.dp)) { Text("Voltar para a obra") }
        ChapterCommunity(manga, chapter)
    }
}

@Composable
private fun ChapterCommunity(manga: Manga, chapter: Chapter) {
    val group by Community.group.collectAsState()
    Column(Modifier.fillMaxWidth().padding(top = 28.dp)) {
        androidx.compose.material3.HorizontalDivider(color = Color(0xFF2A2A30))
        if (group == null) {
            Text("Entre num grupo na aba Amigos para dar nota e comentar com a turma.", color = Color.Gray, fontSize = 13.sp,
                modifier = Modifier.padding(top = 16.dp))
            return
        }
        Text("Sua nota para este capítulo", color = Color.White, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 16.dp))
        GroupRating(manga.id, chapter.id)
        Text("Comentários", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 20.dp))
        val comments by remember(manga.id, chapter.id) { Community.comments(manga.id, chapter.id) }.collectAsState(emptyList())
        if (comments.isEmpty()) Text("Ninguém comentou ainda. Seja o primeiro!", color = Color.Gray, fontSize = 13.sp,
            modifier = Modifier.padding(top = 6.dp))
        comments.forEach { c ->
            Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Avatar(c.photo, c.name, 32)
                Column(Modifier.weight(1f).padding(start = 10.dp)) {
                    Text("${c.name} · ${formatDate(c.createdAt, "dd/MM HH:mm")}", color = Color(0xFF9B9B9B), fontSize = 12.sp)
                    Text(c.text, color = Color.White, fontSize = 14.sp)
                }
                if (c.uid == Community.myUid) TextButton(onClick = { Community.deleteComment(c.id) }) { Text("Apagar", fontSize = 12.sp) }
            }
        }
        val scope = rememberCoroutineScope()
        var text by remember { mutableStateOf("") }
        var sending by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.material3.OutlinedTextField(text, { text = it.take(1000) }, placeholder = { Text("Escreva um comentário") },
                modifier = Modifier.weight(1f), maxLines = 4)
            Button(enabled = text.isNotBlank() && !sending, modifier = Modifier.padding(start = 8.dp), onClick = {
                sending = true
                scope.launch { runCatching { Community.comment(manga, chapter, text) }.onSuccess { text = "" }; sending = false }
            }) { Text("Enviar") }
        }
    }
}

/** Captura a tela do leitor, põe uma faixa com obra, capítulo e página, e abre o envio (WhatsApp, se houver). */
private suspend fun sharePrint(activity: Activity, caption: String) {
    val window = activity.window
    val view = window.decorView
    val shot = kotlinx.coroutines.suspendCancellableCoroutine<android.graphics.Bitmap> { cont ->
        val bmp = android.graphics.Bitmap.createBitmap(view.width, view.height, android.graphics.Bitmap.Config.ARGB_8888)
        android.view.PixelCopy.request(window, bmp, { result ->
            if (result == android.view.PixelCopy.SUCCESS) cont.resume(bmp) { } else cont.cancel(IllegalStateException("PixelCopy $result"))
        }, android.os.Handler(android.os.Looper.getMainLooper()))
    }
    val file = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val band = (shot.height * 0.06f).toInt().coerceAtLeast(64)
        val out = android.graphics.Bitmap.createBitmap(shot.width, shot.height + band, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        canvas.drawColor(android.graphics.Color.BLACK)
        canvas.drawBitmap(shot, 0f, 0f, null)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE; textSize = band * 0.38f; typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        canvas.drawText(caption, band * 0.4f, shot.height + band * 0.62f, paint)
        paint.apply { color = 0xFFFF6B4A.toInt(); textSize = band * 0.28f; textAlign = android.graphics.Paint.Align.RIGHT }
        canvas.drawText("Manga Manager", out.width - band * 0.4f, shot.height + band * 0.62f, paint)
        val dir = java.io.File(activity.cacheDir, "prints").apply { mkdirs() }
        java.io.File(dir, "print.jpg").also { f -> f.outputStream().use { out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 88, it) } }
    }
    val uri = androidx.core.content.FileProvider.getUriForFile(activity, activity.packageName + ".files", file)
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("image/jpeg")
        .putExtra(android.content.Intent.EXTRA_STREAM, uri).putExtra(android.content.Intent.EXTRA_TEXT, caption)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    val whatsapp = android.content.Intent(send).setPackage("com.whatsapp")
    if (whatsapp.resolveActivity(activity.packageManager) != null) activity.startActivity(whatsapp)
    else activity.startActivity(android.content.Intent.createChooser(send, "Mandar print"))
}

@Composable
private fun PageImage(model: Any, modifier: Modifier, scale: ContentScale) {
    var state by remember { mutableStateOf<AsyncImagePainter.State>(AsyncImagePainter.State.Empty) }
    Box(modifier.then(if (state is AsyncImagePainter.State.Success) Modifier else Modifier.heightIn(min = 480.dp)),
        contentAlignment = Alignment.Center) {
        AsyncImage(model = model, contentDescription = null, contentScale = scale, onState = { state = it },
            modifier = Modifier.fillMaxWidth())
        when (state) {
            is AsyncImagePainter.State.Loading, AsyncImagePainter.State.Empty -> CircularProgressIndicator(color = Color(0xFF444444))
            is AsyncImagePainter.State.Error -> Text("Página indisponível", color = Color.Gray)
            else -> {}
        }
    }
}

@Composable
private fun VerticalReader(pages: List<Any>, start: Int, jump: Int?, onPage: (Int) -> Unit, onTap: () -> Unit, footer: @Composable () -> Unit) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = start)
    val scope = rememberCoroutineScope()
    LaunchedEffect(jump) { jump?.let { state.scrollToItem(it.coerceIn(0, pages.lastIndex)) } }
    LaunchedEffect(state) {
        snapshotFlow {
            // Considera "lida" a página que ocupa o meio da tela.
            val info = state.layoutInfo
            val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
            info.visibleItemsInfo.lastOrNull { it.offset <= middle }?.index ?: state.firstVisibleItemIndex
        }.distinctUntilChanged().collect { onPage(it.coerceAtMost(pages.lastIndex)) }
    }
    // Zoom de pinça (dois dedos): aumenta até 3x e volta ao normal fechando os dedos.
    // Com zoom, um dedo continua rolando a página e também arrasta para os lados.
    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    Box(Modifier.fillMaxSize()) {
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val fingers = event.changes.count { it.pressed }
                if (fingers >= 2) {
                    zoom = (zoom * event.calculateZoom()).coerceIn(1f, 3f)
                    if (zoom < 1.03f) zoom = 1f
                    val limit = (zoom - 1f) * size.width / 2f
                    panX = (panX + event.calculatePan().x).coerceIn(-limit, limit)
                    event.changes.forEach { it.consume() }
                } else if (zoom > 1f) {
                    val limit = (zoom - 1f) * size.width / 2f
                    panX = (panX + event.calculatePan().x).coerceIn(-limit, limit)
                }
            } while (event.changes.any { it.pressed })
        }
    }.pointerInput(Unit) {
        // Um toque mostra/esconde os controles. Dois toques rolam a tela:
        // no terço esquerdo volta, no resto avança.
        detectTapGestures(
            onTap = { onTap() },
            onDoubleTap = { pos ->
                val back = pos.x < size.width / 3f
                scope.launch { state.animateScrollBy(if (back) -size.height * .8f else size.height * .8f) }
            })
    }) {
        // Coluna centralizada, como no MangaPlus/PC; no tablet em pé ocupa a largura toda.
        val columnWidth = if (maxWidth > 900.dp) 860.dp else maxWidth
        LazyColumn(state = state, horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = zoom; scaleY = zoom; translationX = panX }) {
            itemsIndexed(pages) { _, page -> PageImage(page, Modifier.width(columnWidth), ContentScale.FillWidth) }
            item { footer() }
        }
    }
        // Atalho para tirar o zoom de uma vez.
        if (zoom > 1f) IconButton(onClick = { zoom = 1f; panX = 0f },
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 12.dp).background(ReaderBar, androidx.compose.foundation.shape.CircleShape)) {
            Icon(Icons.Outlined.ZoomOutMap, "Tirar zoom", tint = Color.White)
        }
    }
}

@Composable
private fun PagedReader(pages: List<Any>, start: Int, rtl: Boolean, jump: Int?, onPage: (Int) -> Unit, onTap: () -> Unit, end: @Composable () -> Unit) {
    val pager = rememberPagerState(initialPage = start) { pages.size + 1 }
    val scope = rememberCoroutineScope()
    var zoomed by remember { mutableStateOf(false) }
    LaunchedEffect(jump) { jump?.let { pager.scrollToPage(it.coerceIn(0, pages.lastIndex)) } }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.distinctUntilChanged().collect { onPage(it.coerceAtMost(pages.lastIndex)); zoomed = false }
    }
    HorizontalPager(state = pager, reverseLayout = rtl, userScrollEnabled = !zoomed, beyondViewportPageCount = 2,
        modifier = Modifier.fillMaxSize(), key = { it }) { index ->
        if (index == pages.size) Box(Modifier.fillMaxSize().verticalScroll(androidx.compose.foundation.rememberScrollState()),
            contentAlignment = Alignment.TopCenter) { end() }
        else ZoomablePage(pages[index], onZoom = { zoomed = it }, onTap = onTap, onSideDoubleTap = { x, width ->
            // Dois toques nas laterais viram a página; no meio, dão zoom.
            // Em mangá (direita→esquerda) a esquerda avança.
            val third = width / 3f
            val forward = if (rtl) x < third else x > third * 2
            val back = if (rtl) x > third * 2 else x < third
            when {
                forward -> { scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pages.size)) }; true }
                back -> { scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }; true }
                else -> false
            }
        })
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomablePage(model: Any, onZoom: (Boolean) -> Unit, onTap: () -> Unit, onSideDoubleTap: (Float, Int) -> Boolean) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    val transform = rememberTransformableState { zoom, pan, _ ->
        scale = (scale * zoom).coerceIn(1f, 4f)
        offset = if (scale == 1f) Offset.Zero else offset + pan
        onZoom(scale > 1.01f)
    }
    Box(Modifier.fillMaxSize()
        .pointerInput(Unit) {
            detectTapGestures(
                onDoubleTap = { pos ->
                    when {
                        scale > 1f -> { scale = 1f; offset = Offset.Zero; onZoom(false) }
                        onSideDoubleTap(pos.x, size.width) -> {}
                        else -> { scale = 2.2f; onZoom(true) }
                    }
                },
                onTap = { onTap() })
        }
        .transformable(transform, canPan = { scale > 1.01f })
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentAlignment = Alignment.Center) {
        AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}
