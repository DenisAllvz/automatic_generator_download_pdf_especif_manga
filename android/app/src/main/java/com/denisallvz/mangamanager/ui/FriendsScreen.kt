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
fun FriendsScreen(openManga: (String) -> Unit) {
    val user by Community.user.collectAsStateWithLifecycle()
    val me by Community.me.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize()) {
        when {
            !Community.available -> EmptyState("Comunidade desligada",
                "Este APK foi gerado sem a configuração do Firebase. Instale a versão com a comunidade para entrar com o Google.")
            user == null -> SignInCard()
            me == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { SmallSpinner() }
            me!!.groupId.isBlank() -> GroupSetup()
            else -> GroupHome(openManga)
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
private fun GroupHome(openManga: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val me by Community.me.collectAsStateWithLifecycle()
    val group by Community.group.collectAsStateWithLifecycle()
    val members by Community.members.collectAsStateWithLifecycle()
    val shares by Community.shares.collectAsStateWithLifecycle()
    val mangas by Library.mangas.collectAsStateWithLifecycle()
    val events by Community.events.collectAsStateWithLifecycle()
    val problem by Community.problem.collectAsStateWithLifecycle()
    var menu by remember { mutableStateOf(false) }
    var confirmLeave by remember { mutableStateOf(false) }
    var chooseNotify by remember { mutableStateOf(false) }
    var page by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    val code = me?.groupId.orEmpty()
    // Abrir os avisos zera o contador da aba.
    androidx.compose.runtime.LaunchedEffect(page, events.size) { if (page == 0) Community.markSeen() }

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
    androidx.compose.material3.TabRow(selectedTabIndex = page, containerColor = Ink.bg, contentColor = Ink.accent,
        modifier = Modifier.padding(horizontal = 20.dp).widthIn(max = 420.dp)) {
        androidx.compose.material3.Tab(page == 0, { page = 0 }, text = { Text("Avisos") })
        androidx.compose.material3.Tab(page == 1, { page = 1 }, text = { Text("Turma e recomendações") })
    }
    if (page == 0) { Feed(events, mangas, openManga); }
    else LazyVerticalGrid(GridCells.Adaptive(300.dp), modifier = Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth().background(Ink.surface, RoundedCornerShape(12.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("⭐ ${me?.stars ?: 0} estrelas", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Ink.warning)
                    Text("Você ganha 1 estrela por capítulo lido.", color = Ink.muted, fontSize = 12.sp)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Switch(checked = me?.shareReading ?: true, onCheckedChange = { Community.setShareReading(it) })
                    Text("Mostrar minha leitura", color = Ink.muted, fontSize = 12.sp)
                }
            }
        }
        if (shares.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("Recomendações") }
            items(shares, key = { "s" + it.id }) { s ->
                val inLibrary = mangas.firstOrNull { it.url == s.mangaUrl }
                ShareCard(s, inLibrary?.id, openManga)
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("O que a turma está lendo") }
        items(members, key = { "m" + it.uid }) { p -> MemberCard(p, isMe = p.uid == Community.myUid) }
    }

    if (chooseNotify) AlertDialog(onDismissRequest = { chooseNotify = false }, containerColor = Ink.surface,
        title = { Text("Notificações dos amigos") },
        text = {
            Column {
                Text("O app junta tudo numa notificação só, no máximo uma vez por hora.", color = Ink.muted, fontSize = 13.sp)
                listOf(2 to "Tudo (leituras, notas e obras novas também)", 1 to "Só o importante (recomendações, comentários e conquistas)",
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
        text = { Text("Você deixa de ver a leitura e as recomendações do grupo. Dá para voltar com o código $code.") },
        confirmButton = { TextButton(onClick = { confirmLeave = false; scope.launch { Community.leaveGroup() } }) { Text("Sair") } },
        dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancelar") } })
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
                Text("  ${s.name.substringBefore(" ")} recomendou · ${formatDate(s.createdAt, "dd/MM")}", color = Ink.muted, fontSize = 12.sp)
            }
            if (s.note.isNotBlank()) Text("“${s.note}”", color = Ink.text, fontSize = 13.sp, maxLines = 3,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (libraryId != null) OutlinedButton(onClick = { openManga(libraryId) }) { Text("Abrir") }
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

@Composable
private fun MemberCard(p: Community.Profile, isMe: Boolean) {
    Column(Modifier.fillMaxWidth().background(Ink.surface, RoundedCornerShape(12.dp)).padding(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(p.photo, p.name)
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(p.name + if (isMe) " (você)" else "", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("⭐ ${p.stars} · ativo em ${formatDate(p.updatedAt, "dd/MM HH:mm")}", color = Ink.muted, fontSize = 12.sp)
            }
        }
        when {
            !p.shareReading -> Text("Leitura escondida", color = Ink.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            p.reading.isEmpty() -> Text("Ainda não leu nada pelo app", color = Ink.faint, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            else -> p.reading.take(3).forEach { r ->
                Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp, 50.dp).clip(RoundedCornerShape(4.dp)).background(Ink.raised)) {
                        if (r.cover.isNotBlank()) AsyncImage(r.cover, r.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    }
                    Column(Modifier.padding(start = 10.dp).weight(1f)) {
                        Text(r.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Parou em ${r.chapter.ifBlank { "—" }} (${r.chapterIndex} de ${r.total})", color = Ink.muted,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Mural de avisos do grupo, do mais novo para o mais antigo. */
@Composable
private fun Feed(events: List<Community.Event>, mangas: List<com.denisallvz.mangamanager.data.Manga>, openManga: (String) -> Unit) {
    if (events.isEmpty()) {
        EmptyState("Nenhum aviso ainda", "Quando alguém do grupo ler capítulos, der estrelas, adicionar ou recomendar uma obra, aparece aqui.")
        return
    }
    androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxSize(),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(events.size, key = { events[it].id }) { i -> EventRow(events[i], mangas.firstOrNull { it.url == events[i].mangaUrl }?.id, openManga) }
    }
}

@Composable
private fun EventRow(e: Community.Event, libraryId: String?, openManga: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val mine = e.uid == Community.myUid
    Row(Modifier.fillMaxWidth().widthIn(max = 820.dp).background(Ink.surface, RoundedCornerShape(12.dp)).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Avatar(e.photo, e.name, 36)
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(Community.describe(e).let { if (mine) it.replaceFirst(e.name.substringBefore(" "), "Você") else it },
                fontSize = 14.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (e.text.isNotBlank() && e.type in setOf("comment", "share"))
                Text("“${e.text}”", color = Ink.muted, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(formatDate(e.createdAt, "dd/MM HH:mm"), color = Ink.faint, fontSize = 12.sp)
            if (!mine && e.mangaUrl.isNotBlank() && e.type in setOf("share", "add", "done", "read")) Row(Modifier.padding(top = 6.dp)) {
                if (libraryId != null) OutlinedButton(onClick = { openManga(libraryId) }) { Text("Abrir") }
                else OutlinedButton(enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try { openManga(Updater.add(context, e.mangaUrl).id) }
                        catch (ex: Exception) { Toast.makeText(context, ex.message ?: "Não consegui adicionar", Toast.LENGTH_LONG).show() }
                        busy = false
                    }
                }) { if (busy) SmallSpinner() else Text("Adicionar à biblioteca") }
            }
        }
        if (e.cover.isNotBlank()) Box(Modifier.size(44.dp, 62.dp).clip(RoundedCornerShape(6.dp)).background(Ink.raised)) {
            AsyncImage(e.cover, e.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}
