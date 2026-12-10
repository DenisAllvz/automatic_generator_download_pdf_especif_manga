package com.denisallvz.mangamanager.data

import com.chaquo.python.Python
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

open class SourceException(message: String) : Exception(message)

/** O site bloqueia downloads automáticos de propósito (verificação anti-robô). Não é contornado. */
class BlockedSourceException(message: String) : SourceException(message)

data class RemoteManga(
    val title: String, val url: String, val description: String,
    val cover: String, val source: String, val chapters: List<Chapter>,
)

/** Chama os extratores Python do desktop (app/extractors) via mm_bridge.py. */
object Sources {
    // Os extratores guardam estado (robots.txt, ritmo por site): uma chamada por vez.
    private val mutex = Mutex()

    private suspend fun call(function: String, url: String): Any = mutex.withLock {
        withContext(Dispatchers.IO) {
            val raw = Python.getInstance().getModule("mm_bridge").callAttr(function, url).toString()
            val result = JSONObject(raw)
            if (!result.optBoolean("ok")) throw SourceException(result.optString("error", "Falha desconhecida."))
            result.get("data")
        }
    }

    private fun chapters(arr: org.json.JSONArray) =
        (0 until arr.length()).map { arr.getJSONObject(it) }.map { Chapter(url = it.getString("url"), title = it.getString("title")) }

    suspend fun mangaInfo(url: String): RemoteManga {
        val d = call("manga_info", url) as JSONObject
        return RemoteManga(
            d.getString("title"), d.getString("url"), d.optString("description"), d.optString("cover"),
            d.optString("source"), chapters(d.getJSONArray("chapters")),
        )
    }

    suspend fun chapterList(url: String): List<Chapter> = chapters(call("chapter_list", url) as org.json.JSONArray)

    suspend fun chapterPages(url: String): Pair<List<String>, String> {
        val d = call("chapter_pages", url) as JSONObject
        val arr = d.getJSONArray("urls")
        return (0 until arr.length()).map { arr.getString(it) } to d.optString("referer")
    }
}

object Net {
    const val USER_AGENT = "MangaManager/3.0 Android (biblioteca pessoal autorizada)"

    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS).readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true).retryOnConnectionFailure(true)
        .build()

    /**
     * Explica a recusa. Alguns sites põem uma verificação anti-robô na frente das imagens
     * ("Checking your browser"); o app não contorna isso, só avisa com clareza.
     */
    internal fun isChallenge(response: okhttp3.Response): Boolean {
        if (response.body?.contentType()?.subtype != "html") return false
        val snippet = runCatching { response.peekBody(16_384).string() }.getOrDefault("")
        return listOf("Checking your browser", "Just a moment", "cf-challenge", "challenge-platform")
            .any { snippet.contains(it, ignoreCase = true) }
    }

    internal fun refusalMessage(code: Int, response: okhttp3.Response): String {
        val host = response.request.url.host
        return if (isChallenge(response))
            "O site $host está com verificação anti-robô e bloqueia downloads automáticos (HTTP $code). " +
                "O app não contorna esse bloqueio: leia pelo navegador ou adicione a obra de outra fonte."
        else "O site $host recusou a imagem (HTTP $code)."
    }

    /** Baixa uma imagem para [target] (via arquivo .part); tenta de novo em falhas temporárias. */
    suspend fun downloadImage(url: String, referer: String, target: File, maxBytes: Long = 25L * 1024 * 1024) =
        withContext(Dispatchers.IO) {
            var lastError: Exception? = null
            for (attempt in 1..3) {
                try {
                    val request = Request.Builder().url(url)
                        .header("User-Agent", USER_AGENT)
                        .header("Accept", "image/avif,image/webp,image/*,*/*;q=0.8")
                        .apply { if (referer.isNotBlank()) header("Referer", referer) }
                        .build()
                    http.newCall(request).execute().use { response ->
                        if (response.code == 429 || response.code >= 500) throw IOException("HTTP ${response.code}")
                        if (!response.isSuccessful) {
                            val msg = refusalMessage(response.code, response)
                            throw if (isChallenge(response)) BlockedSourceException(msg) else SourceException(msg)
                        }
                        val body = response.body ?: throw IOException("Resposta vazia")
                        val type = body.contentType()?.toString().orEmpty()
                        if (type.isNotBlank() && !type.startsWith("image/") && !type.startsWith("application/octet-stream"))
                            throw SourceException("A fonte devolveu algo que não é imagem.")
                        if (body.contentLength() > maxBytes) throw SourceException("Imagem grande demais.")
                        val part = File(target.parentFile, target.name + ".part")
                        part.parentFile?.mkdirs()
                        body.byteStream().use { input ->
                            part.outputStream().use { out ->
                                val buffer = ByteArray(64 * 1024)
                                var total = 0L
                                while (true) {
                                    val n = input.read(buffer)
                                    if (n < 0) break
                                    total += n
                                    if (total > maxBytes) throw SourceException("Imagem grande demais.")
                                    out.write(buffer, 0, n)
                                }
                            }
                        }
                        if (part.length() == 0L) throw IOException("Imagem vazia")
                        if (!part.renameTo(target)) { target.delete(); part.renameTo(target) }
                    }
                    return@withContext
                } catch (e: SourceException) {
                    throw e
                } catch (e: Exception) {
                    lastError = e
                    kotlinx.coroutines.delay(1500L * attempt)
                }
            }
            throw SourceException("Falha ao baixar imagem: ${lastError?.message ?: "erro de rede"}")
        }
}
