package com.mrsantazos.biblioteca.data

/** Los idiomas de Steam, con su número. El orden es el de los filtros. */
enum class Language(val code: Int, val label: String) {
    SPANISH(5, "Castellano"),
    LATIN_AMERICAN(27, "Español de Latinoamérica"),
    ENGLISH(0, "Inglés"),
    GERMAN(1, "Alemán"),
    ARABIC(25, "Árabe"),
    BULGARIAN(23, "Búlgaro"),
    CZECH(19, "Checo"),
    SIMPLIFIED_CHINESE(6, "Chino simplificado"),
    TRADITIONAL_CHINESE(7, "Chino tradicional"),
    KOREAN(4, "Coreano"),
    DANISH(13, "Danés"),
    FINNISH(15, "Finés"),
    FRENCH(2, "Francés"),
    GREEK(24, "Griego"),
    HUNGARIAN(18, "Húngaro"),
    ITALIAN(3, "Italiano"),
    JAPANESE(10, "Japonés"),
    DUTCH(14, "Neerlandés"),
    NORWEGIAN(16, "Noruego"),
    POLISH(12, "Polaco"),
    PORTUGUESE(11, "Portugués"),
    BRAZILIAN(22, "Portugués de Brasil"),
    ROMANIAN(20, "Rumano"),
    RUSSIAN(8, "Ruso"),
    SWEDISH(17, "Sueco"),
    THAI(9, "Tailandés"),
    TURKISH(21, "Turco"),
    UKRAINIAN(26, "Ucraniano"),
    VIETNAMESE(28, "Vietnamita"),
    ;

    companion object {
        /** Los que interesan, por orden. */
        val MAIN = listOf(SPANISH, LATIN_AMERICAN, ENGLISH)

        /** Solo los que interesan. Si no hay ninguno, todos. */
        fun relevant(languages: Collection<Language>): List<Language> =
            MAIN.filter { it in languages }.ifEmpty { languages.sorted() }

        private val byCode = entries.associateBy { it.code }

        fun parse(codes: String): Set<Language> =
            codes.split(',').mapNotNull { byCode[it.toIntOrNull()] }.sorted().toCollection(LinkedHashSet())

        /** El idioma de un código como «es-ES» o «pt_BR», o de un nombre en inglés, según lo escriba cada tienda. */
        fun of(name: String): Language? {
            val tag = name.trim().lowercase().replace('_', '-')
            return byTag[tag] ?: byTag[tag.substringBefore('-')]
                ?.let { if (it == SPANISH) LATIN_AMERICAN else it }
        }

        private val byTag = buildMap {
            fun add(language: Language, vararg tags: String) = tags.forEach { put(it, language) }
            add(SPANISH, "es", "es-es", "spanish")
            add(LATIN_AMERICAN, "es-mx", "es-419", "esla")
            add(ENGLISH, "en", "english")
            add(GERMAN, "de", "german")
            add(ARABIC, "ar", "arabic")
            add(BULGARIAN, "bg", "bl", "bulgarian")
            add(CZECH, "cs", "cz", "czech")
            add(SIMPLIFIED_CHINESE, "zh", "cn", "zh-cn", "zh-hans", "chinese", "simplified-chinese")
            add(TRADITIONAL_CHINESE, "zh-tw", "zh-hk", "zh-hant", "ch", "traditional-chinese")
            add(KOREAN, "ko", "korean")
            add(DANISH, "da", "danish")
            add(FINNISH, "fi", "finnish")
            add(FRENCH, "fr", "french")
            add(GREEK, "el", "gr", "gk", "greek")
            add(HUNGARIAN, "hu", "hungarian")
            add(ITALIAN, "it", "italian")
            add(JAPANESE, "ja", "jp", "japanese")
            add(DUTCH, "nl", "dutch")
            add(NORWEGIAN, "no", "nb", "nn", "norwegian")
            add(POLISH, "pl", "polish")
            add(PORTUGUESE, "pt", "pt-pt", "portuguese")
            add(BRAZILIAN, "pt-br", "br", "brazilian-portuguese")
            add(ROMANIAN, "ro", "romanian")
            add(RUSSIAN, "ru", "russian")
            add(SWEDISH, "sv", "sb", "swedish")
            add(THAI, "th", "thai")
            add(TURKISH, "tr", "turkish")
            add(UKRAINIAN, "uk", "ukrainian")
            add(VIETNAMESE, "vi", "vietnamese")
        }
    }
}
