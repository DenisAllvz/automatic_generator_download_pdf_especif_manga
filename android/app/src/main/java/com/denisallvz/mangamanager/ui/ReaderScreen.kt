package com.denisallvz.mangamanager.ui

import android.app.Activity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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

    // ---- páginas: arquivos locais ou URLs online
    var pages by remember { mutableStateOf<List<Any>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(chapterId) {
        val files = Library.pageFiles(mangaId, chapterId)
        if (chapter.downloaded && files.isNotEmpty()) pages = files
        else try {
            val (urls, referer) = Sources.chapterPages(chapter.url)
            pages = urls.map { url ->
                ImageRequest.Builder(context).data(url)
                    .addHeader("Referer", referer.ifBlank { chapter.url }).addHeader("User-Agent", Net.USER_AGENT)
                    .crossfade(true).build()
            }
        } catch (e: Exception) {
            error = e.message ?: "Não foi possível abrir o capítulo."
        }
    }

    var controls by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var modeMenu by remember { mutableStateOf(false) }
    // Os controles somem sozinhos, menos com o menu de modo aberto.
    LaunchedEffect(controls, touch, modeMenu) { if (controls && !modeMenu) { delay(3500); controls = false } }
    var current by remember { mutableIntStateOf(chapter.lastPage) }
    var jump by remember { mutableStateOf<Int?>(null) }

    fun save(page: Int, total: Int) {
        val finished = total > 0 && page >= total - 1
        Library.updateChapter(mangaId, chapterId) {
            it.copy(lastPage = page.coerceAtMost((total - 1).coerceAtLeast(0)), readAt = System.currentTimeMillis(), isNew = false,
                read = it.read || finished, pageCount = if (it.pageCount == 0) total else it.pageCount)
        }
        Library.update(mangaId) { it.copy(lastReadAt = System.currentTimeMillis()) }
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
                footer = { ChapterEnd(next?.title, onNext = { next?.let { openChapter(mangaId, it.id) } }, onClose) })
            else -> PagedReader(list, chapter.lastPage.coerceIn(0, list.lastIndex), rtl = mode == ReadingMode.RTL, jump,
                onPage = { current = it; save(it, list.size) }, onTap = { controls = !controls; touch++ },
                end = { ChapterEnd(next?.title, onNext = { next?.let { openChapter(mangaId, it.id) } }, onClose) })
        }

        // ---- controles
        AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopCenter)) {
            Row(Modifier.fillMaxWidth().background(ReaderBar).safeDrawingPadding().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, "Voltar", tint = Color.White) }
                Column(Modifier.weight(1f).padding(start = 4.dp)) {
                    Text(manga.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                    Text(chapter.title + if (!chapter.downloaded) " · online" else "", color = Color(0xFF9B9B9B), fontSize = 12.sp, maxLines = 1)
                }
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
        AnimatedVisibility(controls && list != null, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            val total = list?.size ?: 1
            var drag by remember { mutableFloatStateOf(-1f) }
            Row(Modifier.fillMaxWidth().background(ReaderBar).safeDrawingPadding().padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = previous != null, onClick = { previous?.let { openChapter(mangaId, it.id) } }) {
                    Icon(Icons.Outlined.SkipPrevious, "Capítulo anterior", tint = if (previous != null) Color.White else Color.DarkGray)
                }
                Text("${(if (drag >= 0) drag.toInt() else current) + 1} / $total", color = Color(0xFFD8D8D8),
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.width(76.dp), textAlign = TextAlign.Center)
                Slider(value = if (drag >= 0) drag else current.toFloat(), valueRange = 0f..(total - 1).coerceAtLeast(1).toFloat(),
                    onValueChange = { drag = it; touch++ }, onValueChangeFinished = { jump = drag.toInt(); drag = -1f },
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Ink.accent, inactiveTrackColor = Color(0xFF33333A)),
                    modifier = Modifier.weight(1f).graphicsLayer { scaleX = if (mode == ReadingMode.RTL) -1f else 1f })
                IconButton(enabled = next != null, onClick = { next?.let { openChapter(mangaId, it.id) } }) {
                    Icon(Icons.Outlined.SkipNext, "Próximo capítulo", tint = if (next != null) Color.White else Color.DarkGray)
                }
            }
        }
    }
}

@Composable
private fun ChapterEnd(nextTitle: String?, onNext: () -> Unit, onClose: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 64.dp, horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Fim do capítulo", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.padding(6.dp))
        if (nextTitle != null) Button(onClick = onNext) { Text("Próximo: $nextTitle") }
        else Text("Você está em dia com esta obra.", color = Color.Gray)
        Spacer(Modifier.padding(4.dp))
        OutlinedButton(onClick = onClose) { Text("Voltar para a obra") }
    }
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
    BoxWithConstraints(Modifier.fillMaxSize().pointerInput(Unit) {
        detectTapGestures(onTap = { pos ->
            val third = size.width / 3f
            when {
                pos.x < third -> scope.launch { state.animateScrollBy(-size.height * .8f) }
                pos.x > third * 2 -> scope.launch { state.animateScrollBy(size.height * .8f) }
                else -> onTap()
            }
        })
    }) {
        // Coluna centralizada, como no MangaPlus/PC; no tablet em pé ocupa a largura toda.
        val columnWidth = if (maxWidth > 900.dp) 860.dp else maxWidth
        LazyColumn(state = state, modifier = Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            itemsIndexed(pages) { _, page -> PageImage(page, Modifier.width(columnWidth), ContentScale.FillWidth) }
            item { footer() }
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
        if (index == pages.size) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { end() }
        else ZoomablePage(pages[index], onZoom = { zoomed = it }, onTap = { x, width ->
            val third = width / 3f
            // Em mangá (direita→esquerda) tocar à esquerda avança.
            val forward = if (rtl) x < third else x > third * 2
            val back = if (rtl) x > third * 2 else x < third
            when {
                forward -> scope.launch { pager.animateScrollToPage((pager.currentPage + 1).coerceAtMost(pages.size)) }
                back -> scope.launch { pager.animateScrollToPage((pager.currentPage - 1).coerceAtLeast(0)) }
                else -> onTap()
            }
        })
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun ZoomablePage(model: Any, onZoom: (Boolean) -> Unit, onTap: (Float, Int) -> Unit) {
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
                onDoubleTap = { if (scale > 1f) { scale = 1f; offset = Offset.Zero; onZoom(false) } else { scale = 2.2f; onZoom(true) } },
                onTap = { onTap(it.x, size.width) })
        }
        .transformable(transform, canPan = { scale > 1.01f })
        .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
        contentAlignment = Alignment.Center) {
        AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
    }
}
