package com.mrsantazos.biblioteca

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.info.CoverClient
import com.mrsantazos.biblioteca.info.CoverFiles
import com.mrsantazos.biblioteca.info.GameInfoClient
import com.mrsantazos.biblioteca.info.PUBLIC_USER_AGENT
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.stores.AmazonClient
import com.mrsantazos.biblioteca.stores.BattleNetClient
import com.mrsantazos.biblioteca.stores.EaClient
import com.mrsantazos.biblioteca.stores.EpicClient
import com.mrsantazos.biblioteca.stores.GogClient
import com.mrsantazos.biblioteca.stores.HumbleClient
import com.mrsantazos.biblioteca.stores.ItchClient
import com.mrsantazos.biblioteca.stores.KeystoreCredentialStore
import com.mrsantazos.biblioteca.stores.NintendoClient
import com.mrsantazos.biblioteca.stores.PlayStationClient
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.stores.UbisoftClient
import com.mrsantazos.biblioteca.stores.WebViewCookies
import com.mrsantazos.biblioteca.stores.XboxClient
import com.mrsantazos.biblioteca.sync.StoreSync
import com.mrsantazos.biblioteca.sync.WorkScheduler
import com.mrsantazos.biblioteca.update.UpdateClient
import com.mrsantazos.biblioteca.update.Updater
import kotlinx.coroutines.MainScope
import okhttp3.OkHttpClient
import okio.Path.Companion.toOkioPath

class BibliotecaApp : Application(), SingletonImageLoader.Factory {
    val container by lazy { AppContainer(this) }

    /** Las carátulas se guardan fuera de la caché, que Android vacía cuando falta espacio. */
    override fun newImageLoader(context: PlatformContext): ImageLoader = ImageLoader.Builder(context)
        .components { add(OkHttpNetworkFetcherFactory(callFactory = { container.imageHttp })) }
        .diskCache {
            DiskCache.Builder()
                .directory(filesDir.resolve("covers").toOkioPath())
                .maxSizeBytes(1024L * 1024 * 1024)
                .build()
        }
        .build()
}

class AppContainer(context: Context) {
    val http = OkHttpClient()
    val imageHttp = http.newBuilder().addInterceptor { chain ->
        chain.proceed(chain.request().newBuilder().header("User-Agent", PUBLIC_USER_AGENT).build())
    }.build()
    private val database =
        Room.databaseBuilder(context, BibliotecaDatabase::class.java, "biblioteca.db").build()

    /** Para las tiendas que se leen con la sesión de su web: mismas cookies y mismo navegador. */
    val cookies = WebViewCookies()
    private val browserHttp by lazy {
        val userAgent = WebSettings.getDefaultUserAgent(context)
        http.newBuilder().cookieJar(cookies).addInterceptor { chain ->
            chain.proceed(chain.request().newBuilder().header("User-Agent", userAgent).build())
        }.build()
    }

    val repository = LibraryRepository(database)
    val steam by lazy { SteamClient(browserHttp) }
    val sourceHealth = SourceHealth()
    val gameInfo = GameInfoClient(http, health = sourceHealth)
    val covers = CoverClient(http, health = sourceHealth)
    val coverFiles = CoverFiles(context, http)
    val storeSync by lazy {
        StoreSync(
            repository,
            KeystoreCredentialStore(context),
            cookies,
            listOf(
                steam, EpicClient(http), GogClient(http), UbisoftClient(browserHttp), EaClient(browserHttp),
                AmazonClient(http), BattleNetClient(browserHttp), XboxClient(http), PlayStationClient(browserHttp),
                NintendoClient(browserHttp), HumbleClient(browserHttp), ItchClient(http),
            ),
        )
    }
    val scheduler by lazy { WorkScheduler(context) }
    val updater = Updater(context, UpdateClient(http, BuildConfig.VERSION_NAME), MainScope())
}
