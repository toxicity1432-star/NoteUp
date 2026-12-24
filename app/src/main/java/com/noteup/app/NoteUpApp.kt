package com.noteup.app

import android.app.Application
import android.content.Context
import com.noteup.app.data.db.NoteUpDatabase
import com.noteup.app.data.media.ImageStorageManager
import com.noteup.app.data.prefs.UserPreferences
import com.noteup.app.data.repository.NoteUpRepository
import com.noteup.app.data.worker.TrashCleanupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class AppContainer(context: Context) {
    val database: NoteUpDatabase = NoteUpDatabase.create(context)
    val imageStorage: ImageStorageManager = ImageStorageManager(context)
    val preferences: UserPreferences = UserPreferences(context)
    val repository: NoteUpRepository = NoteUpRepository(database, imageStorage)
}

class NoteUpApp : Application() {
    lateinit var container: AppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        TrashCleanupWorker.schedule(this)
        appScope.launch {
            runCatching { container.repository.purgeExpiredTrash() }
        }
    }
}
