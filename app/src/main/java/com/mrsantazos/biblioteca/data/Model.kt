package com.mrsantazos.biblioteca.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Ignore
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

/** De dónde sale una copia. Solo las que tienen [linkable] se sincronizan solas. */
enum class Store(val label: String, val linkable: Boolean = false) {
    STEAM("Steam", linkable = true),
    EPIC("Epic", linkable = true),
    GOG("GOG", linkable = true),
    UBISOFT("Ubisoft", linkable = true),
    EA("EA", linkable = true),
    AMAZON("Amazon", linkable = true),
    BATTLENET("Battle.net", linkable = true),
    XBOX("Xbox", linkable = true),
    PLAYSTATION("PlayStation", linkable = true),
    NINTENDO("Nintendo", linkable = true),
    HUMBLE("Humble", linkable = true),
    ITCH("itch.io", linkable = true),
    PHYSICAL("Físico"),
    ROCKSTAR("Rockstar"),
    OTHER("Otra"),
}

/** Un juego de la colección, con lo que el usuario opina de él. */
@Serializable
@Entity(tableName = "games", indices = [Index("normalizedTitle")])
data class Game(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val normalizedTitle: String,
    val coverUrl: String? = null,
    val steamAppId: Long? = null,
    val played: Boolean = false,
    val completed: Boolean = false,
    /** De 1 a 5 estrellas; 0 es sin valorar. */
    val rating: Int = 0,
    val metacritic: Int? = null,
    /** Cuándo se fijó la nota, buscándola o a mano. Con valor, una búsqueda no la cambia. */
    val metacriticCheckedAt: Long? = null,
    /** Cuándo se buscó la ficha. Nulo significa pendiente de buscar. */
    val infoCheckedAt: Long? = null,
    val notes: String = "",
    val hidden: Boolean = false,
    /** La carátula la ha elegido el usuario: una búsqueda no la cambia. */
    @ColumnInfo(defaultValue = "0") val coverChosen: Boolean = false,
    /** Cuándo se comprobó que la carátula se puede descargar. Nulo significa pendiente. */
    val coverCheckedAt: Long? = null,
    /** Minutos que se tarda en acabar la historia, hacerla con extras y completarlo todo. */
    val durationMain: Int? = null,
    val durationExtra: Int? = null,
    val durationFull: Int? = null,
    /** Cuándo se buscó la duración. Nulo significa pendiente. */
    val durationCheckedAt: Long? = null,
    /** Su lugar en la lista de próximos juegos, o nulo si no está en ella. */
    val queuePosition: Int? = null,
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
) {
    val hasUserData get() = played || completed || rating > 0 || notes.isNotBlank() ||
        queuePosition != null || favorite
}

/** Dónde buscar la carátula, de mejor a peor. */
fun coverCandidates(game: Game): List<String> = buildList {
    val steam = game.steamAppId?.let { "https://cdn.cloudflare.steamstatic.com/steam/apps/$it" }
    game.coverUrl?.let { add(it) }
    steam?.let { add("$it/library_600x900.jpg"); add("$it/header.jpg") }
}

