package com.mrsantazos.biblioteca.ui

import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.Account
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.sync.InfoProgress

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    accounts: List<Account>,
    gameCounts: Map<Store, Int>,
    download: InfoProgress?,
    failingSources: Map<String, String>,
    syncing: Boolean,
    onLogin: (Store) -> Unit,
    onUnlink: (Store) -> Unit,
    onSync: () -> Unit,
    onContinueDownload: () -> Unit,
    onRetryInfo: () -> Unit,
    onReviewMerges: () -> Unit,
    onBack: () -> Unit,
    /** Juegos con algo que no se ha encontrado. */
    missing: Int = 0,
    onMissing: () -> Unit = {},
) {
    var unlinking by rememberSaveable { mutableStateOf<Store?>(null) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Cuentas") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            Store.entries.filter { it.linkable }.forEach { store ->
                AccountCard(
                    store = store,
                    account = accounts.find { it.store == store },
                    games = gameCounts[store] ?: 0,
                    onLogin = { onLogin(store) },
                    onUnlink = { unlinking = store },
                )
            }
            if (accounts.isNotEmpty()) {
                Button(onClick = onSync, enabled = !syncing, modifier = Modifier.fillMaxWidth()) {
                    Text(if (syncing) "Sincronizando…" else "Sincronizar ahora")
                }
            }
            Text(
                "Xbox solo informa de los juegos que has abierto alguna vez, y PlayStation y Nintendo, de los " +
                    "digitales. Lo que falte, o lo de otras tiendas, se añade a mano desde «Añadir juego».",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text("Carátulas e información", style = MaterialTheme.typography.titleMedium)
            download?.let { InfoBanner(it, onContinueDownload) }
            if (failingSources.isNotEmpty()) {
                Text(
                    "Webs que fallan ahora: " + failingSources.entries.joinToString { "${it.key} (${it.value})" } +
                        ". Se sigue con las demás. Más tarde puedes repetir la búsqueda con el botón de abajo.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }
            if (missing > 0) {
                OutlinedButton(onClick = onMissing, modifier = Modifier.fillMaxWidth()) {
                    Text("Ver lo que no se ha encontrado ($missing)")
                }
            }
            OutlinedButton(onClick = onRetryInfo, modifier = Modifier.fillMaxWidth()) {
                Text("Buscar la información que falta")
            }
            Text("Juegos repetidos", style = MaterialTheme.typography.titleMedium)
            Text(
                "Las ediciones, las versiones VR y los títulos con subtítulo se unen solos cuando está claro.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(onClick = onReviewMerges, modifier = Modifier.fillMaxWidth()) {
                Text("Revisar las uniones automáticas")
            }
        }
    }
    unlinking?.let { store ->
        AlertDialog(
            onDismissRequest = { unlinking = null },
            title = { Text("¿Desvincular ${store.label}?") },
            text = { Text("Sus juegos saldrán de la biblioteca, salvo los que hayas valorado, completado o anotado.") },
            confirmButton = {
                TextButton(onClick = { onUnlink(store); unlinking = null }) { Text("Desvincular") }
            },
            dismissButton = { TextButton(onClick = { unlinking = null }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun AccountCard(store: Store, account: Account?, games: Int, onLogin: () -> Unit, onUnlink: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(store.label, style = MaterialTheme.typography.titleMedium)
                if (account == null) {
                    Text("Sin enlazar", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Text(listOf(account.displayName, "$games juegos").filter { it.isNotBlank() }.joinToString(", "))
                    account.lastSyncAt?.let {
                        val ago = DateUtils.getRelativeTimeSpanString(it, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                        Text(
                            "Sincronizado: $ago",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    account.error?.let {
                        Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (account == null) Button(onClick = onLogin) { Text("Enlazar") }
                if (account?.needsLogin == true) Button(onClick = onLogin) { Text("Renovar") }
                if (account != null) TextButton(onClick = onUnlink) { Text("Desvincular") }
            }
        }
    }
}
