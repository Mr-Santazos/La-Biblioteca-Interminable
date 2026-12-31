package com.mrsantazos.biblioteca.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mrsantazos.biblioteca.data.Game
import com.mrsantazos.biblioteca.data.GameLanguages
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Progress(val label: String) {
    UNPLAYED("Sin jugar"),
    PLAYED("A medias"),
    COMPLETED("Completados"),
}

/** Según lo que se tarda en acabar la historia. */
enum class DurationRange(val label: String, private val minutes: IntRange?) {
    VERY_SHORT("Menos de 5 h", 0..<5 * 60),
    SHORT("De 5 a 15 h", 5 * 60..<15 * 60),
    MEDIUM("De 15 a 30 h", 15 * 60..<30 * 60),
    LONG("De 30 a 60 h", 30 * 60..<60 * 60),
    VERY_LONG("60 h o más", 60 * 60..Int.MAX_VALUE),
    UNKNOWN("Sin datos", null),
    ;

    operator fun contains(duration: Int?) = if (duration == null) this == UNKNOWN else minutes != null && duration in minutes
}

enum class SortBy(val label: String) {
    TITLE("Título"),
    METACRITIC("Nota de Metacritic"),
    RATING("Tu valoración"),
    PLAYTIME("Horas jugadas"),
    DURATION("Más cortos"),
}

/** Dentro de cada filtro basta con cumplir una de las opciones elegidas; hay que cumplir todos los filtros. */
data class LibraryFilter(
    val query: String = "",
    val onlyFavorites: Boolean = false,
    val onlyDuplicated: Boolean = false,
    val progress: Set<Progress> = emptySet(),
    val stores: Set<Store> = emptySet(),
    val genres: Set<String> = emptySet(),
    val durations: Set<DurationRange> = emptySet(),
    val audio: Set<Language> = emptySet(),
    val text: Set<Language> = emptySet(),
    val subtitles: Set<Language> = emptySet(),
    val hidden: Boolean = false,
    val sortBy: SortBy = SortBy.TITLE,
) {
    private fun progressOf(game: Game) = when {
        game.completed -> Progress.COMPLETED
        game.played -> Progress.PLAYED
        else -> Progress.UNPLAYED
    }

    val isActive get() = query.isNotBlank() || onlyFavorites || onlyDuplicated || progress.isNotEmpty() || stores.isNotEmpty() ||
        genres.isNotEmpty() || durations.isNotEmpty() || audio.isNotEmpty() || text.isNotEmpty() || subtitles.isNotEmpty() || hidden

    private fun speaks(languages: GameLanguages?) =
        (audio.isEmpty() || languages?.audioLanguages.orEmpty().any { it in audio }) &&
            (text.isEmpty() || languages?.textLanguages.orEmpty().any { it in text }) &&
            (subtitles.isEmpty() || languages?.subtitleLanguages.orEmpty().any { it in subtitles })

    fun apply(
        games: List<GameWithCopies>,
        genresOf: Map<Long, List<String>> = emptyMap(),
        languagesOf: Map<Long, GameLanguages> = emptyMap(),
    ): List<GameWithCopies> {
        val words = TitleNormalizer.searchable(query).split(' ').filter { it.isNotEmpty() }
        val byTitle = compareBy<GameWithCopies> { TitleNormalizer.searchable(it.game.title) }
        val byMetacritic = compareByDescending<GameWithCopies> { it.game.metacritic ?: -1 }.then(byTitle)
        return games.filter { item ->
            val game = item.game
            val title = if (words.isEmpty()) "" else TitleNormalizer.searchable(game.title)
            // Buscar un juego por su nombre lo encuentra aunque esté oculto.
            (game.hidden == hidden || (game.hidden && words.isNotEmpty())) &&
                (!onlyFavorites || game.favorite) &&
                (!onlyDuplicated || item.isDuplicated) &&
                (stores.isEmpty() || item.copies.any { it.store in stores }) &&
                (genres.isEmpty() || genresOf[game.id].orEmpty().any { it in genres }) &&
                speaks(languagesOf[game.id]) &&
                (durations.isEmpty() || durations.any { game.durationMain in it }) &&
                words.all { it in title } &&
                (progress.isEmpty() || progressOf(game) in progress)
        }.sortedWith(
            when (sortBy) {
                SortBy.TITLE -> byTitle
                SortBy.METACRITIC -> byMetacritic
                SortBy.RATING -> compareByDescending<GameWithCopies> { it.game.rating }.then(byMetacritic)
                SortBy.DURATION -> compareBy<GameWithCopies> { it.game.durationMain ?: Int.MAX_VALUE }.then(byTitle)
                SortBy.PLAYTIME -> compareByDescending<GameWithCopies> { it.playtimeMinutes }.then(byTitle)
            },
        )
    }
}

