package com.pdflab.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdflab.app.core.ShareIntentRouter
import com.pdflab.app.core.ThemeMode
import com.pdflab.app.navigation.PdfLabNavHost
import com.pdflab.app.ui.theme.PdfLabTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as PdfLabApp).container
        handleIncomingIntent(intent, container)

        setContent {
            val themeMode by container.preferences.themeMode
                .collectAsStateWithLifecycle(initialValue = ThemeMode.SYSTEM)
            PdfLabTheme(themeMode = themeMode) {
                PdfLabNavHost(container = container)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val container = (application as PdfLabApp).container
        handleIncomingIntent(intent, container)
    }

    private fun handleIncomingIntent(intent: Intent?, container: com.pdflab.app.core.AppContainer) {
        val share = ShareIntentRouter.parseIntent(intent, contentResolver) ?: return
        container.setIncomingShare(share)
    }
}
