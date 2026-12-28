package com.mrsantazos.biblioteca.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Progress(val label: String) {
    UNPLAYED("Sin jugar"),
    PLAYED("Jugados"),
    COMPLETED("Completados"),
}

enum class SortBy(val label: String) {
    TITLE("Título"),
    METACRITIC("Nota de Metacritic"),
    RATING("Tu valoración"),
    PLAYTIME("Horas jugadas"),
}

data class LibraryFilter(
    val query: String = "",
    val onlyDuplicated: Boolean = false,
    val progress: Progress? = null,
    val store: Store? = null,
    val hidden: Boolean = false,
    val sortBy: SortBy = SortBy.TITLE,
) {
    val isActive get() = query.isNotBlank() || onlyDuplicated || progress != null || store != null || hidden

    fun apply(games: List<GameWithCopies>): List<GameWithCopies> {
        val words = TitleNormalizer.searchable(query).split(' ').filter { it.isNotEmpty() }
        val byTitle = compareBy<GameWithCopies> { TitleNormalizer.searchable(it.game.title) }
        return games.filter { item ->
            val game = item.game
            val title = if (words.isEmpty()) "" else TitleNormalizer.searchable(game.title)
            // Buscar un juego por su nombre lo encuentra aunque esté oculto.
            (game.hidden == hidden || (game.hidden && words.isNotEmpty())) &&
                (!onlyDuplicated || item.isDuplicated) &&
                (store == null || item.copies.any { it.store == store }) &&
                words.all { it in title } &&
                when (progress) {
                    null -> true
                    Progress.UNPLAYED -> !game.played
                    Progress.PLAYED -> game.played
                    Progress.COMPLETED -> game.completed
                }
        }.sortedWith(
            when (sortBy) {
                SortBy.TITLE -> byTitle
                SortBy.METACRITIC -> compareByDescending<GameWithCopies> { it.game.metacritic ?: -1 }.then(byTitle)
                SortBy.RATING -> compareByDescending<GameWithCopies> { it.game.rating }.then(byTitle)
                SortBy.PLAYTIME -> compareByDescending<GameWithCopies> { it.playtimeMinutes }.then(byTitle)
            },
        )
    }
}

data class LibraryState(
    val loading: Boolean = true,
    val games: List<GameWithCopies> = emptyList(),
    val total: Int = 0,
    val duplicated: Int = 0,
    val completed: Int = 0,
    val hidden: Int = 0,
    val stores: List<Store> = emptyList(),
)

class LibraryViewModel(private val repository: LibraryRepository) : ViewModel() {
    private val _filter = MutableStateFlow(LibraryFilter())
    val filter = _filter.asStateFlow()

    val state: StateFlow<LibraryState> = combine(repository.games, _filter) { games, filter ->
        val visible = games.filterNot { it.game.hidden }
        LibraryState(
            loading = false,
            games = filter.apply(games),
            total = visible.size,
            duplicated = visible.count { it.isDuplicated },
            completed = visible.count { it.game.completed },
            hidden = games.size - visible.size,
            stores = visible.flatMap { item -> item.copies.map { it.store } }.distinct().sorted(),
        )
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    fun setHidden(id: Long, hidden: Boolean) {
        viewModelScope.launch { repository.setHidden(id, hidden) }
    }

    fun setFilter(change: (LibraryFilter) -> LibraryFilter) = _filter.update(change)
}
