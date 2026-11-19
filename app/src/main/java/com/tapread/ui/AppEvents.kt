package com.tapread.ui

import android.net.Uri
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** One-shot events from the Activity (NFC taps, opened files, notification clicks) to Compose. */
sealed class AppEvent {
    data class OpenReader(val bookId: String) : AppEvent()
    data class LinkTag(val uid: String) : AppEvent()
    data class ImportFile(val uri: Uri) : AppEvent()
    data class Message(val text: String) : AppEvent()
    object OpenScan : AppEvent()
}

object AppEvents {
    val events = MutableSharedFlow<AppEvent>(extraBufferCapacity = 8)
    /** Book id waiting for a blank tag to be tapped, set from the library menu. */
    val pendingTagWrite = MutableStateFlow<String?>(null)
    /** Unknown tag UID waiting to be linked to a book. */
    val pendingTagLink = MutableStateFlow<String?>(null)

    fun emit(e: AppEvent) { events.tryEmit(e) }
}
