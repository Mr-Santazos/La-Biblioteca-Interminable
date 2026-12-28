package com.mrsantazos.biblioteca.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import java.util.Locale

enum class HomeTab(val label: String, val icon: ImageVector) {
    LIBRARY("Biblioteca", Icons.Filled.Home),
    QUEUE("Próximos", Icons.AutoMirrored.Filled.List),
    WISHES("Deseos", Icons.Filled.ShoppingCart),
    ACCOUNTS("Cuentas", Icons.Filled.AccountCircle),
}

@Composable
fun HomeBar(selected: HomeTab, onSelect: (HomeTab) -> Unit) = NavigationBar(Modifier.neonEdge(top = true)) {
    HomeTab.entries.forEach { tab ->
        NavigationBarItem(
            selected = tab == selected,
            onClick = { onSelect(tab) },
            icon = { Icon(tab.icon, null) },
            label = { Text(tab.label) },
        )
    }
}

/** Las duraciones son aproximadas: a partir de 10 horas, sin minutos. */
internal fun formatDuration(minutes: Int): String = when {
    minutes < 60 -> "$minutes min"
    minutes >= 600 || minutes % 60 < 15 -> "${(minutes + if (minutes >= 600) 30 else 0) / 60} h"
    minutes % 60 < 45 -> "${minutes / 60} h ½"
    else -> "${minutes / 60 + 1} h"
}

internal fun formatPrice(cents: Int): String = String.format(Locale.forLanguageTag("es-ES"), "%.2f €", cents / 100.0)
