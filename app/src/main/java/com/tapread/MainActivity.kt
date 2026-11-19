package com.tapread

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.tapread.model.BookKind
import com.tapread.nfc.NfcTags
import com.tapread.playback.ReaderService
import com.tapread.ui.AppEvent
import com.tapread.ui.AppEvents
import com.tapread.ui.TapReadRoot
import com.tapread.ui.theme.TapReadTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var nfc: NfcAdapter? = null
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        nfc = NfcAdapter.getDefaultAdapter(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this, arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        setContent { TapReadTheme { TapReadRoot(nfcAvailable = nfc != null) } }
        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // Reader mode catches taps while the app is open (works for blank stickers too).
        nfc?.enableReaderMode(this, { tag -> runOnUiThread { onTag(tag) } },
            NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or
                NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null)
    }

    override fun onPause() {
        super.onPause()
        nfc?.disableReaderMode(this)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            NfcAdapter.ACTION_NDEF_DISCOVERED, NfcAdapter.ACTION_TECH_DISCOVERED, NfcAdapter.ACTION_TAG_DISCOVERED -> {
                @Suppress("DEPRECATION")
                val tag: Tag? = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
                else intent.getParcelableExtra(NfcAdapter.EXTRA_TAG)
                tag?.let { onTag(it) }
            }
            Intent.ACTION_VIEW -> intent.data?.let { AppEvents.emit(AppEvent.ImportFile(it)) }
            else -> {
                intent.getStringExtra("bookId")?.let { AppEvents.emit(AppEvent.OpenReader(it)) }
                if (intent.getBooleanExtra("scan", false)) AppEvents.emit(AppEvent.OpenScan)
            }
        }
        intent.action = null
    }

    /** The whole point of the app: a tap on the cover starts the book. */
    private fun onTag(tag: Tag) {
        val app = TapReadApp.get(this)
        val uid = NfcTags.uid(tag)
        Log.i("TapRead", "NFC tag $uid")

        AppEvents.pendingTagWrite.value?.let { bookId ->
            val r = NfcTags.writeBookId(tag, bookId, packageName)
            AppEvents.pendingTagWrite.value = null
            if (r.isSuccess) {
                app.library.update(bookId) { it.copy(nfcTagId = uid) }
                AppEvents.emit(AppEvent.Message("Tag written. Tap the cover any time to start reading."))
            } else {
                // Even if the sticker can't hold NDEF, remembering its UID is enough for us.
                app.library.update(bookId) { it.copy(nfcTagId = uid) }
                AppEvents.emit(AppEvent.Message("Linked by tag ID (write failed: ${r.exceptionOrNull()?.message}). Tap the cover to read."))
            }
            return
        }

        val book = NfcTags.readBookId(tag)?.let { app.library.get(it) } ?: app.library.byTag(uid)
        if (book != null) {
            if (app.prefs.value.autoReadOnTap) ReaderService.play(this, book.id)
            AppEvents.emit(AppEvent.OpenReader(book.id))
        } else {
            AppEvents.emit(AppEvent.LinkTag(uid))
        }
    }
}
