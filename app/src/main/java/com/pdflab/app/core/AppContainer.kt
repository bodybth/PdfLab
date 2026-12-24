package com.pdflab.app.core

import android.content.Context
import java.io.File

/**
 * Simple manual dependency container to avoid unnecessary DI framework boilerplate.
 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val preferences: PreferencesStore = PreferencesStore(appContext)
    val workspace: WorkWorkspace = WorkWorkspace(File(appContext.cacheDir, "work"))
}
