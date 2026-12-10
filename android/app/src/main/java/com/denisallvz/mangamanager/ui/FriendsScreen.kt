package com.denisallvz.mangamanager.ui

import android.app.Activity
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.denisallvz.mangamanager.data.Community
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Updater
import kotlinx.coroutines.launch

/** Aba Amigos: login, grupo, o que cada um está lendo e recomendações. */
@Composable
fun FriendsScreen(openManga: (String) -> Unit, openReader: (String, String) -> Unit) {
    val user by Community.user.collectAsStateWithLifecycle()
    val me by Community.me.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        when {
            !Community.available -> EmptyState("Comunidade desligada",
                "Este APK foi gerado sem a configuração do Firebase. Instale a versão com a comunidade para entrar com o Google.")
            user == null -> SignInCard()
            me == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SmallSpinner() }
            me!!.groupId.isBlank() -> GroupSetup()
            else -> GroupHome(openManga, openReader)
        }
    }
}

@Composable
private fun SignInCard() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    EmptyState("Leia junto com os amigos",
        "Entre com a sua conta Google para usar o seu nome e a sua foto. Depois crie um grupo ou entre no grupo de um amigo " +
            "com o código de convite. O grupo vê o que cada um está lendo, recomendações, notas e comentários. " +
            "Nenhuma página de mangá é enviada: só o nome da obra, o link e o capítulo.") {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Button(enabled = !busy, onClick = {
                busy = true; error = ""
                scope.launch {
                    try { Community.signIn(context as Activity) }
                    catch (e: androidx.credentials.exceptions.GetCredentialCancellationException) { }
                    catch (e: Exception) { error = e.message ?: "Não foi possível entrar." }
                    busy = false
                }
            }) { if (busy) SmallSpinner() else Text("Entrar com Google") }
            if (error.isNotBlank()) Text(error, color = Ink.danger, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
    }
}

@Composable
private fun GroupSetup() {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var name by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    fun run(block: suspend () -> Unit) {
        busy = true; error = ""
        scope.launch { try { block() } catch (e: Exception) { error = e.message ?: "Algo deu errado." }; busy = false }
    }
    ScreenHeader("Amigos", "Crie um grupo ou entre no de um amigo") {
        TextButton(onClick = { scope.launch { Community.signOut(context) } }) { Text("Sair da conta") }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).widthIn(max = 560.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Panel {
            Text("Entrar com um código", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Peça o código de 6 letras para quem criou o grupo.", color = Ink.muted, fontSize = 13.sp)
            OutlinedTextField(code, { code = it.uppercase().take(6) }, singleLine = true, placeholder = { Text("Ex.: K7MZQ4") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            Button(enabled = !busy && code.length == 6, onClick = { run { Community.joinGroup(code) } },
                modifier = Modifier.padding(top = 8.dp)) { Text("Entrar no grupo") }
        }
        Panel {
            Text("Criar um grupo novo", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text("Você recebe um código para mandar aos amigos pelo WhatsApp.", color = Ink.muted, fontSize = 13.sp)
            OutlinedTextField(name, { name = it.take(40) }, singleLine = true, placeholder = { Text("Ex.: Turma do mangá") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            OutlinedButton(enabled = !busy, onClick = { run { Community.createGroup(name) } },
                modifier = Modifier.padding(top = 8.dp)) { Text("Criar grupo") }
        }
        if (busy) SmallSpinner()
        if (error.isNotBlank()) Text(error, color = Ink.danger, fontSize = 13.sp)
    }
}

@Composable
private fun GroupHome(openManga: (String) -> Unit, openReader: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me by Community.me.collectAsStateWithLifecycle()
    val group by Community.group.collectAsStateWithLifecycle()
    val members by Community.members.collectAsStateWithLifecycle()
    val problem by Community.problem.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var chooseNotify by remember { mutableStateOf(false) }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var profileUid by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    val code = me?.groupId.orEmpty()
    val events by Community.events.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(page, events.size) { if (page == 0) Community.markSeen() }
    androidx.activity.compose.BackHandler(enabled = profileUid != null) { profileUid = null }

    fun invite() {
        val text = "Entra no meu grupo do Manga Manager! Abra a aba Amigos e use o código: $code"
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text), "Convidar amigos"))
    }

    ScreenHeader(group?.name ?: "Amigos", "Código do grupo: $code · ${members.size} membro(s)") {
        OutlinedButton(onClick = ::invite) { Icon(Icons.Outlined.Share, null); Text("  Convidar") }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "Mais opções") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Notificações…") }, onClick = { menu = false; chooseNotify = true })
                DropdownMenuItem(text = { Text("Sair do grupo") }, onClick = { menu = false; confirmLeave = true })
                DropdownMenuItem(text = { Text("Sair da conta Google") }, onClick = { menu = false; scope.launch { Community.signOut(context) } })
            }
        }
    }
    if (problem.isNotBlank()) Text(problem, color = Ink.danger, fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))

    val shown = profileUid?.let { uid -> members.firstOrNull { it.uid == uid } }
    if (shown != null) {
        ProfileView(shown, members, openManga, onBack = { profileUid = null })
        return
    }
    androidx.compose.material3.ScrollableTabRow(selectedTabIndex = page, containerColor = Ink.bg, contentColor = Ink.accent,
        edgePadding = 20.dp) {
        listOf("Início", "Membros", "Ranking", "Meu perfil").forEachIndexed { i, label ->
            androidx.compose.material3.Tab(page == i, { page = i }, text = { Text(label) })
        }
    }
    when (page) {
        0 -> HomeFeed(openManga, openReader)
        1 -> MembersList(members) { profileUid = it }
        2 -> Ranking(members) { profileUid = it }
        else -> me?.let { mine -> members.firstOrNull { it.uid == mine.uid } ?: mine }?.let { ProfileView(it, members, openManga, onBack = null) }
    }

    if (chooseNotify) AlertDialog(onDismissRequest = { chooseNotify = false }, containerColor = Ink.surface,
        title = { Text("Notificações dos amigos") },
        text = {
            Column {
                Text("Leitura de capítulo nunca notifica. O app junta tudo numa notificação só, no máximo uma vez por hora.",
                    color = Ink.muted, fontSize = 13.sp)
                listOf(1 to "Obras compartilhadas comigo e comentários", 2 to "Isso e também as conquistas da turma",
                    0 to "Nenhuma (só o contador na aba Amigos)").forEach { (level, label) ->
                    Row(Modifier.fillMaxWidth().clickable { Community.notifyLevel = level; chooseNotify = false }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(Community.notifyLevel == level, onClick = { Community.notifyLevel = level; chooseNotify = false })
                        Text(label, fontSize = 14.sp)
                    }
                }
            }
        }, confirmButton = {})

    if (confirmLeave) AlertDialog(onDismissRequest = { confirmLeave = false },
        title = { Text("Sair do grupo?") },
        text = { Text("Você deixa de ver a turma, os compartilhamentos e o ranking. Dá para voltar com o código $code.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; scope.launch { Community.leaveGroup() } }) { Text("Sair") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") } })
}

