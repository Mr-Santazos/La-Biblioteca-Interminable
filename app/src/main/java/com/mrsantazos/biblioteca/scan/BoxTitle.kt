package com.mrsantazos.biblioteca.scan

/** Consolas para las que se pueden apuntar juegos físicos. */
internal val consoles = listOf(
    "PS5", "PS4", "PS3", "PS2", "PS1", "PSP", "PS Vita", "Switch 2", "Switch", "Wii U", "Wii", "GameCube",
    "Nintendo 64", "SNES", "NES", "3DS", "DS", "Game Boy", "Xbox Series", "Xbox One", "Xbox 360", "Xbox", "PC",
)

/** El nombre de un producto separado en el título del juego y la consola. */
internal data class BoxTitle(val title: String, val platform: String) {
    companion object {
        // En orden: «Xbox One» antes que «Xbox», y «Wii U» antes que «Wii».
        private val platforms = listOf(
            "PS5" to "ps ?5|play ?station ?5",
            "PS4" to "ps ?4|play ?station ?4",
            "PS3" to "ps ?3|play ?station ?3",
            "PS2" to "ps ?2|play ?station ?2",
            "PS1" to "ps ?1|psx|psone|play ?station ?1",
            "PSP" to "psp|play ?station portable",
            "PS Vita" to "(?:ps|play ?station) ?vita",
            "Switch 2" to "(?:nintendo )?switch 2",
            "Switch" to "(?:nintendo )?switch",
            "Wii U" to "(?:nintendo )?wii ?u",
            "Wii" to "(?:nintendo )?wii",
            "GameCube" to "(?:nintendo )?game ?cube",
            "Nintendo 64" to "nintendo 64|n64",
            "SNES" to "snes|super nintendo(?: entertainment system)?",
            "NES" to "nes|nintendo entertainment system",
            "3DS" to "(?:nintendo )?(?:new )?[23]ds(?: xl)?",
            "DS" to "nintendo ds|nds|ds",
            "Game Boy" to "(?:nintendo )?game ?boy(?: colou?r| advance)?|gba|gbc",
            "Xbox Series" to "xbox series(?: x ?[/|&]? ?s| x| s)?",
            "Xbox One" to "xbox ?one",
            "Xbox 360" to "xbox ?360",
            "Xbox" to "xbox",
            "PC" to "pc(?: dvd| cd)?(?:-rom)?|windows",
        )

        private val wholeWords = platforms.map { (name, pattern) ->
            name to Regex("(?<![\\p{L}\\p{N}])(?:$pattern)(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE)
        }

        /** Lo que sobra en cualquier sitio. */
        private const val EXTRAS = "video ?games?|video ?juegos?|sony|microsoft|pal|precintado|sealed"

        /** Al principio, sin «New», «For» ni «PC», que empiezan títulos como «For Honor». */
        private const val BEFORE = "$EXTRAS|juegos?(?: para| de)?|jeu|spiel"

        private const val AFTER = "$EXTRAS|for|para|eur?|uk|esp|spain|españa|import|importación|standard edition|edición estándar"

        /** Lo que, si va solo entre guiones, no es parte del título. */
        private const val ALONE = "$BEFORE|$AFTER|nintendo|play ?station|games?|es|new|nuevo|physical|físico|greatest hits|platinum|" +
            "essentials|playstation hits|nintendo selects|day one(?: edition)?|dvd|cd"

        private val anyPlatform = platforms.joinToString("|") { it.second }
        private val brackets = Regex("\\s*[(\\[][^)\\]]*[)\\]]")
        private val dashes = Regex("\\s+[-–—|]\\s+|\\s*\\|\\s*")
        // «Wii Sports» o «Nintendo Switch Sports» llevan la consola en el título.
        private const val PART_OF_TITLE = "(?![\\s-]+(?:sports?|party|fit|play|music|chess|resort|land|labo|remix)\\b)"
        private val leading = Regex("^(?!pc|windows)(?:$anyPlatform|$BEFORE)$PART_OF_TITLE(?:\\s*[:,/-]\\s*|\\s+)", RegexOption.IGNORE_CASE)
        private val trailing = Regex("(?:\\s*[:,/-]\\s*|\\s+)(?:$anyPlatform|$AFTER)$", RegexOption.IGNORE_CASE)
        private val onlyExtras = Regex("(?:(?:$anyPlatform|$ALONE)[\\s:,/-]*)+", RegexOption.IGNORE_CASE)

        fun platformIn(text: String): String =
            wholeWords.find { (_, words) -> words.containsMatchIn(text) }?.first.orEmpty()

        /** «Sony PS4 - God of War (PAL)» es «God of War», de PS4. */
        fun parse(product: String): BoxTitle {
            val plain = product.replace(brackets, " ").replace(Regex("[™®©]"), "").replace(Regex("\\s+"), " ").trim()
            val kept = plain.split(dashes).map(String::trim).filter { it.isNotEmpty() && !onlyExtras.matches(it) }.joinToString(" - ")
            var title = kept
            while (true) {
                val next = title.replace(leading, "").replace(trailing, "").trim(' ', '-', ',', ':', '/')
                if (next == title || next.isEmpty()) break
                title = next
            }
            return BoxTitle(title, platformIn(product))
        }
    }
}
