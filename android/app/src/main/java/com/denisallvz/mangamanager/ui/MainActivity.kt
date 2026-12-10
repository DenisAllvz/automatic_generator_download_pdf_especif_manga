package com.denisallvz.mangamanager.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import com.denisallvz.mangamanager.work.Jobs

class MainActivity : ComponentActivity() {
    /** Link recebido pelo "Compartilhar" do navegador. */
    val sharedLink = mutableStateOf<String?>(null)
    val requestedTab = mutableStateOf<String?>(null)
    /** Capítulo pedido por uma notificação de comentário: (link da obra, id da obra, id do capítulo). */
    val requestedChapter = mutableStateOf<Triple<String, String, String>?>(null)

    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handle(intent)
        if (Build.VERSION.SDK_INT >= 33 && !Jobs.canNotify(this))
            askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { MangaTheme { App(this) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_SEND) {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
            Regex("""https?://\S+""").find(text)?.let { sharedLink.value = it.value }
        }
        intent.getStringExtra("tab")?.let { requestedTab.value = it }
        val chapterId = intent.getStringExtra("openChapterId")
        if (!chapterId.isNullOrBlank()) requestedChapter.value =
            Triple(intent.getStringExtra("openMangaUrl").orEmpty(), intent.getStringExtra("openMangaId").orEmpty(), chapterId)
    }
}
