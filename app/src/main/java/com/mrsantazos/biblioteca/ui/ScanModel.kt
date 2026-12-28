package com.mrsantazos.biblioteca.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrsantazos.biblioteca.AppContainer
import com.mrsantazos.biblioteca.data.Barcode
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.scan.BoxTitle
import com.mrsantazos.biblioteca.scan.ScanSession
import com.mrsantazos.biblioteca.scan.ScannedGame
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/** Conserva lo escaneado aunque Android cierre la aplicación para abrir otra. */
internal class ScanModel(container: AppContainer, saved: SavedStateHandle) : ViewModel() {
    private val repository = container.repository

    val session = ScanSession(
        scope = viewModelScope,
        remembered = { code -> repository.barcode(code)?.let { BoxTitle(it.title, it.platform) } },
        find = container.barcodes::find,
        searchTitles = { text -> container.covers.options(text).map { it.title } },
        save = { games ->
            games.forEach { game ->
                repository.addManual(game.title, Store.PHYSICAL, game.platform)
                game.code?.let { repository.remember(Barcode(it, game.title, game.platform)) }
            }
        },
        start = saved.get<String>(KEY)?.let { Json.decodeFromString<List<ScannedGame>>(it) }.orEmpty(),
    )

    init {
        viewModelScope.launch { session.games.collect { saved[KEY] = Json.encodeToString(it) } }
    }

    private companion object {
        const val KEY = "scanned"
    }
}
