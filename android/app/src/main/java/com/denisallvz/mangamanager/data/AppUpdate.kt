package com.denisallvz.mangamanager.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import java.io.File

/**
 * Atualização remota pelo GitHub Releases (grátis).
 * Uma versão nova é uma release com tag "android-vX.Y.Z" e o .apk anexado.
 * O Android só instala por cima se o APK tiver a mesma assinatura, então um arquivo
 * trocado no caminho é recusado pelo próprio sistema.
 */
object AppUpdate {
    private const val RELEASES = "https://api.github.com/repos/DenisAllvz/automatic_generator_download_pdf_especif_manga/releases?per_page=15"
    private const val TAG_PREFIX = "android-v"
    private const val CHECK_EVERY_MS = 12 * 60 * 60 * 1000L

    data class Release(val version: String, val notes: String, val apkUrl: String, val sizeBytes: Long)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val release: Release) : State
        data class Downloading(val release: Release, val done: Long, val total: Long) : State
        data class Failed(val message: String) : State
    }

    private val _state = MutableStateFlow<State>(State.Idle)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Release ignorada pelo usuário ("depois") nesta execução do app. */
    var dismissed: String? = null

    fun currentVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().removeSuffix("-android")

    /** Procura versão nova. [auto] respeita o intervalo de 12 h e não mostra erros. */
    suspend fun check(context: Context, auto: Boolean = false) {
        val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
        if (auto && System.currentTimeMillis() - prefs.getLong("lastCheck", 0) < CHECK_EVERY_MS) return
        if (_state.value is State.Downloading) return
        _state.value = State.Checking
        val result = runCatching { latest() }
        prefs.edit().putLong("lastCheck", System.currentTimeMillis()).apply()
        _state.value = result.fold(
            onSuccess = { r -> if (r != null && newer(r.version, currentVersion(context))) State.Available(r) else State.UpToDate },
            onFailure = { if (auto) State.Idle else State.Failed("Não consegui procurar atualização: ${it.message}") },
        )
    }

    private suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(RELEASES)
            .header("Accept", "application/vnd.github+json").header("User-Agent", Net.USER_AGENT).build()
        Net.http.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("GitHub respondeu HTTP ${response.code}")
            val arr = JSONArray(response.body!!.string())
            (0 until arr.length()).asSequence().map { arr.getJSONObject(it) }
                .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") && it.optString("tag_name").startsWith(TAG_PREFIX) }
                .mapNotNull { rel ->
                    val assets = rel.optJSONArray("assets") ?: return@mapNotNull null
                    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                        .firstOrNull { it.optString("name").endsWith(".apk") } ?: return@mapNotNull null
                    Release(rel.optString("tag_name").removePrefix(TAG_PREFIX), rel.optString("body"),
                        apk.optString("browser_download_url"), apk.optLong("size"))
                }
                .maxWithOrNull { a, b -> compare(a.version, b.version) }
        }
    }

    private fun parts(v: String) = v.split('.', '-').mapNotNull { it.toIntOrNull() }

    private fun compare(a: String, b: String): Int {
        val x = parts(a); val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }

    fun newer(remote: String, local: String) = compare(remote, local) > 0

    /** Baixa o APK e abre o instalador do Android. */
    suspend fun downloadAndInstall(context: Context, release: Release) {
        try {
            val name = "MangaManager-$TAG_PREFIX${release.version}.apk"
            val dir = File(context.cacheDir, "updates").apply { mkdirs(); listFiles()?.filter { it.name != name }?.forEach { it.delete() } }
            val file = File(dir, name)
            // Já baixado antes (ex.: voltou da tela de permissão): reaproveita.
            if (!(file.exists() && release.sizeBytes > 0 && file.length() == release.sizeBytes)) withContext(Dispatchers.IO) {
                val request = Request.Builder().url(release.apkUrl).header("User-Agent", Net.USER_AGENT).build()
                Net.http.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IllegalStateException("HTTP ${response.code}")
                    val body = response.body!!
                    val total = body.contentLength().takeIf { it > 0 } ?: release.sizeBytes
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(128 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                done += n
                                _state.value = State.Downloading(release, done, total)
                            }
                        }
                    }
                }
            }
            _state.value = State.Available(release)
            install(context, file)
        } catch (e: Exception) {
            _state.value = State.Failed("Falha ao baixar a atualização: ${e.message}")
        }
    }

    /** Sem a permissão "instalar apps desconhecidos", abre a tela do Android para liberar. */
    fun canInstall(context: Context) =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun install(context: Context, file: File) {
        if (!canInstall(context)) { openInstallPermission(context); return }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
