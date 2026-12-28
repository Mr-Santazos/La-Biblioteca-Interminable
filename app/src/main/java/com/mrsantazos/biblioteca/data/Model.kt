package com.mrsantazos.biblioteca.data

import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** De dónde sale una copia. Solo las que tienen [linkable] se sincronizan solas. */
enum class Store(val label: String, val linkable: Boolean = false) {
    STEAM("Steam", linkable = true),
    EPIC("Epic", linkable = true),
    GOG("GOG", linkable = true),
    PHYSICAL("Físico"),
    AMAZON("Amazon"),
    XBOX("Xbox"),
    PLAYSTATION("PlayStation"),
    NINTENDO("Nintendo"),
    EA("EA"),
    UBISOFT("Ubisoft"),
    BATTLENET("Battle.net"),
    ITCH("itch.io"),
    OTHER("Otra"),
}

/** Un juego de la colección, con lo que el usuario opina de él. */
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
    /** Cuándo se buscó la nota. Nulo significa pendiente de buscar. */
    val metacriticCheckedAt: Long? = null,
    val notes: String = "",
    val hidden: Boolean = false,
) {
    val hasUserData get() = played || completed || rating > 0 || notes.isNotBlank()
}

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

/** Estado visible de una cuenta enlazada. Los tokens se guardan aparte, cifrados. */
@Entity(tableName = "accounts")
data class Account(
    @PrimaryKey val store: Store,
    val displayName: String,
    val lastSyncAt: Long? = null,
    val error: String? = null,
    val needsLogin: Boolean = false,
)
