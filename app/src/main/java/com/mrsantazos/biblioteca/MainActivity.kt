package com.mrsantazos.biblioteca

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.lifecycleScope
import com.mrsantazos.biblioteca.ui.BibliotecaNavigation
import com.mrsantazos.biblioteca.ui.BibliotecaTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as BibliotecaApp).container
        container.scheduler.scheduleDailySync()
        lifecycleScope.launch { container.resumeDownloads() }
        container.updater.check()
        setContent { BibliotecaTheme { BibliotecaNavigation(container) } }
    }
}
