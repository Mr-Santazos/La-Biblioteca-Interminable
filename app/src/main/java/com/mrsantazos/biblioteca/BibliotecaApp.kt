package com.mrsantazos.biblioteca

import android.app.Application
import android.content.Context
import android.webkit.WebSettings
import androidx.core.content.edit
import androidx.room.Room
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.mrsantazos.biblioteca.data.BibliotecaDatabase
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.TitleNormalizer
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.info.CoverClient
import com.mrsantazos.biblioteca.info.CoverFiles
import com.mrsantazos.biblioteca.info.DurationClient
import com.mrsantazos.biblioteca.info.GameInfoClient
import com.mrsantazos.biblioteca.info.GameLookup
import com.mrsantazos.biblioteca.info.LanguageClient
import com.mrsantazos.biblioteca.info.SourceHealth
import com.mrsantazos.biblioteca.info.SpanishDetails
import com.mrsantazos.biblioteca.info.StoreLanguageClient
import com.mrsantazos.biblioteca.info.Translator
import com.mrsantazos.biblioteca.info.userAgentFor
import com.mrsantazos.biblioteca.scan.BarcodeClient
import com.mrsantazos.biblioteca.stores.AmazonClient
import com.mrsantazos.biblioteca.stores.BattleNetClient
import com.mrsantazos.biblioteca.stores.CexClient
import com.mrsantazos.biblioteca.stores.EaClient
import com.mrsantazos.biblioteca.stores.EpicClient
import com.mrsantazos.biblioteca.stores.GogClient
import com.mrsantazos.biblioteca.stores.HumbleClient
import com.mrsantazos.biblioteca.stores.InstantGamingClient
import com.mrsantazos.biblioteca.stores.ItchClient
import com.mrsantazos.biblioteca.stores.KeystoreCredentialStore
import com.mrsantazos.biblioteca.stores.ManualWishes
import com.mrsantazos.biblioteca.stores.NintendoClient
import com.mrsantazos.biblioteca.stores.PlayStationClient
import com.mrsantazos.biblioteca.stores.SteamClient
import com.mrsantazos.biblioteca.stores.UbisoftClient
import com.mrsantazos.biblioteca.stores.WebViewCookies
import com.mrsantazos.biblioteca.stores.XboxClient
import com.mrsantazos.biblioteca.sync.MissingNotice
import com.mrsantazos.biblioteca.sync.StoreSync
import com.mrsantazos.biblioteca.sync.WishlistSync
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

class AppContainer(private val context: Context) {
    val http = OkHttpClient()
    val imageHttp = http.newBuilder().addInterceptor { chain ->
        val request = chain.request()
        chain.proceed(request.newBuilder().header("User-Agent", userAgentFor(request.url.host)).build())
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
    val barcodes = BarcodeClient(http)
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
    val durations = DurationClient(http, sourceHealth)
    val lookup = GameLookup(gameInfo::find, durations::find)
    val languages = LanguageClient(http, sourceHealth)
    val storeLanguages = StoreLanguageClient(http, sourceHealth)
    val translator = Translator()
    val spanishDetails by lazy { SpanishDetails(repository, languages::find, translator::toSpanish) }
    val instantGaming by lazy { InstantGamingClient(browserHttp) }
    val cex = CexClient(http)
    private val manualWishes by lazy { ManualWishes(gameInfo::find, steam::offers) }
    val wishlist by lazy {
        WishlistSync(
            repository,
            { storeSync.session(Store.STEAM) },
            { steam.wishlist(it) },
            mapOf(
                WishSource.INSTANT_GAMING to { instantGaming.refresh(it) },
                WishSource.MANUAL to { manualWishes.refresh(it) },
                // La última, porque es la más lenta: se pregunta juego a juego.
                WishSource.CEX to { cex.refresh(it) },
            ),
        )
    }
    val scheduler by lazy { WorkScheduler(context) }
    val missingNotice by lazy { MissingNotice(context) }

    /** Reanuda las descargas pendientes. La primera vez tras actualizar, repite antes lo que falló con Wikipedia. */
    suspend fun resumeDownloads() {
        val done = context.getSharedPreferences("once", Context.MODE_PRIVATE)
        if (!done.getBoolean(WIKIPEDIA_FIX, false)) {
            repository.retryAfterWikipediaFix()
            done.edit { putBoolean(WIKIPEDIA_FIX, true) }
        }
        if (!done.getBoolean(ARTICLE_FIX, false)) {
            repository.renameWishKeys(
                old = { TitleNormalizer.coreBeforeArticles(TitleNormalizer.withoutShop(it.title)) },
                new = { TitleNormalizer.core(TitleNormalizer.withoutShop(it.title)) },
            )
            done.edit { putBoolean(ARTICLE_FIX, true) }
        }
        if (!done.getBoolean(LEADING_ARTICLE_FIX, false)) {
            repository.renameWishKeys(
                old = { TitleNormalizer.coreWithArticles(TitleNormalizer.withoutShop(it.title)) },
                new = { TitleNormalizer.core(TitleNormalizer.withoutShop(it.title)) },
            )
            done.edit { putBoolean(LEADING_ARTICLE_FIX, true) }
        }
        repository.mergeSameGames()
        scheduler.fetchInfo()
    }

    val updater = Updater(context, UpdateClient(http, BuildConfig.VERSION_NAME), MainScope())

    private companion object {
        const val WIKIPEDIA_FIX = "wikipedia-fix"
        const val ARTICLE_FIX = "article-fix"
        const val LEADING_ARTICLE_FIX = "leading-article-fix"
    }
}
