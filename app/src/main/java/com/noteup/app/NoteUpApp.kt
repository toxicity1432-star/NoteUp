package com.noteup.app

import android.app.Application
import android.content.Context
import android.os.Looper
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.media.LocalBackupManager
import com.noteup.app.data.prefs.UserPreferences
import com.noteup.app.data.repository.NoteUpRepository
import com.noteup.app.data.worker.TrashCleanupWorker
import com.noteup.app.editor.WebViewPool
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext ?: context

    val database: NoteUpDatabase by lazy { NoteUpDatabase.create(appContext) }
    val imageStorage: ImageStorageManager by lazy { ImageStorageManager(appContext) }
    val preferences: UserPreferences by lazy { UserPreferences(appContext) }
    val repository: NoteUpRepository by lazy { NoteUpRepository(database, imageStorage) }
    val backupManager: LocalBackupManager by lazy {
        LocalBackupManager(appContext, database, imageStorage)
    }
    val webViewPool: WebViewPool by lazy { WebViewPool(appContext, imageStorage) }
}

class NoteUpApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appScope.launch {
            runCatching { TrashCleanupWorker.schedule(this@NoteUpApp) }
            runCatching { container.repository.purgeExpiredTrash() }
        }
        runCatching {
            Looper.getMainLooper().queue.addIdleHandler {
                runCatching { container.webViewPool.prewarm() }
                false
            }
        }
    }

    override fun newImageLoader(): ImageLoader =
        ImageLoader.Builder(this)
            .callFactory { throw UnsupportedOperationException("NoteUp is offline-only") }
            .crossfade(true)
            .build()
}
