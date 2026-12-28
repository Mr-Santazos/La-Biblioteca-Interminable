package com.mrsantazos.biblioteca.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.sync.InfoProgress
import com.mrsantazos.biblioteca.sync.InfoWork
import java.util.Date

/** Cuánto llevan descargado las carátulas y fichas, y con qué juego están. */
@Composable
fun InfoBanner(progress: InfoProgress, onContinue: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val work = progress.work
    val detail = when (work) {
        is InfoWork.Running -> if (work.waiting) "Steam pide ir más despacio. Sigue en un minuto." else work.title
        InfoWork.Queued -> "Esperando para empezar. Hace falta conexión a internet."
        is InfoWork.Paused -> "No se ha podido seguir. Se reintenta a las ${DateFormat.getTimeFormat(context).format(Date(work.resumesAt))}."
        InfoWork.Stopped -> "En pausa."
    }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    when {
                        work !is InfoWork.Running -> "Información: "
                        work.languages != null -> "Buscando idiomas en otras tiendas: "
                        else -> "Descargando información: "
                    } +
                        "${progress.done} de ${progress.total}",
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = if (work is InfoWork.Running) 1 else 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (work !is InfoWork.Running) TextButton(onClick = onContinue) { Text("Seguir ahora") }
        }
        LinearProgressIndicator(
            progress = { progress.done.toFloat() / progress.total },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
