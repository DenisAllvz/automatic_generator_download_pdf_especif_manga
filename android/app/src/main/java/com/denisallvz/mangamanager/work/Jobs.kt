package com.denisallvz.mangamanager.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.denisallvz.mangamanager.R
import com.denisallvz.mangamanager.data.Downloads
import com.denisallvz.mangamanager.data.Library
import com.denisallvz.mangamanager.data.Updater
import com.denisallvz.mangamanager.ui.MainActivity
import java.util.concurrent.TimeUnit

object Jobs {
    const val CHANNEL_UPDATES = "updates"
    const val CHANNEL_DOWNLOADS = "downloads"
    private const val WEEKLY = "weekly-check"
    const val CHECK_NOW = "check-now"
    private const val DOWNLOADS = "downloads"
    const val CHANNEL_COMMUNITY = "community"
    private const val COMMUNITY = "community-check"

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_UPDATES, "Capítulos novos", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "Aviso quando a checagem encontra capítulos novos" })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DOWNLOADS, "Downloads", NotificationManager.IMPORTANCE_LOW)
            .apply { description = "Progresso dos capítulos sendo baixados" })
        nm.createNotificationChannel(NotificationChannel(CHANNEL_COMMUNITY, "Avisos dos amigos", NotificationManager.IMPORTANCE_DEFAULT)
            .apply { description = "Recomendações, comentários e conquistas do seu grupo" })
    }

    /** Confere os avisos do grupo a cada hora (o Android pode atrasar para poupar bateria). */
    fun scheduleCommunity(context: Context) {
        val request = PeriodicWorkRequestBuilder<CommunityWorker>(1, TimeUnit.HOURS, 20, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(COMMUNITY, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Uma notificação só, com o resumo (nunca uma por aviso). */
    fun notifyCommunity(context: Context, events: List<com.denisallvz.mangamanager.data.Community.Event>) {
        if (events.isEmpty() || !canNotify(context)) return
        val lines = events.take(6).map { com.denisallvz.mangamanager.data.Community.describe(it) }
        val title = if (events.size == 1) lines.first() else "${events.size} novidades da turma"
        val notification = NotificationCompat.Builder(context, CHANNEL_COMMUNITY)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(title)
            .setContentText(if (events.size == 1) events.first().title else lines.first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines.joinToString("\n")))
            .setContentIntent(events.singleOrNull()?.takeIf { it.type == "comment" && it.chapterId.isNotBlank() }
                ?.let { openChapterIntent(context, it.mangaUrl, it.mangaId, it.chapterId) } ?: openAppIntent(context, "friends"))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(1003, notification)
    }

    /** Toque na notificação de comentário: abre o capítulo comentado (adiciona a obra se preciso). */
    fun openChapterIntent(context: Context, mangaUrl: String, mangaId: String, chapterId: String): PendingIntent = PendingIntent.getActivity(
        context, chapterId.hashCode(),
        Intent(context, MainActivity::class.java).putExtra("openMangaUrl", mangaUrl).putExtra("openMangaId", mangaId)
            .putExtra("openChapterId", chapterId).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun network(context: Context) = Constraints.Builder()
        .setRequiredNetworkType(if (Library.settings.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
        .build()

    /** Checagem automática uma vez por semana (o Android escolhe o melhor momento dentro da janela). */
    fun scheduleWeekly(context: Context, replace: Boolean = false) {
        val wm = WorkManager.getInstance(context)
        if (!Library.settings.value.weeklyCheck) {
            wm.cancelUniqueWork(WEEKLY); return
        }
        val request = PeriodicWorkRequestBuilder<UpdateWorker>(7, TimeUnit.DAYS, 12, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(if (Library.settings.value.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true).build())
            .build()
        wm.enqueueUniquePeriodicWork(WEEKLY,
            if (replace) ExistingPeriodicWorkPolicy.UPDATE else ExistingPeriodicWorkPolicy.KEEP, request)
    }

    fun checkNow(context: Context) {
        val request = OneTimeWorkRequestBuilder<UpdateWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(CHECK_NOW, ExistingWorkPolicy.KEEP, request)
    }

    fun startDownloads(context: Context) {
        val request = OneTimeWorkRequestBuilder<DownloadWorker>()
            .setConstraints(network(context))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .build()
        // APPEND: se já existe um worker rodando, o novo só confere a fila depois dele.
        WorkManager.getInstance(context).enqueueUniqueWork(DOWNLOADS, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    fun openAppIntent(context: Context, tab: String): PendingIntent = PendingIntent.getActivity(
        context, tab.hashCode(),
        Intent(context, MainActivity::class.java).putExtra("tab", tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    fun canNotify(context: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun notifyNewChapters(context: Context, summary: List<Pair<String, Int>>) {
        if (summary.isEmpty() || !canNotify(context)) return
        val total = summary.sumOf { it.second }
        val lines = summary.joinToString("\n") { (title, n) -> "$title: $n novo${if (n > 1) "s" else ""}" }
        val notification = NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("$total capítulo${if (total > 1) "s" else ""} novo${if (total > 1) "s" else ""}")
            .setContentText(summary.joinToString(", ") { it.first })
            .setStyle(NotificationCompat.BigTextStyle().bigText(lines))
            .setContentIntent(openAppIntent(context, "updates"))
            .setAutoCancel(true)
            .build()
        @Suppress("MissingPermission")
        NotificationManagerCompat.from(context).notify(1001, notification)
    }
}

class UpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo() = foreground(applicationContext, 2003, "Procurando capítulos novos…", 0, 0)

    override suspend fun doWork(): Result {
        val result = Updater.checkAll(applicationContext)
        Jobs.notifyNewChapters(applicationContext, result)
        return Result.success()
    }
}

class CommunityWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val events = runCatching { com.denisallvz.mangamanager.data.Community.pendingNotifications(applicationContext) }
            .getOrElse { return Result.retry() }
        Jobs.notifyCommunity(applicationContext, events)
        return Result.success()
    }
}

class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun getForegroundInfo() = foreground(applicationContext, 2002, "Baixando capítulos…", 0, 0)

    override suspend fun doWork(): Result {
        runCatching { setForeground(getForegroundInfo()) }
        Downloads.runQueue { task, remaining ->
            val info = foreground(applicationContext, 2002, "${task.mangaTitle} · ${task.chapterTitle}",
                Downloads.tasks.value.firstOrNull { it.chapterId == task.chapterId }?.done ?: 0,
                Downloads.tasks.value.firstOrNull { it.chapterId == task.chapterId }?.total ?: 0,
                "$remaining na fila")
            runCatching { setForegroundAsync(info) }
        }
        return Result.success()
    }
}

private fun foreground(context: Context, id: Int, title: String, done: Int, total: Int, sub: String = ""): ForegroundInfo {
    val notification = NotificationCompat.Builder(context, Jobs.CHANNEL_DOWNLOADS)
        .setSmallIcon(R.drawable.ic_launcher_foreground)
        .setContentTitle(title)
        .setContentText(sub.ifBlank { null })
        .setOngoing(true).setOnlyAlertOnce(true).setSilent(true)
        .setProgress(total, done, total == 0)
        .setContentIntent(Jobs.openAppIntent(context, "downloads"))
        .build()
    return if (Build.VERSION.SDK_INT >= 29)
        ForegroundInfo(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    else ForegroundInfo(id, notification)
}
