package com.denisallvz.mangamanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Manga
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Cover(manga: Manga, modifier: Modifier = Modifier, corner: Int = 10) {
    val file = Library.coverFile(manga.id)
    Box(modifier.clip(RoundedCornerShape(corner.dp)).background(
        Brush.linearGradient(listOf(Ink.raised, Ink.accentSoft))), contentAlignment = Alignment.Center) {
        Text(manga.title.take(1).uppercase(), color = Ink.accent, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        val fallback = if (file.exists() || manga.coverUrl.isNotBlank()) null
            else manga.chapters.firstOrNull { it.downloaded }?.let { Library.pageFiles(manga.id, it.id).firstOrNull() }
        if (fallback != null) AsyncImage(model = fallback, contentDescription = manga.title,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else if (file.exists()) AsyncImage(model = file, contentDescription = manga.title,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        else if (manga.coverUrl.isNotBlank()) AsyncImage(model = manga.coverUrl, contentDescription = manga.title,
            contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

@Composable
fun Pill(text: String, color: Color = Ink.accent, background: Color = Ink.accentSoft) {
    Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(background, RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 3.dp))
}

@Composable
fun ScreenHeader(title: String, subtitle: String = "", actions: @Composable RowScope.() -> Unit = {}) {
    // Celular: título em cima e botões embaixo, para nada quebrar letra por letra.
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val narrow = maxWidth < 600.dp
        val head: @Composable () -> Unit = {
            Text(title, fontSize = if (narrow) 24.sp else 26.sp, fontWeight = FontWeight.Bold, color = Ink.text,
                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, color = Ink.muted, fontSize = 13.sp)
        }
        if (narrow) Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp)) {
            head()
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically, content = actions)
        } else Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 20.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { head() }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, content = actions)
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, action: @Composable () -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Box(Modifier.size(72.dp).border(2.dp, Ink.border, RoundedCornerShape(20.dp)), contentAlignment = Alignment.Center) {
            Text("漫", fontSize = 30.sp, color = Ink.accent)
        }
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 18.dp))
        Text(text, color = Ink.muted, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 6.dp, bottom = 18.dp))
        action()
    }
}

@Composable
fun SmallSpinner() = CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Ink.accent)

@Composable
fun TitleText(text: String, size: Int = 14, lines: Int = 2, weight: FontWeight = FontWeight.SemiBold) =
    Text(text, fontSize = size.sp, fontWeight = weight, maxLines = lines, overflow = TextOverflow.Ellipsis)

fun formatDate(ms: Long, pattern: String = "dd/MM/yyyy"): String =
    if (ms <= 0) "—" else SimpleDateFormat(pattern, Locale("pt", "BR")).format(Date(ms))

fun formatBytes(bytes: Long): String = when {
    bytes >= 1L shl 30 -> "%.1f GB".format(bytes / (1L shl 30).toDouble())
    bytes >= 1L shl 20 -> "%.0f MB".format(bytes / (1L shl 20).toDouble())
    else -> "%.0f KB".format(bytes / 1024.0)
}
