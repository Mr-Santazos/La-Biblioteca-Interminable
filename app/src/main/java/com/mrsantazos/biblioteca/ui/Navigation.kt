package com.mrsantazos.biblioteca.ui

import android.Manifest
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.mrsantazos.biblioteca.AppContainer
import com.mrsantazos.biblioteca.data.Copy
import com.mrsantazos.biblioteca.data.GameWithCopies
import com.mrsantazos.biblioteca.data.Language
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Merge
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.data.Wish
import com.mrsantazos.biblioteca.data.WishSource
import com.mrsantazos.biblioteca.data.counts
import com.mrsantazos.biblioteca.info.Duration
import com.mrsantazos.biblioteca.info.looksEnglish
import com.mrsantazos.biblioteca.scan.ownedKey
import com.mrsantazos.biblioteca.stores.CexClient
import com.mrsantazos.biblioteca.stores.InstantGamingClient
import com.mrsantazos.biblioteca.sync.InfoProgress
import com.mrsantazos.biblioteca.sync.MissingNotice
import com.mrsantazos.biblioteca.sync.readableMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

// No pueden ser privadas: la navegación las lee por reflexión y la aplicación se cerraría al abrirse.
@Serializable internal object LibraryRoute
@Serializable internal object AddRoute
@Serializable internal object ScanRoute
@Serializable internal object SameGamesRoute
@Serializable internal object WishAddRoute
@Serializable internal data class WishImportRoute(val source: String)
@Serializable internal data class WishRoute(val source: String, val externalId: String)
@Serializable internal data object MissingRoute
@Serializable internal data class GameRoute(val id: Long)
@Serializable internal data class CoverWebRoute(val id: Long, val title: String)
@Serializable internal data class LoginRoute(val store: String)

/** Las escrituras viven más que la pantalla: salir enseguida no debe perder el último cambio. */
private val writes: CoroutineScope = MainScope()

