package com.denisallvz.mangamanager.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

fun idFor(url: String): String = UUID.nameUUIDFromBytes(url.trim().toByteArray()).toString()

enum class ReadingMode(val label: String) {
    VERTICAL("Vertical contínuo (como no PC)"),
    RTL("Página a página, direita → esquerda (mangá)"),
    LTR("Página a página, esquerda → direita");

    companion object {
        fun of(name: String?): ReadingMode? = entries.firstOrNull { it.name == name }
    }
}

data class Chapter(
    val url: String,
    val title: String,
    val id: String = idFor(url),
    val pageCount: Int = 0,
    val downloaded: Boolean = false,
    val read: Boolean = false,
    val lastPage: Int = 0,
    val isNew: Boolean = false,
    val foundAt: Long = 0,
    val readAt: Long = 0,
    val bookmarked: Boolean = false,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("url", url).put("title", title).put("pageCount", pageCount)
        .put("downloaded", downloaded).put("read", read).put("lastPage", lastPage)
        .put("isNew", isNew).put("foundAt", foundAt).put("readAt", readAt).put("bookmarked", bookmarked)

    companion object {
        fun fromJson(o: JSONObject) = Chapter(
            url = o.getString("url"), title = o.optString("title"),
            pageCount = o.optInt("pageCount"), downloaded = o.optBoolean("downloaded"),
            read = o.optBoolean("read"), lastPage = o.optInt("lastPage"),
            isNew = o.optBoolean("isNew"), foundAt = o.optLong("foundAt"),
            readAt = o.optLong("readAt"), bookmarked = o.optBoolean("bookmarked"),
        )
    }
}

data class Manga(
    val url: String,
    val title: String,
    val id: String = idFor(url),
    val description: String = "",
    val coverUrl: String = "",
    val source: String = "",
    val chapters: List<Chapter> = emptyList(),
    val addedAt: Long = System.currentTimeMillis(),
    val lastChecked: Long = 0,
    val lastReadAt: Long = 0,
    val readingMode: ReadingMode? = null,
    val checkUpdates: Boolean = true,
    val lastError: String = "",
    /** Motivo quando o site bloqueia downloads automáticos; vazio se baixa normalmente. */
    val blockedReason: String = "",
) {
    val downloadBlocked get() = blockedReason.isNotBlank()
    val unread get() = chapters.count { !it.read }
    val newCount get() = chapters.count { it.isNew }
    val downloadedCount get() = chapters.count { it.downloaded }

    /** Próximo capítulo a ler: o que está em andamento, senão o primeiro não lido. */
    val continueChapter: Chapter?
        get() = chapters.filter { it.readAt > 0 && !it.read }.maxByOrNull { it.readAt }
            ?: chapters.firstOrNull { !it.read }

    fun toJson(): JSONObject = JSONObject()
        .put("url", url).put("title", title).put("description", description)
        .put("coverUrl", coverUrl).put("source", source).put("addedAt", addedAt)
        .put("lastChecked", lastChecked).put("lastReadAt", lastReadAt)
        .put("readingMode", readingMode?.name ?: JSONObject.NULL)
        .put("checkUpdates", checkUpdates).put("lastError", lastError).put("blockedReason", blockedReason)
        .put("chapters", JSONArray().apply { chapters.forEach { put(it.toJson()) } })

    companion object {
        fun fromJson(o: JSONObject): Manga {
            val arr = o.optJSONArray("chapters") ?: JSONArray()
            return Manga(
                url = o.getString("url"), title = o.optString("title"),
                description = o.optString("description"), coverUrl = o.optString("coverUrl"),
                source = o.optString("source"), addedAt = o.optLong("addedAt"),
                lastChecked = o.optLong("lastChecked"), lastReadAt = o.optLong("lastReadAt"),
                readingMode = ReadingMode.of(o.optString("readingMode", "")),
                checkUpdates = o.optBoolean("checkUpdates", true), lastError = o.optString("lastError"), blockedReason = o.optString("blockedReason"),
                chapters = (0 until arr.length()).map { Chapter.fromJson(arr.getJSONObject(it)) },
            )
        }
    }
}

data class Settings(
    val weeklyCheck: Boolean = true,
    val wifiOnly: Boolean = false,
    val autoDownloadNew: Boolean = false,
    val readingMode: ReadingMode = ReadingMode.VERTICAL,
    val keepScreenOn: Boolean = true,
    val lastCheck: Long = 0,
    val lastCheckSummary: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("weeklyCheck", weeklyCheck).put("wifiOnly", wifiOnly)
        .put("autoDownloadNew", autoDownloadNew).put("readingMode", readingMode.name)
        .put("keepScreenOn", keepScreenOn).put("lastCheck", lastCheck)
        .put("lastCheckSummary", lastCheckSummary)

    companion object {
        fun fromJson(o: JSONObject) = Settings(
            weeklyCheck = o.optBoolean("weeklyCheck", true), wifiOnly = o.optBoolean("wifiOnly"),
            autoDownloadNew = o.optBoolean("autoDownloadNew"),
            readingMode = ReadingMode.of(o.optString("readingMode")) ?: ReadingMode.VERTICAL,
            keepScreenOn = o.optBoolean("keepScreenOn", true), lastCheck = o.optLong("lastCheck"),
            lastCheckSummary = o.optString("lastCheckSummary"),
        )
    }
}
