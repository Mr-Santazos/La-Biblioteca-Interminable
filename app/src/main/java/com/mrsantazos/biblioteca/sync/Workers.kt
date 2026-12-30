package com.mrsantazos.biblioteca.sync

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.PERMISSION_GRANTED
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.mrsantazos.biblioteca.BibliotecaApp
import com.mrsantazos.biblioteca.MainActivity
import com.mrsantazos.biblioteca.data.InfoCount
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as BibliotecaApp).container
        container.storeSync.syncAll()
        container.repository.mergeSameGames()
        WorkScheduler(applicationContext).fetchInfo()
        container.wishlist.refresh()
        return Result.success()
    }
}

/**
 * Descarga las fichas y carátulas pendientes.
 *
 * Con la aplicación abierta empieza como servicio en primer plano, que Android no corta a los 10 minutos y sigue
 * con la pantalla apagada. Si no se le permite, va por tandas de 8 minutos encadenadas.
 */
class InfoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    private val container = (applicationContext as BibliotecaApp).container
    private val notifications = NotificationManagerCompat.from(context)

    override suspend fun doWork(): Result {
        container.spanishDetails.refresh()
        val languages = LanguageSearch(container.repository, container.storeLanguages::find)
        val downloads = container.repository.nextWithoutInfo() != null
        if (!downloads && !languages.hasWork()) return Result.success()
        val foreground = try {
            setForeground(getForegroundInfo())
            true
        } catch (e: IllegalStateException) {
            false // Android 12 no deja empezar con la aplicación cerrada.
        }
        val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(8)
        val expired = { !foreground && System.currentTimeMillis() > deadline }
        val outcome = if (downloads) download(expired, foreground) else InfoDownloader.Outcome.DONE
        val searched = languages.run(expired) { title, progress ->
            setProgress(workDataOf(TITLE to title, LANGUAGES to progress.pending, LANGUAGES_TOTAL to progress.total))
            if (foreground) showNotification(title, progress)
        }
        return when {
            outcome == InfoDownloader.Outcome.STUCK -> Result.retry()
            outcome == InfoDownloader.Outcome.MORE || !searched -> {
                container.scheduler.continueInfo()
                Result.success()
            }
            else -> Result.success()
        }
    }

    private suspend fun download(expired: () -> Boolean, foreground: Boolean): InfoDownloader.Outcome {
        val downloader = InfoDownloader(
            container.repository,
            container.sourceHealth,
            container.gameInfo::find,
            container.covers::find,
            container.durations::find,
            ::download,
        )
        val outcome = downloader.run(expired) { title, waiting ->
            setProgress(workDataOf(TITLE to title, WAITING to waiting))
            if (foreground) showNotification(title)
        }
        // Con las notas y las fichas se reconocen más juegos repetidos.
        container.repository.mergeSameGames()
        container.spanishDetails.refresh()
        return outcome
    }

    private suspend fun download(url: String): Boolean {
        val request = ImageRequest.Builder(applicationContext).data(url).build()
        return SingletonImageLoader.get(applicationContext).execute(request) is SuccessResult
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        notifications.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName("Descarga de carátulas")
                .build(),
        )
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        return ForegroundInfo(NOTIFICATION, notification(""), type)
    }

    private suspend fun showNotification(title: String, languages: InfoCount? = null) {
        val allowed = Build.VERSION.SDK_INT < 33 ||
            applicationContext.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PERMISSION_GRANTED
        if (allowed) notifications.notify(NOTIFICATION, notification(title, languages))
    }

    private suspend fun notification(title: String, languages: InfoCount? = null): Notification {
        val count = languages ?: container.repository.infoCount.first()
        val done = count.total - count.pending
        val open = PendingIntent.getActivity(
            applicationContext,
            0,
            Intent(applicationContext, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle((if (languages != null) "Buscando idiomas: " else "Descargando información: ") + "$done de ${count.total}")
            .setContentText(title)
            .setProgress(count.total, done, false)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    companion object {
        const val TITLE = "title"
        const val WAITING = "waiting"
        const val LANGUAGES = "languages"
        const val LANGUAGES_TOTAL = "languagesTotal"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION = 1
    }
}

class WorkScheduler(context: Context) {
    private val work = WorkManager.getInstance(context)
    private val online = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    val isSyncing: Flow<Boolean> = work.getWorkInfosForUniqueWorkFlow(SYNC_NOW)
        .map { infos -> infos.any { !it.state.isFinished } }

    fun scheduleDailySync() {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(1, TimeUnit.DAYS)
            .setConstraints(online)
            .setInitialDelay(1, TimeUnit.DAYS)
            .build()
        work.enqueueUniquePeriodicWork("daily-sync", ExistingPeriodicWorkPolicy.KEEP, request)
    }

    /** Si ya hay una sincronización en marcha, encola otra detrás para incluir la cuenta nueva. */
    fun syncNow() {
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(online).build()
        work.enqueueUniqueWork(SYNC_NOW, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
    }

    /**
     * Empieza ya, aunque hubiera una descarga esperando para reintentarlo. Una que esté en marcha no se toca,
     * porque recogerá también lo nuevo.
     */
    fun fetchInfo() {
        val current = work.getWorkInfosForUniqueWork(GAME_INFO)
        current.addListener(
            {
                val running = current.get().any { it.state == WorkInfo.State.RUNNING }
                work.enqueueUniqueWork(
                    GAME_INFO,
                    if (running) ExistingWorkPolicy.KEEP else ExistingWorkPolicy.REPLACE,
                    infoRequest(),
                )
            },
            Runnable::run,
        )
    }

    /** Para que una tanda encole la siguiente antes de acabar. */
    internal fun continueInfo() {
        work.enqueueUniqueWork(GAME_INFO, ExistingWorkPolicy.APPEND_OR_REPLACE, infoRequest())
    }

    private fun infoRequest() = OneTimeWorkRequestBuilder<InfoWorker>()
        .setConstraints(online)
        .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
        .build()

    val infoWork: Flow<InfoWork> = work.getWorkInfosForUniqueWorkFlow(GAME_INFO).map { infos ->
        val running = infos.find { it.state == WorkInfo.State.RUNNING }
        val queued = infos.find { it.state == WorkInfo.State.ENQUEUED }
        when {
            running != null -> InfoWork.Running(
                running.progress.getString(InfoWorker.TITLE).orEmpty(),
                running.progress.getBoolean(InfoWorker.WAITING, false),
                InfoCount(running.progress.getInt(InfoWorker.LANGUAGES_TOTAL, 0), running.progress.getInt(InfoWorker.LANGUAGES, 0))
                    .takeIf { it.pending > 0 },
            )
            queued == null -> InfoWork.Stopped
            queued.runAttemptCount > 0 -> InfoWork.Paused(queued.nextScheduleTimeMillis)
            else -> InfoWork.Queued
        }
    }

    private companion object {
        const val SYNC_NOW = "sync-now"
        const val GAME_INFO = "game-info"
    }
}