data class LibraryState(
    val loading: Boolean = true,
    val games: List<GameWithCopies> = emptyList(),
    /** Con qué filtro se han elegido [games]. */
    val filter: LibraryFilter = LibraryFilter(),
    /** Con los ocultos, que no cuentan en lo demás: no se van a jugar. */
    val total: Int = 0,
    val duplicated: Int = 0,
    val favorites: Int = 0,
    /** Jugados sin completar. */
    val halfway: Int = 0,
    val completed: Int = 0,
    val unplayed: Int = 0,
    val hidden: Int = 0,
    val stores: List<Store> = emptyList(),
    val genres: List<String> = emptyList(),
    val audio: List<Language> = emptyList(),
    val text: List<Language> = emptyList(),
    val subtitles: List<Language> = emptyList(),
    /** Todos, también los que no pasan el filtro. */
    val all: List<GameWithCopies> = games,
) {
    companion object {
        fun of(
            games: List<GameWithCopies>,
            genres: Map<Long, List<String>>,
            languages: Map<Long, GameLanguages>,
            filter: LibraryFilter,
        ): LibraryState {
            val visible = games.filterNot { it.game.hidden }
            return LibraryState(
                loading = false,
                games = filter.apply(games, genres, languages),
                filter = filter,
                all = games,
                total = games.size,
                duplicated = visible.count { it.isDuplicated },
                favorites = visible.count { it.game.favorite },
                halfway = visible.count { it.game.played && !it.game.completed },
                completed = visible.count { it.game.completed },
                unplayed = visible.count { !it.game.played && !it.game.completed },
                hidden = games.size - visible.size,
                stores = visible.flatMap { item -> item.copies.map { it.store } }.distinct().sorted(),
                genres = visible.flatMap { genres[it.game.id].orEmpty() }.distinct().sortedBy(TitleNormalizer::searchable),
                audio = Language.MAIN.filter { language -> languages.values.any { language in it.audioLanguages } },
                text = Language.MAIN.filter { language -> languages.values.any { language in it.textLanguages } },
                subtitles = Language.MAIN.filter { language -> languages.values.any { language in it.subtitleLanguages } },
            )
        }
    }
}

class LibraryViewModel(private val repository: LibraryRepository) : ViewModel() {
    private val _filter = MutableStateFlow(LibraryFilter())
    val filter = _filter.asStateFlow()

    val state: StateFlow<LibraryState> = combine(
        repository.games, repository.genres, repository.languages, _filter,
    ) { games, genres, languages, filter ->
        LibraryState.of(games, genres, languages, filter)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState())

    // Nulos hasta que se cargan. Guardan lo último, para que al volver de una ficha la lista no empiece vacía y
    // pierda por dónde iba.
    val queue: StateFlow<List<GameWithCopies>?> = repository.games.map { all ->
        all.filter { it.game.queuePosition != null }.sortedBy { it.game.queuePosition }
    }.kept()

    val wished: StateFlow<List<WishedGame>?> = combine(
        repository.wishes, repository.games, repository.favoriteWishes, repository.wishMerges, WishedGame::group,
    ).kept()

    val removedWishes = repository.removedWishes.kept()

    private fun <T> Flow<T>.kept(): StateFlow<T?> =
        flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private fun forAll(ids: List<Long>, change: suspend LibraryRepository.(Long) -> Unit) {
        viewModelScope.launch { repository.forAll(ids, change) }
    }

    fun setHidden(ids: List<Long>, hidden: Boolean) = forAll(ids) { setHidden(it, hidden) }

    fun setFavorite(ids: List<Long>, favorite: Boolean) = forAll(ids) { setFavorite(it, favorite) }

    fun setQueued(ids: List<Long>, queued: Boolean) = forAll(ids) { setQueued(it, queued) }

    fun setPlayed(ids: List<Long>, played: Boolean) = forAll(ids) { setPlayed(it, played) }

    fun setCompleted(ids: List<Long>, completed: Boolean) = forAll(ids) { setCompleted(it, completed) }

    fun setFilter(change: (LibraryFilter) -> LibraryFilter) = _filter.update(change)
}
