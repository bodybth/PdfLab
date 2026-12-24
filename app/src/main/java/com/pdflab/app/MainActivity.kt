package com.pdflab.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdflab.app.core.ThemeMode
import com.pdflab.app.navigation.PdfLabNavHost
import com.pdflab.app.ui.theme.PdfLabTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PdfLabApp).container

        setContent {
            val themeMode by container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            PdfLabTheme(themeMode = themeMode) {
                PdfLabNavHost(container = container)
            }
        }
    }
}
