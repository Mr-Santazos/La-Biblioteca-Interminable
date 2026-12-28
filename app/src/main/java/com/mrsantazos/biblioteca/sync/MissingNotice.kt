package com.mrsantazos.biblioteca.sync

import android.content.Context
import androidx.core.content.edit
import com.mrsantazos.biblioteca.data.MissingKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Recuerda cuánto faltaba la última vez que el usuario lo vio, para no avisar otra vez de lo mismo. */
class MissingNotice(context: Context) {
    private val saved = context.getSharedPreferences("missing", Context.MODE_PRIVATE)
    private val _seen = MutableStateFlow(MissingKind.entries.associateWith { saved.getInt(it.name, 0) })
    val seen: StateFlow<Map<MissingKind, Int>> = _seen

    fun markSeen(counts: Map<MissingKind, Int>) {
        val all = MissingKind.entries.associateWith { counts[it] ?: 0 }
        saved.edit { all.forEach { (kind, count) -> putInt(kind.name, count) } }
        _seen.value = all
    }

    companion object {
        fun isNew(counts: Map<MissingKind, Int>, seen: Map<MissingKind, Int>) = counts.any { (kind, count) -> count > (seen[kind] ?: 0) }
    }
}
