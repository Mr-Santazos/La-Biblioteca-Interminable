package com.mrsantazos.biblioteca

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.stores.EpicClient
import com.mrsantazos.biblioteca.stores.GogClient
import com.mrsantazos.biblioteca.stores.KeystoreCredentialStore
import com.mrsantazos.biblioteca.stores.MetacriticClient
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.sync.StoreSync
import com.mrsantazos.biblioteca.sync.WorkScheduler
import okhttp3.OkHttpClient

class BibliotecaApp : Application() {
    val container by lazy { AppContainer(this) }
}

class AppContainer(context: Context) {
    private val http = OkHttpClient()
    private val database =
        Room.databaseBuilder(context, BibliotecaDatabase::class.java, "biblioteca.db").build()

    val repository = LibraryRepository(database)
    val steam = SteamClient(http)
    val metacritic = MetacriticClient(http)
    val storeSync = StoreSync(
        repository,
        KeystoreCredentialStore(context),
        listOf(steam, EpicClient(http), GogClient(http)),
    )
    val scheduler by lazy { WorkScheduler(context) }
}
