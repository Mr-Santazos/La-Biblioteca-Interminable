package com.mrsantazos.biblioteca.sync

import com.mrsantazos.biblioteca.data.InfoCount

/** En qué está el trabajo que descarga fichas y carátulas. */
sealed interface InfoWork {
    /** @property languages lo que queda de la búsqueda de idiomas, si está en eso. */
    data class Running(val title: String, val waiting: Boolean, val languages: InfoCount? = null) : InfoWork
    /** Preparado, a falta de conexión. */
    data object Queued : InfoWork
    /** Ha fallado y volverá a intentarlo solo a esa hora. */
    data class Paused(val resumesAt: Long) : InfoWork
    data object Stopped : InfoWork
}

data class InfoProgress(val done: Int, val total: Int, val work: InfoWork) {
    companion object {
        /** Nulo si no queda nada por descargar. */
        fun of(count: InfoCount, work: InfoWork): InfoProgress? {
            val shown = (work as? InfoWork.Running)?.languages ?: count
            return if (shown.pending == 0) null else InfoProgress(shown.total - shown.pending, shown.total, work)
        }
    }
}
