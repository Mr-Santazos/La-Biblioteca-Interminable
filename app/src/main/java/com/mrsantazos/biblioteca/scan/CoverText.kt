package com.mrsantazos.biblioteca.scan

import com.mrsantazos.biblioteca.data.TitleNormalizer

/** Una línea leída en una foto, con la altura de sus letras y su posición. */
data class TextLine(val text: String, val height: Int, val top: Int)

/** Saca de lo que pone en una portada qué juego puede ser. */
internal object CoverText {
    private val noise = Regex(
        "(?:pegi|www|https?|playstation|nintendo|xbox|sony|microsoft|only on|solo en|official|licensed|seal of quality|edition|" +
            "bit cartridge)\\b.*|ps\\d|(?:series )?x ?[|/]? ?s",
        RegexOption.IGNORE_CASE,
    )

    /** Qué buscar, de más a menos probable: el título suele ser lo que tiene la letra más grande. */
    fun queries(lines: List<TextLine>): List<String> {
        val useful = lines.filter { line -> line.text.count(Char::isLetter) >= 2 && !noise.matches(line.text.trim()) }
        val largest = useful.maxOfOrNull { it.height } ?: return emptyList()
        // Un título puede ocupar varias líneas, y el subtítulo suele ser más pequeño.
        fun from(share: Double) = useful.filter { it.height >= largest * share }.sortedBy { it.top }.joinToString(" ") { it.text.trim() }
        return listOf(from(0.6), from(0.95), from(0.35)).map { it.split(' ').take(8).joinToString(" ") }.distinct().take(2)
    }

    /** Los títulos que mejor encajan con lo leído, sin los que no se parecen. */
    fun rank(titles: List<String>, lines: List<TextLine>): List<String> {
        val read = lines.flatMap { words(it.text) }.toSet()
        return titles.distinctBy(TitleNormalizer::normalize).map { title ->
            val words = words(title)
            val matched = words.filter { word -> read.any { it == word || word.length > 4 && close(word, it) } }
            Triple(title, if (words.isEmpty()) 0.0 else matched.size.toDouble() / words.size, matched.sumOf { it.length })
        }.filter { it.second >= 0.5 }
            .sortedWith(compareByDescending<Triple<String, Double, Int>> { it.second }.thenByDescending { it.third })
            .map { it.first }.take(8)
    }

    private fun words(text: String) = TitleNormalizer.searchable(text).split(' ').filter { it.isNotEmpty() }

    /** Una letra mal leída, como «Ze1da». */
    private fun close(a: String, b: String) = a.length == b.length && a.indices.count { a[it] != b[it] } == 1
}
