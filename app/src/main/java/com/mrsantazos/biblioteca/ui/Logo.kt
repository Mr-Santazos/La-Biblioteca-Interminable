package com.mrsantazos.biblioteca.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mrsantazos.biblioteca.R

/**
 * El nombre de la aplicación como el rótulo de un videoclub de los 80, con una consola entre montones de cartuchos.
 *
 * El cartel ocupa también la barra de estado, que mide [top].
 */
@Composable
fun Logo(top: Dp) = Row(
    Modifier.fillMaxWidth().poster().padding(start = 8.dp, end = 6.dp, top = top + 8.dp, bottom = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
) {
    Image(
        painterResource(R.drawable.logo),
        contentDescription = null,
        contentScale = ContentScale.FillWidth,
        modifier = Modifier.weight(1f, fill = false).widthIn(max = 300.dp).fillMaxWidth().semantics {
            contentDescription = "La Biblioteca Interminable"
            heading()
        },
    )
    Image(painterResource(R.drawable.console), null, Modifier.width(112.dp), contentScale = ContentScale.FillWidth)
}