/** Información del juego traída de internet. */
@Entity(
    tableName = "game_info",
    foreignKeys = [
        ForeignKey(
            entity = Game::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class GameInfo(
    @PrimaryKey val gameId: Long,
    val description: String = "",
    val genres: String = "",
    val developers: String = "",
    val publishers: String = "",
    val releaseDate: String = "",
    /** Direcciones de las capturas, una por línea. */
    val screenshots: String = "",
    val source: String,
    val sourceUrl: String,
    /** La descripción traducida, si la original no está en castellano. */
    @ColumnInfo(defaultValue = "") val descriptionEs: String = "",
)

/**
 * Los idiomas de un juego, con sus números separados por comas (ver [Language]). Vacíos si no se sabe.
 *
 * @property source la tienda que los ha dado, [BY_HAND] si los puso el usuario, o vacío si es Steam.
 * @property searched las tiendas en las que ya se ha buscado sin encontrar nada, separadas por comas.
 */
@Serializable
@Entity(
    tableName = "game_languages",
    foreignKeys = [
        ForeignKey(
            entity = Game::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class GameLanguages(
    @PrimaryKey val gameId: Long,
    val audio: String = "",
    val text: String = "",
    val subtitles: String = "",
    @ColumnInfo(defaultValue = "") val source: String = "",
    @ColumnInfo(defaultValue = "") val searched: String = "",
) {
    @get:Ignore val audioLanguages get() = Language.parse(audio)
    @get:Ignore val textLanguages get() = Language.parse(text)
    @get:Ignore val subtitleLanguages get() = Language.parse(if (textsIncludeSubtitles) text else subtitles)

    /** Estas tiendas dan una sola lista para los textos y los subtítulos. */
    @get:Ignore val textsIncludeSubtitles get() = source == Store.GOG.label || source == Store.PLAYSTATION.label || source == Store.NINTENDO.label

    @get:Ignore val isEmpty get() = audio.isEmpty() && text.isEmpty() && subtitles.isEmpty()
    @get:Ignore val byHand get() = source == BY_HAND

    companion object {
        const val BY_HAND = "a mano"
    }
}

data class GameOnSteam(val gameId: Long, val steamAppId: Long)

/** @property genres separados por comas, como en [GameInfo]. */
data class GameGenres(val gameId: Long, val genres: String)

/** Una copia de un juego en una biblioteca concreta. */
@Entity(
    tableName = "copies",
    foreignKeys = [
        ForeignKey(
            entity = Game::class,
            parentColumns = ["id"],
            childColumns = ["gameId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("gameId"), Index("store", "externalId", unique = true)],
)
data class Copy(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val gameId: Long,
    val store: Store,
    /** Identificador en la tienda, o uno propio si se añadió a mano. */
    val externalId: String,
    /** Título tal y como lo da la tienda; sirve para separar copias mal unidas. */
    val title: String,
    /** Consola o soporte de las copias físicas, por ejemplo "PS5". */
    val platform: String = "",
    val playtimeMinutes: Int = 0,
    val manual: Boolean = false,
) {
    val libraryLabel get() = if (platform.isBlank()) store.label else "${store.label} · $platform"
}

data class GameWithCopies(
    @Embedded val game: Game,
    @Relation(parentColumn = "id", entityColumn = "gameId") val copies: List<Copy>,
) {
    val libraries: List<String> get() = copies.sortedBy { it.store }.map { it.libraryLabel }.distinct()
    val isDuplicated get() = libraries.size > 1
    val playtimeMinutes get() = copies.sumOf { it.playtimeMinutes }
}

/**
 * Recuerda cómo eran dos juegos antes de unirlos, para poder deshacerlo.
 *
 * [intoId] no es una clave ajena a propósito: si ese juego se une después a otro, su identificador vuelve al
 * deshacer esa segunda unión, y con él las que ya tenía.
 */
@Entity(tableName = "merges", indices = [Index("intoId")])
data class Merge(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val intoId: Long,
    val title: String,
    /** Los dos juegos antes de unirse, en JSON. */
    val from: String,
    val into: String,
    /** Las copias que aportó el juego unido, separadas por comas. */
    val copyIds: String,
    /** Por qué los ha unido la aplicación. Vacío si los unió el usuario. */
    @ColumnInfo(defaultValue = "") val reason: String = "",
    /** Los idiomas que el usuario había puesto al juego unido, en JSON. */
    @ColumnInfo(defaultValue = "") val languages: String = "",
    /** Si esos idiomas pasaron al otro juego, porque no los tenía puestos a mano. */
    @ColumnInfo(defaultValue = "0") val languagesMoved: Boolean = false,
) {
    val automatic get() = reason.isNotEmpty()

    /** Las copias de [item] que vinieron con esta unión y no se han separado una a una. */
    fun copiesIn(item: GameWithCopies): List<Copy> {
        val ids = copyIds.split(',')
        return item.copies.filter { it.id.toString() in ids }
    }
}

/** Dos títulos normalizados que el usuario ha separado, o ha dicho que son juegos distintos: no se vuelven a unir solos. */
@Entity(tableName = "kept_apart", primaryKeys = ["first", "second"])
data class KeptApart(val first: String, val second: String) {
    companion object {
        fun of(a: String, b: String) = if (a <= b) KeptApart(a, b) else KeptApart(b, a)
    }
}

enum class WishSource(val label: String) {
    STEAM("Steam"),
    INSTANT_GAMING("Instant Gaming"),
    CEX("CeX"),

    /** Escritos por el usuario. Si están en Steam, llevan su precio y su dirección. */
    MANUAL("Añadido a mano"),
}

/** Un juego de una lista de deseos, con su precio en euros. */
@Entity(tableName = "wishes", primaryKeys = ["source", "externalId"])
data class Wish(
    val source: WishSource,
    val externalId: String,
    val title: String,
    val url: String,
    val coverUrl: String? = null,
    /** En céntimos. Nulo si ahora no se vende o no se sabe. */
    val price: Int? = null,
    /** Lo que cuesta sin rebaja, en céntimos. */
    val fullPrice: Int? = null,
    val free: Boolean = false,
    /** La consola, en las tiendas que venden juegos físicos. */
    val platform: String? = null,
    /** Borrado por el usuario. Se conserva para que no reaparezca al actualizar la lista, y para poder recuperarlo. */
    @ColumnInfo(defaultValue = "0") val removed: Boolean = false,
) {
    val discount: Int
        get() = if (price == null || fullPrice == null || fullPrice <= price) 0 else ((fullPrice - price) * 100.0 / fullPrice).roundToInt()
}

/** Cómo fue la última actualización de una lista de deseos. */
@Entity(tableName = "wish_status")
data class WishStatus(@PrimaryKey val source: WishSource, val updatedAt: Long? = null, val error: String? = null)

/** Cuántos juegos hay y a cuántos les falta comprobar la ficha, la carátula o la duración. */
data class InfoCount(val total: Int, val pending: Int)

/** Estado visible de una cuenta enlazada. Los tokens se guardan aparte, cifrados. */
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val store: Store,
    val displayName: String,
    val lastSyncAt: Long? = null,
    val error: String? = null,
    val needsLogin: Boolean = false,
)

/**
 * Un juego deseado marcado como favorito. Va aparte de las listas, que se sustituyen al actualizarlas.
 *
 * @property title el título reducido con [TitleNormalizer.core], el mismo en todas las tiendas.
 */
@Entity(tableName = "favorite_wishes")
data class FavoriteWish(@PrimaryKey val title: String)

/** Dos títulos reducidos que el usuario ha dicho que son el mismo juego deseado: [title] va con [into]. */
@Entity(tableName = "wish_merges")
data class WishMerge(@PrimaryKey val title: String, val into: String)

/** Un código de barras ya identificado, para no volver a buscarlo. */
@Entity(tableName = "barcodes")
data class Barcode(
    /** Con 13 cifras. */
    @PrimaryKey val code: String,
    val title: String,
    val platform: String,
)
