package com.mrsantazos.biblioteca.data

/** Dos juegos de la biblioteca que son, o pueden ser, el mismo. */
data class SameGame(
    /** El que se une al otro. */
    val from: GameWithCopies,
    val into: GameWithCopies,
    /** Si hay dudas, no se unen solos: se sugiere al usuario. */
    val sure: Boolean,
    val reason: String,
)

/**
 * Busca juegos repetidos con títulos distintos: ediciones especiales, versiones VR o subtítulos que solo pone alguna
 * tienda. No propone los que tienen el mismo título, porque solo siguen separados si el usuario los separó.
 */
object SameGameFinder {
    /** Quien tiene una de estas palabras y no el otro es un añadido, no el mismo juego. */
    private val extras = setOf(
        "soundtrack", "ost", "dlc", "demo", "beta", "alpha", "prologue", "playtest", "trial", "artbook", "pass", "pack",
        "expansion", "server", "editor", "sdk", "benchmark", "multiplayer", "tools",
    )
    private val subtitle = Regex("^(.+?)(?::| [-–—] )\\s*\\S")

    private class Entry(val item: GameWithCopies) {
        val game = item.game
        val core = TitleNormalizer.core(game.title)
        val loose = TitleNormalizer.looseCore(game.title)
        val words = core.split(' ')
        val compact = core.replace(" ", "")
        val base = subtitle.find(game.title)?.let { TitleNormalizer.core(it.groupValues[1]) }?.takeIf { it != core }
        val extra = game.normalizedTitle.split(' ').filter { it in extras }.toSet()
        val titles = titles(item)
        val stores = item.copies.filterNot { it.manual }.map { it.store }.toSet()
    }

    /** Los títulos con los que se recuerda que un juego es distinto de otro. */
    fun titles(item: GameWithCopies): Set<String> =
        item.copies.mapTo(hashSetOf(item.game.normalizedTitle)) { TitleNormalizer.normalize(it.title) }

    fun find(games: List<GameWithCopies>, keptApart: Collection<KeptApart>): List<SameGame> {
        val entries = games.filter { it.copies.isNotEmpty() }.map(::Entry)
        val apart = keptApart.toHashSet()
        val found = LinkedHashMap<Pair<Long, Long>, SameGame>()

        fun add(a: Entry, b: Entry, sure: Boolean, reason: String) {
            if (a.game.normalizedTitle == b.game.normalizedTitle || a.extra != b.extra) return
            val (into, from) = listOf(a, b).sortedWith(compareBy({ it.game.normalizedTitle.length }, { it.game.id }))
            val key = into.game.id to from.game.id
            if (found[key]?.sure == true || found[key] != null && !sure) return
            if (a.titles.any { x -> b.titles.any { y -> KeptApart.of(x, y) in apart } }) return
            // Si el usuario los ha tratado distinto, que decida él.
            val ratings = setOf(a.game.rating, b.game.rating) - 0
            val alike = a.game.hidden == b.game.hidden && ratings.size < 2
            found[key] = SameGame(from.item, into.item, sure && alike, reason)
        }

        fun group(key: (Entry) -> Any?, sure: Boolean, reason: String) =
            entries.groupBy(key).filterKeys { it != null }.values.forEach { same ->
                same.forEachIndexed { index, a -> same.drop(index + 1).forEach { b -> add(a, b, sure, reason) } }
            }

        group({ it.core }, true, "Solo cambia la edición o la versión")
        group({ it.game.steamAppId }, true, "Son el mismo juego en Steam")
        group({ it.compact }, true, "Solo cambian los espacios del título")
        group({ it.loose }, false, "Uno puede ser una remasterización o una recopilación del otro")

        val byCore = entries.groupBy { it.core }
        // Dos juegos distintos de la misma tienda no son el mismo con otro nombre, sino de la misma saga.
        fun mayMatch(a: Entry, b: Entry) = a !== b && a.stores.none { it in b.stores } &&
            (a.game.steamAppId == null || b.game.steamAppId == null || a.game.steamAppId == b.game.steamAppId)

        fun sameScore(a: Entry, b: Entry) = a.game.metacritic != null && a.game.metacritic == b.game.metacritic
        fun searched(a: Entry) = a.game.infoCheckedAt != null

        for ((base, subtitled) in entries.filter { it.base != null }.groupBy { it.base }) {
            for (short in byCore[base].orEmpty()) {
                val candidates = subtitled.filter { mayMatch(short, it) }
                val same = candidates.filter { sameScore(short, it) }
                // Con dos subtítulos distintos que encajan, no se sabe cuál es.
                val sure = same.map { it.core }.distinct().size == 1
                same.forEach { add(short, it, sure, "Uno lleva subtítulo y tienen la misma nota de Metacritic") }
                candidates.filter { (short.game.metacritic == null || it.game.metacritic == null) && searched(short) && searched(it) }
                    .forEach { add(short, it, false, "Puede ser el mismo juego con subtítulo") }
            }
        }
        for (long in entries) {
            for (length in 1..<long.words.size) {
                if (long.words[length].first().isDigit()) continue // Es otra entrega.
                byCore[long.words.take(length).joinToString(" ")].orEmpty()
                    .filter { mayMatch(it, long) && sameScore(it, long) }
                    .forEach { add(it, long, false, "Empiezan igual y tienen la misma nota de Metacritic") }
            }
        }
        for (similar in entries.filter { it.compact.length >= 8 }.groupBy { it.compact.take(4) }.values) {
            similar.forEachIndexed { index, a ->
                similar.drop(index + 1).filter { mayMatch(a, it) && almostEqual(a.compact, it.compact) }
                    .forEach { add(a, it, false, "Los títulos son casi iguales") }
            }
        }
        return found.values.toList()
    }

    /** Una errata: los mismos números y una letra distinta por cada diez. */
    private fun almostEqual(a: String, b: String): Boolean {
        val limit = maxOf(1, minOf(a.length, b.length) / 10)
        if (kotlin.math.abs(a.length - b.length) > limit || a.filter(Char::isDigit) != b.filter(Char::isDigit)) return false
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val row = IntArray(b.length + 1)
            row[0] = i
            for (j in 1..b.length) {
                val change = if (a[i - 1] == b[j - 1]) 0 else 1
                row[j] = minOf(previous[j] + 1, row[j - 1] + 1, previous[j - 1] + change)
            }
            previous = row
        }
        return previous.last() <= limit
    }
}
