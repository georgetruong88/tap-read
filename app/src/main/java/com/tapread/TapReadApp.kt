package com.tapread

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import com.tapread.data.BookRepository
import com.tapread.data.LibraryStore
import com.tapread.lookup.BookLookup
import com.tapread.settings.Prefs
import com.tapread.voice.VoiceManager

class TapReadApp : Application() {
    val prefs by lazy { Prefs(this) }
    val library by lazy { LibraryStore(this) }
    val lookup by lazy { BookLookup() }
    val repo by lazy { BookRepository(this, library, lookup) }
    val voices by lazy { VoiceManager(this, prefs) }

    override fun onCreate() {
        super.onCreate()
        AppLog.init(this)
        AppLog.add("app start")
        com.tapread.scan.Recognizers.ensureInstalled(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Reading aloud", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Playback controls while a book is being read"
                setShowBadge(false)
            }
        )
        voices.clearCache()
    }

    companion object {
        const val CHANNEL_ID = "reading"
        fun get(context: Context): TapReadApp = context.applicationContext as TapReadApp
    }
}
