package com.mrsantazos.biblioteca.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import androidx.core.content.IntentCompat
import com.mrsantazos.biblioteca.BibliotecaApp
import com.mrsantazos.biblioteca.sync.readableMessage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

sealed interface UpdateState {
    data object None : UpdateState
    data class Available(val update: Update, val error: String? = null) : UpdateState
    data class Downloading(val update: Update, val progress: Float) : UpdateState
    /** Descargada: Android pide confirmación en su propia ventana. */
    data class Installing(val update: Update) : UpdateState
}

class Updater(private val context: Context, private val client: UpdateClient, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.None)
    val state = _state.asStateFlow()

    fun check() {
        if (_state.value != UpdateState.None) return
        scope.launch {
            // Sin conexión simplemente no aparece el botón.
            val update = try { client.check() } catch (e: IOException) { null }
            if (update != null) _state.compareAndSet(UpdateState.None, UpdateState.Available(update))
        }
    }

    fun install() {
        val update = when (val current = _state.value) {
            is UpdateState.Available -> current.update
            is UpdateState.Installing -> current.update
            else -> return
        }
        _state.value = UpdateState.Downloading(update, 0f)
        scope.launch {
            try {
                val apk = File(context.cacheDir, "update.apk")
                client.download(update, apk) { _state.value = UpdateState.Downloading(update, it) }
                _state.value = UpdateState.Installing(update)
                withContext(Dispatchers.IO) { startInstall(apk) }
            } catch (e: IOException) {
                _state.value = UpdateState.Available(update, readableMessage(e))
            }
        }
    }

    fun onInstallFailed(message: String?) {
        val current = _state.value as? UpdateState.Installing ?: return
        _state.value = UpdateState.Available(current.update, message ?: "No se ha instalado la actualización")
    }

    private fun startInstall(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        installer.openSession(installer.createSession(params)).use { session ->
            session.openWrite("update", 0, apk.length()).use { output ->
                apk.inputStream().use { it.copyTo(output) }
                session.fsync(output)
            }
            apk.delete()
            val intent = Intent(context, InstallReceiver::class.java)
            // Android rellena el resultado en este intent, así que tiene que ser modificable.
            val mutable = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val result = PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or mutable)
            session.commit(result.intentSender)
        }
    }
}

class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION ->
                IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                    ?.let { context.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            PackageInstaller.STATUS_SUCCESS -> Unit // La aplicación ya se está reiniciando con la versión nueva.
            else -> {
                val updater = (context.applicationContext as BibliotecaApp).container.updater
                updater.onInstallFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
            }
        }
    }
}