/** Início: obras compartilhadas comigo (com a capa e o botão de adicionar), comentários e conquistas. */
@Composable
private fun HomeFeed(openManga: (String) -> Unit, openReader: (String, String) -> Unit) {
    val events by Community.events.collectAsStateWithLifecycle()
    val shares by Community.shares.collectAsStateWithLifecycle()
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val myUid = Community.myUid
    // Um cartão por pessoa + obra (versões antigas criavam um novo a cada envio).
    val forMe = shares.filter { it.uid != myUid && it.visibleTo(myUid) }.distinctBy { it.uid to it.mangaUrl }
    val feed = events.filter { it.type in setOf("comment", "stars", "done") && it.visibleTo(myUid) }
    if (forMe.isEmpty() && feed.isEmpty()) {
        EmptyState("Nada por aqui ainda", "Obras que os amigos compartilharem com você, comentários nos capítulos e conquistas da turma aparecem aqui.")
        return
    }
    LazyVerticalGrid(GridCells.Adaptive(320.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (forMe.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Compartilhadas com você") }
            items(forMe, key = { "s" + it.id }) { s -> ShareCard(s, mangas.firstOrNull { it.url == s.mangaUrl }?.id, openManga) }
        }
        if (feed.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Comentários e conquistas") }
            items(feed, key = { "e" + it.id }) { e -> EventRow(e, openReader) }
        }
    }
}

@Composable
private fun EventRow(e: Community.Event, openReader: (String, String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mine = e.uid == Community.myUid
    val canOpen = e.type == "comment" && e.chapterId.isNotBlank()
    Row(Modifier.fillMaxWidth().background(Ink.surface, RoundedCornerShape(12.dp))
        .clickable(enabled = canOpen) { scope.launch { openSharedChapter(context, e.mangaUrl, e.mangaId, e.chapterId, openReader) } }
        .padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Avatar(e.photo, e.name, 36)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(Community.describe(e).let { if (mine) it.replaceFirst(e.name.substringBefore(" "), "Você") else it },
                fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (e.type == "comment" && e.text.isNotBlank())
                Text("“${e.text}”", color = Ink.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatDate(e.createdAt, "dd/MM HH:mm") + if (canOpen) " · toque para abrir o capítulo" else "",
                color = Ink.faint, fontSize = 12.sp)
        }
        if (e.cover.isNotBlank()) Box(Modifier.size(44.dp, 62.dp).clip(RoundedCornerShape(6.dp)).background(Ink.raised)) {
            AsyncImage(e.cover, e.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Posição de cada membro pelas estrelas totais. */
private fun rankOf(members: List<Community.Profile>, uid: String) =
    members.sortedByDescending { it.stars }.indexOfFirst { it.uid == uid } + 1

@Composable
private fun MembersList(members: List<Community.Profile>, open: (String) -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (members.isEmpty()) item { Text("Carregando a turma…", color = Ink.muted) }
        items(members.size, key = { members[it].uid }) { i ->
            val p = members[i]
            val isMe = p.uid == Community.myUid
            Row(Modifier.fillMaxWidth().widthIn(max = 820.dp).background(Ink.surface, RoundedCornerShape(12.dp))
                .clickable { open(p.uid) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Avatar(p.photo, p.name, 44)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(p.name + if (isMe) " (você)" else "", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val reading = p.reading.firstOrNull()
                    Text(if (!p.shareReading) "Leitura escondida" else if (reading != null) "Lendo ${reading.title}" else "${p.library.size} obra(s)",
                        color = Ink.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("⭐ ${p.stars}", color = Ink.warning, fontWeight = FontWeight.Bold)
                    Text("${rankOf(members, p.uid)}º no ranking", color = Ink.faint, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun Ranking(members: List<Community.Profile>, open: (String) -> Unit) {
    var weekly by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val ranked = members.sortedByDescending { if (weekly) it.weekStars else it.stars }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
        Row(Modifier.padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.material3.FilterChip(!weekly, { weekly = false }, label = { Text("Geral") })
            androidx.compose.material3.FilterChip(weekly, { weekly = true }, label = { Text("Últimos 7 dias") })
        }
        Text("1 estrela por capítulo lido.", color = Ink.faint, fontSize = 12.sp)
        androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize().widthIn(max = 820.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ranked.size, key = { ranked[it].uid }) { i ->
                val p = ranked[i]
                val medal = when (i) { 0 -> "🥇"; 1 -> "🥈"; 2 -> "🥉"; else -> "${i + 1}º" }
                Row(Modifier.fillMaxWidth().background(if (p.uid == Community.myUid) Ink.accentSoft else Ink.surface, RoundedCornerShape(12.dp))
                    .clickable { open(p.uid) }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(medal, fontSize = 20.sp, modifier = Modifier.width(44.dp))
                    Avatar(p.photo, p.name, 36)
                    Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(horizontal = 12.dp))
                    Text("⭐ ${if (weekly) p.weekStars else p.stars}", color = Ink.warning, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

/** Perfil: foto, estrelas, posição, o que está lendo e a biblioteca com as capas. */
@Composable
private fun ProfileView(p: Community.Profile, members: List<Community.Profile>, openManga: (String) -> Unit, onBack: (() -> Unit)?) {
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val isMe = p.uid == Community.myUid
    var picked by remember { mutableStateOf<Community.LibItem?>(null) }
    LazyVerticalGrid(GridCells.Adaptive(118.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column {
                if (onBack != null) TextButton(onClick = onBack) { Text("← Voltar") }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar(p.photo, p.name, 72)
                    Column(Modifier.padding(start = 16.dp)) {
                        Text(p.name + if (isMe) " (você)" else "", fontWeight = FontWeight.Bold, fontSize = 22.sp)
                        Text("⭐ ${p.stars} estrelas · ${rankOf(members, p.uid)}º no ranking · ⭐ ${p.weekStars} na semana",
                            color = Ink.warning, fontSize = 14.sp)
                        Text("${p.library.size} obra(s) · ${p.library.count { it.total > 0 && it.read >= it.total }} terminada(s)",
                            color = Ink.muted, fontSize = 13.sp)
                    }
                }
                if (isMe) Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Switch(checked = p.shareReading, onCheckedChange = { Community.setShareReading(it) })
                    Text("  Mostrar minha leitura e biblioteca para a turma", color = Ink.muted, fontSize = 13.sp)
                }
                if (!p.shareReading && !isMe) Text("Esta pessoa escondeu a leitura.", color = Ink.faint, modifier = Modifier.padding(top = 12.dp))
                if (p.shareReading && p.reading.isNotEmpty()) {
                    SectionTitle("Lendo agora")
                    p.reading.take(4).forEach { r ->
                        Text("${r.title} · parou em ${r.chapter.ifBlank { "—" }} (${r.chapterIndex} de ${r.total})",
                            fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                if (p.shareReading) SectionTitle("Biblioteca (${p.library.size})")
                if (p.shareReading && p.library.isEmpty())
                    Text(if (isMe) "Sua biblioteca aparece aqui depois de abrir o app com a versão nova." else "Ainda sem obras.",
                        color = Ink.faint, fontSize = 13.sp)
            }
        }
        if (p.shareReading) items(p.library, key = { "l" + it.mangaId }) { item ->
            Column(Modifier.clickable { picked = item }) {
                Box(Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(8.dp)).background(Ink.raised), contentAlignment = Alignment.Center) {
                    Text(item.title.take(1), color = Ink.accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    if (item.cover.isNotBlank()) AsyncImage(item.cover, item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                Text(item.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                Text("${item.read} de ${item.total} lidos", color = Ink.faint, fontSize = 11.sp)
            }
        }
    }
    picked?.let { item -> LibItemDialog(item, mangas.firstOrNull { it.url == item.url }?.id, isMe, openManga) { picked = null } }
}

@Composable
private fun LibItemDialog(item: Community.LibItem, libraryId: String?, isMe: Boolean, openManga: (String) -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = onDone, containerColor = Ink.surface, title = { Text(item.title) },
        text = { Text("${item.read} de ${item.total} capítulos lidos.", color = Ink.muted) },
        confirmButton = {
            if (libraryId != null) Button(onClick = { onDone(); openManga(libraryId) }) { Text("Abrir") }
            else Button(enabled = !busy && !isMe, onClick = {
                busy = true
                scope.launch {
                    try { val id = Updater.add(context, item.url).id; onDone(); openManga(id) }
                    catch (e: Exception) { Toast.makeText(context, e.message ?: "Não consegui adicionar", Toast.LENGTH_LONG).show() }
                    busy = false
                }
            }) { if (busy) SmallSpinner() else Text("Adicionar à biblioteca") }
        },
        dismissButton = { TextButton(onClick = onDone) { Text("Fechar") } })
}

@Composable
private fun SectionTitle(text: String) =
    Text(text, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(top = 8.dp))

@Composable
private fun Panel(content: @Composable () -> Unit) =
    Column(Modifier.fillMaxWidth().background(Ink.surface, RoundedCornerShape(12.dp)).padding(16.dp)) { content() }

@Composable
fun Avatar(photo: String, name: String, size: Int = 40) {
    Box(Modifier.size(size.dp).clip(CircleShape).background(Ink.accentSoft), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Ink.accent, fontWeight = FontWeight.Bold)
        if (photo.isNotBlank()) AsyncImage(photo, name, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
}

/** A capa da obra recomendada, com o botão de adicionar em um toque. */
@Composable
private fun ShareCard(s: Community.Share, libraryId: String?, openManga: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().background(Ink.surface, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Box(Modifier.size(84.dp, 120.dp).clip(RoundedCornerShape(8.dp)).background(Ink.raised), contentAlignment = Alignment.Center) {
            Text(s.title.take(1), color = Ink.accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (s.cover.isNotBlank()) AsyncImage(s.cover, s.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(start = 12.dp)) {
            Text(s.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                Avatar(s.photo, s.name, 20)
                Text("  ${s.name.substringBefore(" ")} compartilhou · ${formatDate(s.createdAt, "dd/MM")}", color = Ink.muted, fontSize = 12.sp)
            }
            if (s.note.isNotBlank()) Text("“${s.note}”", color = Ink.text, fontSize = 13.sp, maxLines = 3,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (libraryId != null) {
                    OutlinedButton(onClick = { openManga(libraryId) }) { Text("Abrir") }
                    Text("  Já está na sua biblioteca", color = Ink.faint, fontSize = 12.sp)
                }
                else Button(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try { openManga(Updater.add(context, s.mangaUrl).id) }
                        catch (e: Exception) { Toast.makeText(context, e.message ?: "Não consegui adicionar", Toast.LENGTH_LONG).show() }
                        busy = false
                    }
                }) { if (busy) SmallSpinner() else Text("Adicionar à biblioteca") }
                if (s.uid == Community.myUid) IconButton(onClick = { Community.deleteShare(s.id) }) {
                    Icon(Icons.Outlined.Delete, "Apagar recomendação", tint = Ink.muted)
                }
            }
        }
    }
}