@Composable
fun BibliotecaNavigation(container: AppContainer) {
    val nav = rememberNavController()
    val repository = container.repository
    val library = viewModel { LibraryViewModel(repository) }
    val syncing by container.scheduler.isSyncing.collectAsStateWithLifecycle(false)

    val suggestions by repository.suggestions.collectAsStateWithLifecycle(emptyList())
    val download by remember {
        combine(repository.infoCount, container.scheduler.infoWork, InfoProgress::of)
    }.collectAsStateWithLifecycle(null)
    val missing by repository.missing.collectAsStateWithLifecycle(emptyList())
    val seenMissing by container.missingNotice.seen.collectAsStateWithLifecycle()
    // La descarga funciona también sin el permiso; solo se pierde su notificación.
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val continueDownload = {
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        container.scheduler.fetchInfo()
    }
    val retryInfo: () -> Unit = {
        writes.launch {
            repository.retryMissingInfo()
            continueDownload()
        }
    }

    NavHost(nav, startDestination = LibraryRoute) {
        composable<LibraryRoute> {
            val state by library.state.collectAsStateWithLifecycle()
            val filter by library.filter.collectAsStateWithLifecycle()
            val update by container.updater.state.collectAsStateWithLifecycle()
            var tab by rememberSaveable { mutableStateOf(HomeTab.LIBRARY) }
            BackHandler(tab != HomeTab.LIBRARY) { tab = HomeTab.LIBRARY }
            val bar = @Composable { HomeBar(tab) { tab = it } }
            // Cada pestaña recuerda sus filtros y por dónde iba.
            rememberSaveableStateHolder().SaveableStateProvider(tab) {
                when (tab) {
                    HomeTab.LIBRARY -> LibraryScreen(
                        state = state,
                        filter = filter,
                        syncing = syncing,
                        update = update,
                        onUpdate = container.updater::install,
                        onFilter = library::setFilter,
                        onOpenGame = { nav.navigate(GameRoute(it)) },
                        onHide = library::setHidden,
                        onAdd = { nav.navigate(AddRoute) },
                        onAccounts = { tab = HomeTab.ACCOUNTS },
                        download = download,
                        onContinueDownload = continueDownload,
                        onQueue = library::setQueued,
                        onFavorite = library::setFavorite,
                        onPlayed = library::setPlayed,
                        onCompleted = library::setCompleted,
                        suggestions = suggestions.size,
                        onReview = { nav.navigate(SameGamesRoute) },
                        missing = if (download == null && MissingNotice.isNew(missing.counts(), seenMissing)) missing.size else 0,
                        onMissing = { nav.navigate(MissingRoute) },
                        onDismissMissing = { container.missingNotice.markSeen(missing.counts()) },
                        bottomBar = bar,
                    )
                    HomeTab.QUEUE -> {
                        val queue by library.queue.collectAsStateWithLifecycle()
                        val games = queue ?: return@SaveableStateProvider Loading("Próximos juegos", bar)
                        QueueScreen(
                            games = games,
                            onOpenGame = { nav.navigate(GameRoute(it)) },
                            onMove = { id, up -> writes.launch { repository.moveInQueue(id, up) } },
                            onRemove = { library.setQueued(listOf(it), false) },
                            bottomBar = bar,
                        )
                    }
                    HomeTab.WISHES -> WishTab(
                        container,
                        library.wished,
                        library.removedWishes,
                        onOpen = { nav.navigate(WishRoute(it.best.source.name, it.best.externalId)) },
                        onAdd = { nav.navigate(WishAddRoute) },
                        onImport = { nav.navigate(WishImportRoute(it.name)) },
                        bottomBar = bar,
                    )
                    HomeTab.ACCOUNTS -> {
                    val accounts by repository.accounts.collectAsStateWithLifecycle(emptyList())
                    val failingSources by container.sourceHealth.problems.collectAsStateWithLifecycle()
                    val counts by remember {
                        repository.games.map { all -> all.flatMap { it.copies }.groupingBy(Copy::store).eachCount() }
                    }.collectAsStateWithLifecycle(emptyMap())
                    AccountsScreen(
                        accounts = accounts,
                        gameCounts = counts,
                        download = download,
                        failingSources = failingSources,
                        syncing = syncing,
                        onLogin = { nav.navigate(LoginRoute(it.name)) },
                        onUnlink = { store -> writes.launch { container.storeSync.unlink(store) } },
                        onSync = container.scheduler::syncNow,
                        onContinueDownload = continueDownload,
                        onReviewMerges = { nav.navigate(SameGamesRoute) },
                        onRetryInfo = retryInfo,
                        missing = missing.size,
                        onMissing = { nav.navigate(MissingRoute) },
                        bottomBar = bar,
                    )
                    }
                }
            }
        }
        composable<MissingRoute> {
            LaunchedEffect(missing) { if (download == null) container.missingNotice.markSeen(missing.counts()) }
            MissingScreen(
                missing = missing,
                onOpenGame = { nav.navigate(GameRoute(it)) },
                onRetry = {
                    retryInfo()
                    nav.popBackStack(LibraryRoute, false)
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<SameGamesRoute> {
            val merged by remember {
                combine(repository.automaticMerges, repository.games) { merges, games ->
                    val byId = games.associateBy { it.game.id }
                    merges.mapNotNull { merge -> byId[merge.intoId]?.takeIf { merge.copiesIn(it).isNotEmpty() }?.let { merge to it } }
                }.flowOn(Dispatchers.Default)
            }.collectAsStateWithLifecycle(emptyList())
            SameGamesScreen(
                suggestions = suggestions,
                merged = merged,
                onMerge = { writes.launch { repository.merge(it.from.game.id, it.into.game.id) } },
                onKeepApart = { writes.launch { repository.keepApart(it.from.game.id, it.into.game.id) } },
                onUnmerge = {
                    writes.launch {
                        repository.unmerge(it.id)
                        container.scheduler.fetchInfo()
                    }
                },
                onOpenGame = { nav.navigate(GameRoute(it)) },
                onBack = { nav.popBackStack() },
            )
        }
        composable<WishRoute> { entry ->
            val route = entry.toRoute<WishRoute>()
            val wished by library.wished.collectAsStateWithLifecycle()
            val wishes = wished.orEmpty()
            val game = wishes.find { game -> game.wishes.any { it.source.name == route.source && it.externalId == route.externalId } }
            val browser = LocalUriHandler.current
            game?.let { wished ->
                var attempt by remember { mutableIntStateOf(0) }
                WishGameScreen(
                    game = wished,
                    details = wishDetails(container, wished, attempt),
                    onRetry = { attempt++ },
                    onOpenUrl = browser::openUri,
                    onOpenGame = { nav.navigate(GameRoute(it)) },
                    onRemove = { removed ->
                        writes.launch { repository.setWishesRemoved(removed, true) }
                        if (removed.containsAll(wished.wishes)) nav.popBackStack()
                    },
                    onFavorite = { writes.launch { repository.setFavoriteWish(wished.keys, !wished.favorite) } },
                    others = wishes - wished,
                    onMerge = { writes.launch { repository.mergeWishes(wished.key, it.key) } },
                    onSeparate = { writes.launch { repository.separateWish(it.key) } },
                    onBack = { nav.popBackStack() },
                )
            }
        }
        composable<WishAddRoute> {
            AddWishScreen(
                onAdd = { titles ->
                    writes.launch { container.wishlist.add(titles) }
                    nav.popBackStack()
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<WishImportRoute> { entry ->
            val source = WishSource.valueOf(entry.toRoute<WishImportRoute>().source)
            val previous by remember {
                repository.wishes.map { all -> all.count { it.source == source } }
            }.collectAsStateWithLifecycle(0)
            val removed by library.removedWishes.collectAsStateWithLifecycle()
            WishImportScreen(
                title = source.label,
                web = remember { wishWeb(container, source) },
                previous = previous,
                removed = removed.orEmpty().filter { it.source == source }.mapTo(HashSet()) { it.externalId },
                onImport = { wishes, keep ->
                    writes.launch { container.wishlist.import(source, wishes, keep) }
                    nav.popBackStack()
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<GameRoute> { entry ->
            val id = entry.toRoute<GameRoute>().id
            val item by remember(id) { repository.game(id) }.collectAsStateWithLifecycle(null)
            val info by remember(id) { repository.info(id) }.collectAsStateWithLifecycle(null)
            val others by remember(id) {
                repository.games.map { all -> all.map(GameWithCopies::game).filter { it.id != id } }
            }.collectAsStateWithLifecycle(emptyList())
            val merges by remember(id) { repository.merges(id) }.collectAsStateWithLifecycle(emptyList())
            val context = LocalContext.current.applicationContext
            val actions = remember(id) {
                RepositoryGameActions(
                    id,
                    container,
                    onGone = { nav.popBackStack(LibraryRoute, false) },
                    onMerged = { other -> nav.navigate(GameRoute(other)) { popUpTo(LibraryRoute) } },
                    onGoogle = { nav.navigate(CoverWebRoute(id, it)) },
                    onError = { Toast.makeText(context, it, Toast.LENGTH_LONG).show() },
                )
            }
            val languages by remember(id) { repository.languages.map { it[id] } }.collectAsStateWithLifecycle(null)
            // Si aún no se ha traducido con las descargas, se hace al abrir la ficha.
            LaunchedEffect(info) {
                val current = info?.takeIf { it.descriptionEs.isBlank() && looksEnglish(it.description) } ?: return@LaunchedEffect
                container.translator.toSpanish(current.description)?.let { repository.setSpanish(current, it) }
            }
            item?.let { GameScreen(it, info, languages, others, merges, actions, onBack = { nav.popBackStack() }) }
        }
        composable<CoverWebRoute> { entry ->
            val route = entry.toRoute<CoverWebRoute>()
            val scope = rememberCoroutineScope()
            var state by remember { mutableStateOf(LoginState()) }
            CoverWebScreen(
                title = route.title,
                working = state.working,
                error = state.error,
                onPick = { url ->
                    if (!state.working) {
                        state = LoginState(working = true)
                        scope.launch {
                            state = try {
                                repository.chooseCover(route.id, container.coverFiles.fromWeb(url))
                                container.scheduler.fetchInfo()
                                nav.popBackStack()
                                LoginState(working = true)
                            } catch (e: IOException) {
                                LoginState(error = readableMessage(e))
                            }
                        }
                    }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<ScanRoute> {
            val session = viewModel { ScanModel(container, createSavedStateHandle()) }.session
            val owned by remember {
                repository.games.map { all ->
                    all.filter { it.copies.isNotEmpty() }.associate { ownedKey(it.game.title) to it.libraries }
                }.flowOn(Dispatchers.Default)
            }.collectAsStateWithLifecycle(emptyMap())
            val context = LocalContext.current.applicationContext
            ScanScreen(
                session = session,
                owned = owned,
                onSave = {
                    writes.launch {
                        val saved = session.saveReady()
                        container.scheduler.fetchInfo()
                        Toast.makeText(context, if (saved == 1) "1 juego guardado" else "$saved juegos guardados", Toast.LENGTH_LONG).show()
                        if (session.games.value.isEmpty()) nav.popBackStack(LibraryRoute, false)
                    }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<AddRoute> {
            AddGameScreen(
                onScan = { nav.navigate(ScanRoute) },
                onAdd = { titles, store, platform ->
                    writes.launch {
                        val ids = titles.map { repository.addManual(it, store, platform) }
                        container.scheduler.fetchInfo()
                        nav.popBackStack(LibraryRoute, false)
                        ids.singleOrNull()?.let { nav.navigate(GameRoute(it)) }
                    }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable<LoginRoute> { entry ->
            val store = Store.valueOf(entry.toRoute<LoginRoute>().store)
            val scope = rememberCoroutineScope()
            var state by remember { mutableStateOf(LoginState()) }
            val webLogin = remember { container.storeSync.client(store).webLogin() }
            fun link(login: suspend () -> Unit) {
                state = LoginState(working = true)
                scope.launch {
                    state = try {
                        login()
                        container.scheduler.syncNow()
                        nav.popBackStack()
                        LoginState(working = true)
                    } catch (e: IOException) {
                        LoginState(error = readableMessage(e))
                    }
                }
            }
            LoginScreen(
                store = store,
                state = state,
                webLogin = webLogin,
                cookies = container.cookies,
                onCode = { code -> link { container.storeSync.login(store, code) } },
                onSteamKey = { id, key ->
                    link { container.storeSync.link(store, container.steam.loginWithKey(id, key)) }
                },
                onBack = { nav.popBackStack() },
            )
        }
    }
}

private fun wishWeb(container: AppContainer, source: WishSource) = if (source == WishSource.CEX) {
    WishWeb(
        startUrl = CexClient.SITE,
        listUrl = null,
        help = "Inicia sesión y abre tu lista de deseos desde el menú de tu cuenta. En su primera página, pulsa «Importar»: las demás se leen solas.",
        script = CexClient.READ_SCRIPT,
        nextScript = CexClient.NEXT_SCRIPT,
        parse = container.cex::parse,
    )
} else {
    WishWeb(
        startUrl = InstantGamingClient.WISHLIST_URL,
        listUrl = InstantGamingClient.WISHLIST_URL,
        help = "Inicia sesión y abre tu lista de deseos. Cuando la veas, pulsa «Importar».",
        script = InstantGamingClient.READ_SCRIPT,
        nextScript = null,
        parse = container.instantGaming::parse,
    )
}

/** Una pestaña mientras se leen sus juegos, que es un momento. */
@Composable
private fun Loading(title: String, bottomBar: @Composable () -> Unit) =
    NeonScaffold(topBar = { NeonTopBar(title) }, bottomBar = bottomBar) {}

@Composable
private fun wishDetails(container: AppContainer, wished: WishedGame, attempt: Int): WishDetails {
    val owned = wished.owned?.game
    val saved by remember(owned?.id) {
        owned?.let { container.repository.info(it.id) } ?: flowOf(null)
    }.collectAsStateWithLifecycle(null)
    val languages by remember(owned?.id) {
        container.repository.languages.map { all -> owned?.let { all[it.id] } }
    }.collectAsStateWithLifecycle(null)
    // Lo que la biblioteca aún no ha descargado se busca aquí.
    val search = owned?.infoCheckedAt == null
    val found by produceState(WishDetails(loading = search), wished.title, search, attempt) {
        if (!search) {
            value = WishDetails()
            return@produceState
        }
        value = WishDetails(loading = true)
        var appId = wished.steamAppId
        value = try {
            val answer = container.lookup.info(wished.title, wished.steamAppId)
            appId = appId ?: answer?.steamAppId
            WishDetails(answer?.info, answer?.metacritic, answer?.coverUrl)
        } catch (e: IOException) {
            WishDetails(error = readableMessage(e))
        }
        value.info?.takeIf { looksEnglish(it.description) }?.let { info ->
            val spanish = container.translator.toSpanish(info.description).orEmpty()
            value = value.copy(info = info.copy(descriptionEs = spanish))
        }
        appId?.let { id ->
            try {
                value = value.copy(languages = container.languages.find(listOf(id))[id])
            } catch (e: IOException) {
                // Es un extra: la ficha se enseña igual.
            }
        }
        value = value.copy(duration = container.lookup.duration(wished.title))
    }
    if (owned == null) return found
    return found.copy(
        info = saved ?: found.info,
        languages = languages ?: found.languages,
        metacritic = owned.metacritic ?: found.metacritic,
        duration = Duration(owned.durationMain, owned.durationExtra, owned.durationFull)
            .takeIf { it.main != null || it.extra != null || it.full != null } ?: found.duration,
    )
}

@Composable
private fun WishTab(
    container: AppContainer,
    wished: StateFlow<List<WishedGame>?>,
    removedWishes: StateFlow<List<Wish>?>,
    onOpen: (WishedGame) -> Unit,
    onAdd: () -> Unit,
    onImport: (WishSource) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val repository = container.repository
    val games by wished.collectAsStateWithLifecycle()
    val removed by removedWishes.collectAsStateWithLifecycle()
    val status by repository.wishStatus.collectAsStateWithLifecycle(null)
    val refreshing by container.wishlist.refreshing.collectAsStateWithLifecycle()
    val refresh: () -> Unit = { writes.launch { container.wishlist.refresh() } }
    // La primera vez se trae sola. Después, con la sincronización diaria o a mano.
    val never = status?.none { it.source == WishSource.STEAM } == true
    LaunchedEffect(never) { if (never) refresh() }
    WishScreen(
        games ?: return Loading("Lista de deseos", bottomBar),
        status.orEmpty(),
        refreshing,
        refresh,
        onAdd,
        onImport,
        onOpen,
        { writes.launch { repository.setFavoriteWish(it.keys, !it.favorite) } },
        removed.orEmpty(),
        { writes.launch { repository.setWishesRemoved(it, false) } },
        bottomBar,
    )
}

private class RepositoryGameActions(
    private val id: Long,
    private val container: AppContainer,
    private val onGone: () -> Unit,
    private val onMerged: (Long) -> Unit,
    private val onGoogle: (title: String) -> Unit,
    private val onError: (String) -> Unit,
) : GameActions {
    private fun write(block: suspend LibraryRepository.() -> Unit) {
        writes.launch { container.repository.block() }
    }

    override fun setPlayed(played: Boolean) = write { setPlayed(id, played) }
    override fun setCompleted(completed: Boolean) = write { setCompleted(id, completed) }
    override fun setRating(rating: Int) = write { setRating(id, rating) }
    override fun setNotes(notes: String) = write { setNotes(id, notes) }
    override fun setMetacritic(score: Int?) = write { setMetacritic(id, score) }
    override fun setHidden(hidden: Boolean) = write { setHidden(id, hidden) }
    override fun setFavorite(favorite: Boolean) = write { setFavorite(id, favorite) }
    override fun setQueued(queued: Boolean) = write { setQueued(id, queued) }
    override fun setLanguages(audio: Set<Language>, text: Set<Language>, subtitles: Set<Language>) = write {
        setLanguages(id, audio, text, subtitles)
        // Sin ninguno se vuelven a buscar.
        if (audio.isEmpty() && text.isEmpty() && subtitles.isEmpty()) container.scheduler.fetchInfo()
    }

    override suspend fun findCovers(text: String) = container.covers.options(text)

    override fun rename(title: String) = write {
        rename(id, title)
        container.scheduler.fetchInfo()
    }

    override fun split(copy: Copy) = write {
        split(copy.id)
        container.scheduler.fetchInfo()
    }

    override fun unmerge(merge: Merge) = write {
        unmerge(merge.id)
        container.scheduler.fetchInfo()
    }

    override fun chooseCover(url: String) = write {
        chooseCover(id, url)
        container.scheduler.fetchInfo()
    }

    override fun useDevicePhoto(uri: Uri) = write {
        try {
            chooseCover(id, container.coverFiles.fromDevice(uri))
            container.scheduler.fetchInfo()
        } catch (e: IOException) {
            onError(readableMessage(e))
        }
    }

    override fun searchCoverOnGoogle(title: String) = onGoogle(title)

    override fun mergeInto(other: Long) = write {
        merge(id, other)
        onMerged(other)
    }

    override fun deleteCopy(copy: Copy) = write {
        val wasLast = gameCopies(id) <= 1
        deleteManualCopy(copy.id)
        if (wasLast) onGone()
    }

    override fun deleteGame() = write {
        deleteGame(id)
        onGone()
    }
}
