package com.mrsantazos.biblioteca.stores

private val entities = Regex("&(#x?[0-9a-fA-F]+|[a-z]+);")
private val named =
    mapOf("amp" to "&", "quot" to "\"", "apos" to "'", "lt" to "<", "gt" to ">", "nbsp" to " ")

/** Deshace las entidades HTML; las desconocidas se dejan como están. */
internal fun unescapeHtml(text: String): String = entities.replace(text) { match ->
    val name = match.groupValues[1]
    val code = when {
        name.startsWith("#x") -> name.drop(2).toIntOrNull(16)
        name.startsWith("#") -> name.drop(1).toIntOrNull()
        else -> null
    }
    code?.takeIf(Character::isValidCodePoint)?.let { String(Character.toChars(it)) } ?: named[name] ?: match.value
}
