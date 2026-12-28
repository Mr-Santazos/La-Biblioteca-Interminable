package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.data.Store

private val consoles = listOf(
    "PS5", "PS4", "PS3", "PS2", "PS1", "PSP", "PS Vita", "Switch 2", "Switch", "Wii U", "Wii", "GameCube",
    "Nintendo 64", "SNES", "NES", "3DS", "DS", "Game Boy", "Xbox Series", "Xbox One", "Xbox 360", "Xbox", "PC",
)

/** Alta a mano. Con un título por línea se pueden añadir varios de golpe. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddGameScreen(onAdd: (titles: List<String>, store: Store, platform: String) -> Unit, onBack: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    var store by rememberSaveable { mutableStateOf(Store.PHYSICAL) }
    var platform by rememberSaveable { mutableStateOf("") }
    val titles = text.lines().map { it.trim() }.filter { it.isNotEmpty() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Añadir juego") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver") }
                },
            )
        },
    ) { padding ->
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
            Text("¿Dónde lo tienes?", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Store.entries.sortedBy { it != Store.PHYSICAL }.forEach {
                    FilterChip(selected = it == store, onClick = { store = it }, label = { Text(it.label) })
                }
            }
            if (store == Store.PHYSICAL) {
                Text("Consola", style = MaterialTheme.typography.titleMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    consoles.forEach {
                        FilterChip(
                            selected = it == platform,
                            onClick = { platform = if (it == platform) "" else it },
                            label = { Text(it) },
                        )
                    }
                }
            }
            Button(
                enabled = titles.isNotEmpty(),
                onClick = { onAdd(titles, store, if (store == Store.PHYSICAL) platform else "") },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (titles.size > 1) "Añadir ${titles.size} juegos" else "Añadir") }
        }
    }
}
