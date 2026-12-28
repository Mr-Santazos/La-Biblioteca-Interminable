package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.Account
import com.mrsantazos.biblioteca.data.LibraryRepository
import com.mrsantazos.biblioteca.data.Store
import com.mrsantazos.biblioteca.stores.CredentialStore
import com.mrsantazos.biblioteca.stores.Credentials
import com.mrsantazos.biblioteca.stores.LoginRequiredException
import com.mrsantazos.biblioteca.stores.SessionCookies
import com.mrsantazos.biblioteca.stores.StoreClient
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** Enlaza cuentas y trae sus bibliotecas, dejando constancia de los fallos en cada cuenta. */
class StoreSync(
    private val repository: LibraryRepository,
    private val credentials: CredentialStore,
    private val cookies: SessionCookies,
    clients: List<StoreClient>,
) {
    private val clients = clients.associateBy { it.store }
    private val mutex = Mutex()

    fun client(store: Store): StoreClient = clients.getValue(store)

    /** Entra con lo que haya devuelto la tienda. Si no vale, deja la web lista para volver a intentarlo. */
    suspend fun login(store: Store, code: String) {
        val session = try {
            client(store).login(code)
        } catch (e: LoginRequiredException) {
            cookies.clear(client(store).cookieUrls)
            throw e
        }
        link(store, session)
    }

    suspend fun link(store: Store, session: Credentials) {
        // Si se entra con otra cuenta, los juegos de la anterior no deben mezclarse.
        val previous = credentials.get(store)
        if (previous != null && previous.accountId != session.accountId) repository.unlink(store)
        credentials.save(store, session)
        val lastSync = repository.account(store)?.lastSyncAt
        repository.saveAccount(Account(store, session.displayName, lastSync))
    }

    suspend fun unlink(store: Store) = mutex.withLock {
        credentials.delete(store)
        cookies.clear(client(store).cookieUrls)
        repository.unlink(store)
    }

    /** La sesión de una tienda enlazada, renovada si hace falta. Nulo si no está enlazada. */
    suspend fun session(store: Store): Credentials? = mutex.withLock {
        val saved = credentials.get(store) ?: return null
        client(store).refresh(saved).also { if (it != saved) credentials.save(store, it) }
    }

    suspend fun syncAll() = mutex.withLock {
        repository.linkedAccounts().forEach { sync(it) }
    }

    private suspend fun sync(account: Account) {
        val store = account.store
        val updated = try {
            val saved = credentials.get(store) ?: throw LoginRequiredException("Vuelve a iniciar sesión")
            val session = client(store).refresh(saved)
            // Se guarda antes de seguir: el token de renovación anterior puede haber dejado de valer.
            if (session != saved) credentials.save(store, session)
            repository.applySync(store, client(store).library(session, repository.knownIds(store)))
            account.copy(lastSyncAt = System.currentTimeMillis(), error = null, needsLogin = false)
        } catch (e: LoginRequiredException) {
            account.copy(error = e.message, needsLogin = true)
        } catch (e: IOException) {
            account.copy(error = readableMessage(e))
        }
        repository.saveAccount(updated)
    }
}

fun readableMessage(e: Throwable): String = when (e) {
    is UnknownHostException -> "Sin conexión a internet"
    is SocketTimeoutException -> "La tienda tarda demasiado en responder"
    else -> e.message ?: "Error de conexión"
}
