package com.denisallvz.mangamanager.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.denisallvz.mangamanager.data.Chapter
import com.denisallvz.mangamanager.data.Downloads
import com.denisallvz.mangamanager.data.Manga
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.ReadingMode
import com.denisallvz.mangamanager.data.TaskState
import com.denisallvz.mangamanager.data.Updater
import com.denisallvz.mangamanager.work.Jobs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- Novidades
@Composable
fun UpdatesScreen(openManga: (String) -> Unit, openReader: (String, String) -> Unit) {
    val context = LocalContext.current
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val settings by Library.settings.collectAsStateWithLifecycle()
    val check by Updater.progress.collectAsStateWithLifecycle()
    val found = mangas.flatMap { m -> m.chapters.mapIndexedNotNull { i, c -> if (c.foundAt > 0) Triple(m, c, i) else null } }
        .sortedWith(compareByDescending<Triple<Manga, Chapter, Int>> { it.second.foundAt }.thenByDescending { it.third })
        .map { it.first to it.second }.take(300)

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Novidades", when {
            check.running -> "Verificando ${check.done + 1} de ${check.total}: ${check.current}"
            settings.lastCheckSummary.isNotBlank() -> "Última checagem: ${settings.lastCheckSummary}"
            else -> "Ainda não houve checagem"
        }) {
            if (found.any { it.second.isNew }) TextButton(onClick = {
                mangas.forEach { m -> if (m.newCount > 0) Library.update(m.id) { it.copy(chapters = it.chapters.map { c -> c.copy(isNew = false) }) } }
            }) { Text("Limpar marcadores") }
            Button(enabled = !check.running && mangas.isNotEmpty(), onClick = { Jobs.checkNow(context) }) {
                if (check.running) SmallSpinner() else Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp)); Text("Verificar agora")
            }
        }
        if (check.running && check.total > 0) LinearProgressIndicator(progress = { check.done / check.total.toFloat() },
            color = Ink.accent, trackColor = Ink.raised, modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp))
        Text(if (settings.weeklyCheck) "A checagem automática roda uma vez por semana${if (settings.wifiOnly) " (só no Wi-Fi)" else ""}."
            else "A checagem automática está desligada em Ajustes.", color = Ink.faint, fontSize = 12.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))

        if (found.isEmpty()) EmptyState("Nada novo por aqui",
            "Quando a checagem (semanal ou pelo botão) achar capítulos novos, eles aparecem nesta lista.")
        else LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp)) {
            itemsIndexed(found, key = { _, it -> it.first.id + it.second.id }) { index, (m, c) ->
                val day = formatDate(c.foundAt, "EEEE, dd/MM")
                val previous = found.getOrNull(index - 1)?.let { formatDate(it.second.foundAt, "EEEE, dd/MM") }
                Column {
                    if (day != previous) {
                        Text(day.replaceFirstChar { it.uppercase() }, color = Ink.muted, fontWeight = FontWeight.Bold, fontSize = 13.sp,
                            modifier = Modifier.padding(top = 14.dp, bottom = 6.dp))
                    }
                    Row(Modifier.fillMaxWidth().clickable { openReader(m.id, c.id) }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Cover(m, Modifier.size(44.dp, 62.dp).clickable { openManga(m.id) }, corner = 6)
                        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
                            TitleText(m.title, lines = 1)
                            Text(c.title, color = if (c.read) Ink.faint else Ink.muted, fontSize = 13.sp)
                        }
                        if (c.isNew) Pill("NOVO", Ink.onAccent, Ink.accent)
                        val task = Downloads.tasks.value.firstOrNull { it.chapterId == c.id }
                        when {
                            c.downloaded -> Text("No tablet", color = Ink.success, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
                            task != null -> Text("Na fila", color = Ink.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp))
                            else -> IconButton(onClick = { Downloads.enqueue(context, m.id, listOf(c.id)) }) { Icon(Icons.Outlined.Download, "Baixar") }
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Downloads
@Composable
fun DownloadsScreen() {
    val context = LocalContext.current
    val tasks by Downloads.tasks.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Downloads", if (tasks.isEmpty()) "Fila vazia" else "${tasks.size} capítulo(s) na fila") {
            if (tasks.any { it.state == TaskState.FAILED }) OutlinedButton(onClick = { Downloads.retryFailed(context) }) { Text("Tentar falhas de novo") }
            if (tasks.isNotEmpty()) TextButton(onClick = { Downloads.cancelAll() }) { Text("Cancelar tudo") }
        }
        if (tasks.isEmpty()) EmptyState("Nenhum download agora",
            "Os capítulos baixados ficam guardados dentro do app e podem ser lidos sem internet.")
        else LazyColumn(contentPadding = PaddingValues(horizontal = 24.dp)) {
            items(tasks, key = { it.chapterId }) { t ->
                Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        TitleText(t.mangaTitle, lines = 1)
                        Text(t.chapterTitle, color = Ink.muted, fontSize = 13.sp)
                        when (t.state) {
                            TaskState.RUNNING -> {
                                LinearProgressIndicator(progress = { if (t.total == 0) 0f else t.done / t.total.toFloat() },
                                    color = Ink.accent, trackColor = Ink.raised, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                                Text(if (t.total == 0) "Lendo páginas…" else "${t.done} de ${t.total} páginas", color = Ink.faint, fontSize = 12.sp)
                            }
                            TaskState.FAILED -> Text(t.error, color = Ink.danger, fontSize = 12.sp)
                            TaskState.QUEUED -> Text("Aguardando", color = Ink.faint, fontSize = 12.sp)
                        }
                    }
                    IconButton(onClick = { Downloads.cancel(t.chapterId) }) { Icon(Icons.Outlined.Close, "Cancelar") }
                }
                HorizontalDivider(color = Ink.border)
            }
        }
    }
}

// ---------------------------------------------------------------- Ajustes
@Composable
fun SettingsScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by Library.settings.collectAsStateWithLifecycle()
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    var storage by remember { mutableLongStateOf(-1L) }
    var chooseMode by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(mangas) { storage = withContext(Dispatchers.IO) { Library.storageBytes() } }

    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val ok = runCatching { context.contentResolver.openOutputStream(uri)!!.use { it.write(Library.exportBackup().toByteArray()) } }.isSuccess
            withContext(Dispatchers.Main) { Toast.makeText(context, if (ok) "Backup salvo" else "Falha ao salvar backup", Toast.LENGTH_SHORT).show() }
        }
    }
    val importBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch(Dispatchers.IO) {
            val result = runCatching { Library.importBackup(context.contentResolver.openInputStream(uri)!!.bufferedReader().readText()) }
            withContext(Dispatchers.Main) {
                Toast.makeText(context, result.fold({ "$it obra(s) restaurada(s)" }, { "Arquivo de backup inválido" }), Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenHeader("Ajustes")
        Column(Modifier.padding(horizontal = 24.dp).widthIn(max = 760.dp)) {
            Section("Capítulos novos")
            Toggle("Checagem automática semanal", "Uma vez por semana o app procura capítulos novos de todas as obras e avisa por notificação.",
                settings.weeklyCheck) { v -> Library.updateSettings { it.copy(weeklyCheck = v) }; Jobs.scheduleWeekly(context, replace = true) }
            Toggle("Só no Wi-Fi", "Checagem e downloads automáticos esperam uma rede Wi-Fi.", settings.wifiOnly) { v ->
                Library.updateSettings { it.copy(wifiOnly = v) }; Jobs.scheduleWeekly(context, replace = true)
            }
            Toggle("Baixar capítulos novos sozinho", "Quando a checagem achar um capítulo novo, ele já entra na fila de download.",
                settings.autoDownloadNew) { v -> Library.updateSettings { it.copy(autoDownloadNew = v) } }
            Text("Última checagem: ${settings.lastCheckSummary.ifBlank { "nenhuma ainda" }}", color = Ink.faint, fontSize = 12.sp,
                modifier = Modifier.padding(vertical = 6.dp))

            Section("Leitor")
            Row(Modifier.fillMaxWidth().clickable { chooseMode = true }.padding(vertical = 12.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Modo de leitura padrão", fontWeight = FontWeight.SemiBold)
                    Text(settings.readingMode.label, color = Ink.muted, fontSize = 13.sp)
                }
            }
            Toggle("Manter a tela ligada", "A tela não apaga enquanto o leitor está aberto.", settings.keepScreenOn) { v ->
                Library.updateSettings { it.copy(keepScreenOn = v) }
            }

            Section("Armazenamento e backup")
            Text("Capítulos guardados no app: ${if (storage < 0) "calculando…" else formatBytes(storage)}", modifier = Modifier.padding(vertical = 6.dp))
            Text("Os arquivos ficam no armazenamento privado do app: não aparecem na galeria e saem junto se o app for desinstalado.",
                color = Ink.muted, fontSize = 13.sp)
            Row(Modifier.padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = { exportBackup.launch("manga-manager-backup.json") }) { Text("Exportar backup da biblioteca") }
                OutlinedButton(onClick = { importBackup.launch(arrayOf("application/json", "text/plain", "*/*")) }) { Text("Restaurar backup") }
            }
            Text("O backup guarda a lista de obras, capítulos e onde você parou (não as imagens).", color = Ink.faint, fontSize = 12.sp)

            Section("Atualização do app")
            val update by com.denisallvz.mangamanager.data.AppUpdate.state.collectAsStateWithLifecycle()
            val U = com.denisallvz.mangamanager.data.AppUpdate
            Text("Versão instalada: ${U.currentVersion(context)}", modifier = Modifier.padding(vertical = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(enabled = update !is com.denisallvz.mangamanager.data.AppUpdate.State.Checking &&
                    update !is com.denisallvz.mangamanager.data.AppUpdate.State.Downloading,
                    onClick = { scope.launch { U.check(context) } }) { Text("Procurar atualização") }
                val status = when (val st = update) {
                    is com.denisallvz.mangamanager.data.AppUpdate.State.Checking -> "Procurando…"
                    is com.denisallvz.mangamanager.data.AppUpdate.State.UpToDate -> "Você está na versão mais nova."
                    is com.denisallvz.mangamanager.data.AppUpdate.State.Available -> "Versão ${st.release.version} disponível."
                    is com.denisallvz.mangamanager.data.AppUpdate.State.Downloading -> "Baixando…"
                    is com.denisallvz.mangamanager.data.AppUpdate.State.Failed -> st.message
                    else -> ""
                }
                Text(status, color = Ink.muted, fontSize = 13.sp, modifier = Modifier.padding(start = 12.dp))
            }
            (update as? com.denisallvz.mangamanager.data.AppUpdate.State.Available)?.let { st ->
                Button(onClick = { scope.launch { U.downloadAndInstall(context, st.release) } }, modifier = Modifier.padding(top = 8.dp)) {
                    Text("Atualizar para ${st.release.version}")
                }
            }
            Text("O app procura versões novas sozinho ao abrir (no máximo duas vezes por dia).", color = Ink.faint, fontSize = 12.sp)

            Section("Sobre")
            Text("Manga Manager 3.0 para Android. Usa os mesmos extratores do app de PC (MangaLivre, FlorManga, MangaDex e HTML genérico), " +
                "respeita o robots.txt dos sites e baixa com calma para não sobrecarregar ninguém.", color = Ink.muted, fontSize = 13.sp,
                modifier = Modifier.padding(bottom = 32.dp))
        }
    }

    if (chooseMode) AlertDialog(onDismissRequest = { chooseMode = false }, title = { Text("Modo de leitura padrão") },
        text = { Column { ReadingMode.entries.forEach { m -> ModeOption(m.label, settings.readingMode == m) { Library.updateSettings { it.copy(readingMode = m) }; chooseMode = false } } } },
        confirmButton = {}, containerColor = Ink.surface)
}

@Composable
private fun Section(title: String) {
    Text(title.uppercase(), color = Ink.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
        modifier = Modifier.padding(top = 24.dp, bottom = 4.dp))
}

@Composable
private fun Toggle(title: String, text: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(text, color = Ink.muted, fontSize = 13.sp)
        }
        Switch(value, onChange, colors = SwitchDefaults.colors(checkedTrackColor = Ink.accent, checkedThumbColor = Ink.onAccent))
    }
}
