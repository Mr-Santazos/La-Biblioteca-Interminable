package com.mrsantazos.biblioteca.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

/** Lleva una lista al principio cuando cambia [key], pero no al volver a la pantalla, que sigue por donde iba. */
@Composable
internal fun BackToTopWhenChanged(key: Any, scrollToTop: suspend () -> Unit) {
    var shown by remember { mutableStateOf(key) }
    LaunchedEffect(key) {
        if (key != shown) {
            shown = key
            scrollToTop()
        }
    }
}
