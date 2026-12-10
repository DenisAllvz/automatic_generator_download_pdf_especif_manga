package com.denisallvz.mangamanager.data

import okhttp3.Request

/**
 * HTTP usado pelos extratores Python dentro do APK. Usa o OkHttp com o TLS e os
 * certificados do próprio Android (mais compatível que o OpenSSL embutido).
 * Redirecionamentos NÃO são seguidos aqui: o Python valida cada destino.
 */
object HttpBridge {
    private val client = Net.http.newBuilder().followRedirects(false).followSslRedirects(false).build()

    class Result(
        @JvmField val status: Int,
        @JvmField val contentType: String,
        @JvmField val location: String,
        @JvmField val body: ByteArray?,
        @JvmField val error: String,
    )

    @JvmStatic
    fun fetch(url: String, referer: String, limit: Long): Result = try {
        val request = Request.Builder().url(url)
            .header("User-Agent", Net.USER_AGENT)
            .header("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.6")
            .apply { if (referer.isNotBlank()) header("Referer", referer) }
            .build()
        client.newCall(request).execute().use { response ->
            val body = response.body
            val declared = body?.contentLength() ?: -1L
            val bytes = if (response.code != 200 || body == null) ByteArray(0)
            else if (declared > limit) null
            else body.byteStream().use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                var total = 0L
                var tooBig = false
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    total += n
                    if (total > limit) { tooBig = true; break }
                    out.write(buffer, 0, n)
                }
                if (tooBig) null else out.toByteArray()
            }
            Result(response.code, response.header("Content-Type").orEmpty(), response.header("Location").orEmpty(), bytes, "")
        }
    } catch (e: Exception) {
        Result(0, "", "", null, "${e.javaClass.simpleName}: ${e.message}")
    }
}
