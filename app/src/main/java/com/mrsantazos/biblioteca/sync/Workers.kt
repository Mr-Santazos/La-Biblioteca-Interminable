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
import com.mrsantazos.biblioteca.BibliotecaApp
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
        WorkScheduler(applicationContext).fetchMetacritic()
        return Result.success()
    }
}

/** Busca las notas que faltan, despacio: Steam corta a partir de unas 200 consultas cada 5 minutos. */
class MetacriticWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as BibliotecaApp).container
        // Android detiene los trabajos a los 10 minutos; se para antes y se continúa luego.
        val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(8)
        while (System.currentTimeMillis() < deadline) {
            val game = container.repository.nextWithoutMetacritic() ?: return Result.success()
            try {
                val found = container.metacritic.lookup(game.title, game.steamAppId)
                container.repository.setFoundMetacritic(game.id, found.score, found.steamAppId)
                delay(if (game.steamAppId == null) 3_200 else 1_600)
            } catch (e: HttpStatusException) {
                // Un error propio de este juego no debe bloquear a los demás.
                if (e.code != 429 && e.code != 403 && e.code < 500) {
                    container.repository.setFoundMetacritic(game.id, null, null)
                } else {
                    return Result.retry()
                }
            } catch (e: StoreException) {
                container.repository.setFoundMetacritic(game.id, null, null)
            } catch (e: IOException) {
                return Result.retry()
            }
        }
        return Result.retry()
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

    fun fetchMetacritic() {
        val request = OneTimeWorkRequestBuilder<MetacriticWorker>()
            .setConstraints(online)
            .setBackoffCriteria(BackoffPolicy.LINEAR, 1, TimeUnit.MINUTES)
            .build()
        work.enqueueUniqueWork("metacritic", ExistingWorkPolicy.KEEP, request)
    }

    private companion object {
        const val SYNC_NOW = "sync-now"
    }
}
