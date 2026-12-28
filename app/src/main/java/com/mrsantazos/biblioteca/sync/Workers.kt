package com.mrsantazos.biblioteca.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import com.mrsantazos.biblioteca.BibliotecaApp
import com.mrsantazos.biblioteca.data.coverCandidates
import com.mrsantazos.biblioteca.stores.HttpStatusException
import com.mrsantazos.biblioteca.stores.StoreException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.IOException
import java.util.concurrent.TimeUnit

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        (applicationContext as BibliotecaApp).container.storeSync.syncAll()
        WorkScheduler(applicationContext).fetchInfo()
        return Result.success()
    }
}

/**
 * Descarga carátulas y fichas, despacio: Steam corta a partir de unas 200 consultas cada 5 minutos.
 */
class InfoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as BibliotecaApp).container
        // Android detiene los trabajos a los 10 minutos; se para antes y se continúa luego.
        val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(8)
        while (System.currentTimeMillis() < deadline) {
            val game = container.repository.nextWithoutInfo() ?: return Result.success()
            try {
                val found = container.gameInfo.find(game.title, game.steamAppId)
                container.repository.setFoundInfo(game.id, found)
                downloadCover(game.id)
            } catch (e: HttpStatusException) {
                if (e.code == 429 || e.code == 403 || e.code >= 500) return Result.retry()
                // Un error propio de este juego no debe bloquear a los demás.
                container.repository.setFoundInfo(game.id, null)
            } catch (e: StoreException) {
                container.repository.setFoundInfo(game.id, null)
            } catch (e: IOException) {
                return Result.retry()
            }
            delay(if (game.steamAppId == null) 3_200 else 1_600)
        }
        return Result.retry()
    }

    /** Deja la carátula guardada en el móvil para que se vea también sin conexión. */
    private suspend fun downloadCover(gameId: Long) {
        val game = (applicationContext as BibliotecaApp).container.repository.currentGame(gameId) ?: return
        val loader = SingletonImageLoader.get(applicationContext)
        for (url in coverCandidates(game)) {
            if (loader.execute(ImageRequest.Builder(applicationContext).data(url).build()) is SuccessResult) return
        }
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

    fun fetchInfo() {
        val request = OneTimeWorkRequestBuilder<InfoWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
            .build()
        work.enqueueUniqueWork("game-info", ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val SYNC_NOW = "sync-now"
    }
}
