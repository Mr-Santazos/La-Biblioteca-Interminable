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
        private val byCode = entries.associateBy { it.code }

        fun parse(codes: String): Set<Language> =
            codes.split(',').mapNotNull { byCode[it.toIntOrNull()] }.sorted().toCollection(LinkedHashSet())
    }
}
