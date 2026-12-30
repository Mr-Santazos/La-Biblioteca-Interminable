package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp

/** Escribe juegos en la lista de deseos, uno por línea. */
@Composable
fun AddWishScreen(onAdd: (titles: List<String>) -> Unit, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val titles = text.lines().map { it.trim() }.filter { it.isNotEmpty() }
    NeonScaffold(topBar = { NeonTopBar("Añadir a deseos", onBack) }) { padding ->
        Column(
            Modifier.padding(padding).imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text("Título") },
                supportingText = { Text("Para añadir varios, escribe uno por línea") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                "Si el juego está en Steam con ese título, saldrá con su precio.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Button(
                enabled = titles.isNotEmpty(),
                onClick = { onAdd(titles) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (titles.size > 1) "Añadir ${titles.size} juegos" else "Añadir") }
        }
    }
}
