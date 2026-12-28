package com.mrsantazos.biblioteca.data

/** Lo que se busca en internet de cada juego. */
enum class MissingKind(val label: String) {
    COVER("Carátula"),
    INFO("Información"),
    METACRITIC("Nota de Metacritic"),
    DURATION("Duración"),
    LANGUAGES("Idiomas"),
}

data class MissingInfo(val item: GameWithCopies, val kinds: Set<MissingKind>)

/**
 * Los juegos con algo que ya se ha buscado y no ha aparecido.
 *
 * @param withInfo los que tienen ficha.
 */
fun findMissing(games: List<GameWithCopies>, withInfo: Set<Long>, languages: Map<Long, GameLanguages>): List<MissingInfo> =
    games.filterNot { it.game.hidden }.mapNotNull { item ->
        val game = item.game
        val searched = game.infoCheckedAt != null
        val kinds = buildSet {
            // Los que están en Steam tienen al menos la imagen de su cabecera.
            if (game.coverCheckedAt != null && coverCandidates(game).isEmpty()) add(MissingKind.COVER)
            if (searched && game.id !in withInfo) add(MissingKind.INFO)
            if (searched && game.metacritic == null) add(MissingKind.METACRITIC)
            if (game.durationCheckedAt != null && listOfNotNull(game.durationMain, game.durationExtra, game.durationFull).isEmpty()) {
                add(MissingKind.DURATION)
            }
            if (searched && languages[game.id]?.isEmpty != false) add(MissingKind.LANGUAGES)
        }
        if (kinds.isEmpty()) null else MissingInfo(item, kinds)
    }.sortedBy { TitleNormalizer.searchable(it.item.game.title) }

fun List<MissingInfo>.counts(): Map<MissingKind, Int> =
    MissingKind.entries.associateWith { kind -> count { kind in it.kinds } }.filterValues { it > 0 }
