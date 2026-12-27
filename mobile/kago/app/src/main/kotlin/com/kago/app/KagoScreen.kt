package com.kago.app

import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab as MaterialTab
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.activity.compose.BackHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@Composable
fun KagoScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val dark = isSystemInDarkTheme()
    val colors = when {
        Build.VERSION.SDK_INT >= 31 && dark -> dynamicDarkColorScheme(context)
        Build.VERSION.SDK_INT >= 31 -> dynamicLightColorScheme(context)
        dark -> darkColorScheme()
        else -> lightColorScheme()
    }
    val tab by viewModel.tab.collectAsStateWithLifecycle()
    val browser by viewModel.browser.state.collectAsStateWithLifecycle()

    MaterialTheme(colors) {
        Scaffold { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                PrimaryTabRow(tab.ordinal) {
                    Tab.entries.forEach { entry ->
                        MaterialTab(
                            selected = entry == tab,
                            onClick = { viewModel.tab.value = entry },
                            text = { Text(entry.label) },
                        )
                    }
                }
                when (tab) {
                    Tab.ADD -> AddTab(viewModel)
                    Tab.BROWSER -> BrowserTab(viewModel)
                    Tab.DOWNLOADS -> DownloadsTab(viewModel)
                }
            }
        }
        browser.fullscreen?.let { view ->
            BackHandler { viewModel.browser.back() }
            HideSystemBars()
            AndroidView({ view }, Modifier.fillMaxSize().background(Color.Black))
        }
    }
}

@Composable
private fun HideSystemBars() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { controller.show(WindowInsetsCompat.Type.systemBars()) }
    }
}
