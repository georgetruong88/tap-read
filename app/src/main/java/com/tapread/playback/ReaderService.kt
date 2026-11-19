package com.tapread.playback

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media.app.NotificationCompat.MediaStyle
import androidx.media.session.MediaButtonReceiver
import com.tapread.AppLog
import com.tapread.MainActivity
import com.tapread.R
import com.tapread.TapReadApp
import com.tapread.data.BookRepository
import com.tapread.model.Book
import com.tapread.model.BookKind
import com.tapread.model.Chunk
import com.tapread.model.Cursor
import com.tapread.voice.CloudProvider
import com.tapread.voice.Prepared
import com.tapread.voice.VoiceProfile
import com.tapread.voice.VoiceProfiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class PlaybackState(
    val bookId: String? = null,
    val title: String = "",
    val kind: BookKind = BookKind.TEXT,
    val cursor: Cursor = Cursor(),
    val pageCount: Int = 0,
    /** Chunks of the page being read (prose: the whole book). */
    val pageChunks: List<Chunk> = emptyList(),
    val isPlaying: Boolean = false,
    val isBusy: Boolean = false,
    val status: String = "",
    val profileId: String = "",
    val source: String = "",
    val error: String? = null,
    val finished: Boolean = false,
) {
    val current: Chunk? get() = pageChunks.getOrNull(cursor.index)
}

/**
 * Reads a whole book aloud as a foreground media service. Survives the screen turning
 * off, shows lock-screen controls, and remembers where it stopped.
 */
class ReaderService : Service() {

    companion object {
        val state = MutableStateFlow(PlaybackState())
        private const val NOTIF_ID = 41
        private const val EXTRA_BOOK = "book"
        private const val EXTRA_PAGE = "page"
        private const val EXTRA_INDEX = "index"
        private const val EXTRA_VOICE = "voice"
        const val ACTION_PLAY = "com.tapread.PLAY"
        const val ACTION_TOGGLE = "com.tapread.TOGGLE"
        const val ACTION_PAUSE = "com.tapread.PAUSE"
        const val ACTION_RESUME = "com.tapread.RESUME"
        const val ACTION_STOP = "com.tapread.STOP"
        const val ACTION_NEXT = "com.tapread.NEXT"
        const val ACTION_PREV = "com.tapread.PREV"
        const val ACTION_NEXT_PAGE = "com.tapread.NEXT_PAGE"
        const val ACTION_PREV_PAGE = "com.tapread.PREV_PAGE"
        const val ACTION_SEEK = "com.tapread.SEEK"
        const val ACTION_VOICE = "com.tapread.VOICE"

        private fun send(ctx: Context, action: String, fill: Intent.() -> Unit = {}) {
            val i = Intent(ctx, ReaderService::class.java).setAction(action).apply(fill)
            ContextCompat.startForegroundService(ctx, i)
        }
        fun play(ctx: Context, bookId: String, cursor: Cursor? = null) = send(ctx, ACTION_PLAY) {
            putExtra(EXTRA_BOOK, bookId)
            cursor?.let { putExtra(EXTRA_PAGE, it.page); putExtra(EXTRA_INDEX, it.index) }
        }
        fun toggle(ctx: Context) = send(ctx, ACTION_TOGGLE)
        fun pause(ctx: Context) = send(ctx, ACTION_PAUSE)
        fun resume(ctx: Context) = send(ctx, ACTION_RESUME)
        fun stop(ctx: Context) = send(ctx, ACTION_STOP)
        fun next(ctx: Context) = send(ctx, ACTION_NEXT)
        fun prev(ctx: Context) = send(ctx, ACTION_PREV)
        fun nextPage(ctx: Context) = send(ctx, ACTION_NEXT_PAGE)
        fun prevPage(ctx: Context) = send(ctx, ACTION_PREV_PAGE)
        fun seek(ctx: Context, cursor: Cursor) = send(ctx, ACTION_SEEK) {
            putExtra(EXTRA_PAGE, cursor.page); putExtra(EXTRA_INDEX, cursor.index)
        }
        fun setVoice(ctx: Context, profileId: String) = send(ctx, ACTION_VOICE) { putExtra(EXTRA_VOICE, profileId) }
    }

    private val app get() = TapReadApp.get(this)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private lateinit var session: MediaSessionCompat
    private lateinit var audioManager: AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private var book: Book? = null
    private var provider: BookRepository.ChunkProvider? = null
    private var cursor = Cursor()
    private var pageChunks: List<Chunk> = emptyList()

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pause()
        }
    }

    override fun onCreate() {
        super.onCreate()
        audioManager = getSystemService(AudioManager::class.java)
        session = MediaSessionCompat(this, "TapRead").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() { resumeReading() }
                override fun onPause() { pause() }
                override fun onStop() { stopEverything() }
                override fun onSkipToNext() { skip(+1) }
                override fun onSkipToPrevious() { skip(-1) }
            })
            isActive = true
        }
        ContextCompat.registerReceiver(this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // Always enter foreground quickly: startForegroundService() demands it.
        startForeground(NOTIF_ID, buildNotification())
        AppLog.add("service ${intent?.action?.substringAfterLast('.')} ${intent?.getStringExtra(EXTRA_BOOK) ?: ""}")
        MediaButtonReceiver.handleIntent(session, intent)
        when (intent?.action) {
            ACTION_PLAY -> {
                val id = intent.getStringExtra(EXTRA_BOOK) ?: return START_NOT_STICKY
                val b = app.library.get(id) ?: run { fail("Book not found"); return START_NOT_STICKY }
                val from = if (intent.hasExtra(EXTRA_INDEX)) Cursor(intent.getIntExtra(EXTRA_PAGE, 0), intent.getIntExtra(EXTRA_INDEX, 0))
                else Cursor(b.progressPage, b.progressChunk)
                startReading(b, from)
            }
            ACTION_TOGGLE -> if (job?.isActive == true) pause() else resumeReading()
            ACTION_PAUSE -> pause()
            ACTION_RESUME -> resumeReading()
            ACTION_STOP -> stopEverything()
            ACTION_NEXT -> skip(+1)
            ACTION_PREV -> skip(-1)
            ACTION_NEXT_PAGE -> skipPage(+1)
            ACTION_PREV_PAGE -> skipPage(-1)
            ACTION_SEEK -> book?.let { startReading(it, Cursor(intent.getIntExtra(EXTRA_PAGE, 0), intent.getIntExtra(EXTRA_INDEX, 0))) }
            ACTION_VOICE -> {
                val pid = intent.getStringExtra(EXTRA_VOICE) ?: return START_NOT_STICKY
                book?.let { b ->
                    app.library.update(b.id) { it.copy(voiceProfileId = pid) }
                    book = app.library.get(b.id)
                    state.update { it.copy(profileId = pid) }
                    if (job?.isActive == true) startReading(book!!, cursor)
                }
            }
        }
        return START_NOT_STICKY
    }

    // ── Core loop ─────────────────────────────────────────────────────────────

    private fun startReading(b: Book, from: Cursor) {
        job?.cancel()
        app.voices.stop()
        book = b
        cursor = from
        state.update {
            PlaybackState(bookId = b.id, title = b.title, kind = b.kind, cursor = from, pageCount = b.pageCount,
                isPlaying = true, isBusy = true, status = "Loading…", profileId = profileFor(b).id)
        }
        job = scope.launch {
            try {
                requestFocus()
                acquireWakeLock()
                var current = app.repo.ensureText(b) { st -> state.update { it.copy(status = st) } }
                book = current
                val prov = app.repo.provider(current)
                provider = prov
                pageChunks = prov.page(cursor.page)
                AppLog.add("read '${current.title}' kind=${current.kind} src=${current.sourceType} pages=${prov.pageCount} page=${cursor.page} chunks=${pageChunks.size}")
                if (cursor.index < 0) cursor = Cursor(cursor.page, (pageChunks.size - 1).coerceAtLeast(0))
                var prefetched: Deferred<Prepared>? = null
                var prefetchedFor: Cursor? = null
                var consecutiveErrors = 0
                var spoken = 0

                while (isActive) {
                    if (cursor.index >= pageChunks.size) {
                        if (spoken == 0 && pageChunks.isEmpty() && cursor.page + 1 >= prov.pageCount && prov.pageCount > 0) {
                            fail("No readable text found on page ${cursor.page + 1}. Retake it: fill the frame, more light, hold still."); return@launch
                        }
                        if (cursor.page + 1 < prov.pageCount) {
                            cursor = Cursor(cursor.page + 1, 0)
                            state.update { it.copy(isBusy = true, status = "Reading page ${cursor.page + 1}…", cursor = cursor) }
                            pageChunks = prov.page(cursor.page)
                            continue
                        }
                        finish(); return@launch
                    }
                    val chunk = pageChunks[cursor.index]
                    current = app.library.get(current.id) ?: current
                    val profile = profileFor(current)
                    val rate = app.prefs.value.speechRate
                    val src = app.voices.providerFor(profile)?.label ?: "On-device voice"
                    state.update {
                        it.copy(cursor = cursor, pageChunks = pageChunks, pageCount = prov.pageCount, isPlaying = true,
                            isBusy = false, status = chunk.chapter, profileId = profile.id, source = src, error = null)
                    }
                    updateSession(current, chunk)
                    NotificationManagerCompat.from(this@ReaderService).notify(NOTIF_ID, buildNotification())

                    val prepared = if (prefetchedFor == cursor && prefetched != null) prefetched.await()
                    else app.voices.prepare(chunk.text, profile, rate)

                    // Prefetch the next chunk (cloud synth / next-page OCR) while this one plays.
                    val nextCur = nextCursor(prov)
                    prefetchedFor = nextCur
                    prefetched = nextCur?.let { nc ->
                        async {
                            val nch = if (nc.page == cursor.page) pageChunks.getOrNull(nc.index) else prov.page(nc.page).getOrNull(nc.index)
                            if (nch != null) app.voices.prepare(nch.text, profile, rate) else Prepared.Device("", profile)
                        }
                    }

                    val ok = app.voices.play(prepared, rate)
                    if (!isActive) return@launch
                    if (ok) spoken++ else AppLog.add("speak failed chunk ${cursor.index} via ${if (prepared is Prepared.Audio) prepared.provider.label else "device"}")
                    if (!ok) {
                        consecutiveErrors++
                        if (consecutiveErrors >= 5) { fail("The speech engine keeps failing. Check Voices → install voice data."); return@launch }
                    } else consecutiveErrors = 0
                    app.voices.lastCloudError?.let { err -> state.update { it.copy(error = "Cloud voice failed, using device voice: $err") } }

                    cursor = Cursor(cursor.page, cursor.index + 1)
                    saveProgress(current, cursor)
                }
            } catch (e: CancellationException) {
                // paused / stopped
            } catch (e: Throwable) {
                if (e is CancellationException) return@launch
                Log.e("TapRead", "reading failed", e)
                AppLog.e("reading failed", e)
                val msg = e.message ?: "Reading failed"
                fail(if (msg.contains("module", true) || msg.contains("MlKit", true)) "Text recognition model not ready: $msg" else msg)
            }
        }
    }

    private suspend fun nextCursor(prov: BookRepository.ChunkProvider): Cursor? {
        if (cursor.index + 1 < pageChunks.size) return Cursor(cursor.page, cursor.index + 1)
        var p = cursor.page + 1
        while (p < prov.pageCount) {
            if (prov.page(p).isNotEmpty()) return Cursor(p, 0)
            p++
        }
        return null
    }

    private fun profileFor(b: Book): VoiceProfile =
        VoiceProfiles.get(b.voiceProfileId)
            ?: VoiceProfiles.get(app.prefs.value.defaultVoices[b.language.substringBefore('-')])
            ?: VoiceProfiles.defaultFor(b.language)

    private fun saveProgress(b: Book, c: Cursor) {
        app.library.update(b.id) { it.copy(progressPage = c.page, progressChunk = c.index) }
    }

    private fun pause() {
        job?.cancel(); job = null
        app.voices.stop()
        releaseWakeLock()
        state.update { it.copy(isPlaying = false, isBusy = false) }
        session.setPlaybackState(playbackState(PlaybackStateCompat.STATE_PAUSED))
        NotificationManagerCompat.from(this).notify(NOTIF_ID, buildNotification())
        stopForeground(STOP_FOREGROUND_DETACH)
    }

    private fun resumeReading() {
        val b = book ?: state.value.bookId?.let { app.library.get(it) } ?: return
        startReading(b, cursor)
    }

    private fun skip(delta: Int) {
        val b = book ?: return
        val wasPlaying = job?.isActive == true
        var c = Cursor(cursor.page, cursor.index + delta)
        if (c.index < 0) c = if (c.page > 0) Cursor(c.page - 1, -1) else Cursor(0, 0)
        if (wasPlaying) startReading(b, c) else { cursor = c; state.update { it.copy(cursor = c) } }
    }

    private fun skipPage(delta: Int) {
        val b = book ?: return
        val p = (cursor.page + delta).coerceIn(0, (provider?.pageCount ?: b.pageCount).coerceAtLeast(1) - 1)
        startReading(b, Cursor(p, 0))
    }

    private fun finish() {
        book?.let { saveProgress(it, Cursor(0, 0)) }
        state.update { it.copy(isPlaying = false, isBusy = false, finished = true, status = "Finished") }
        releaseWakeLock()
        abandonFocus()
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun fail(msg: String) {
        AppLog.add("stop: $msg")
        state.update { it.copy(isPlaying = false, isBusy = false, error = msg, status = "Stopped") }
        releaseWakeLock()
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    private fun stopEverything() {
        job?.cancel(); job = null
        app.voices.stop()
        releaseWakeLock()
        abandonFocus()
        state.update { it.copy(isPlaying = false, isBusy = false, status = "Stopped") }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    // ── Audio focus / wake lock ───────────────────────────────────────────────

    private fun requestFocus() {
        if (focusRequest != null) return
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener { change ->
                if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) pause()
            }.build()
        audioManager.requestAudioFocus(req)
        focusRequest = req
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        focusRequest = null
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "TapRead:reading").also { it.acquire(6 * 60 * 60 * 1000L) }
    }

    private fun releaseWakeLock() {
        wakeLock?.takeIf { it.isHeld }?.release()
        wakeLock = null
    }

    // ── Media session + notification ──────────────────────────────────────────

    private fun playbackState(st: Int) = PlaybackStateCompat.Builder()
        .setActions(PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or PlaybackStateCompat.ACTION_PLAY_PAUSE or
                PlaybackStateCompat.ACTION_STOP or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS)
        .setState(st, PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f)
        .build()

    private fun updateSession(b: Book, chunk: Chunk) {
        session.setMetadata(MediaMetadataCompat.Builder()
            .putString(MediaMetadataCompat.METADATA_KEY_TITLE, b.title)
            .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, b.author.ifBlank { chunk.chapter })
            .putString(MediaMetadataCompat.METADATA_KEY_ALBUM, chunk.chapter)
            .build())
        session.setPlaybackState(playbackState(PlaybackStateCompat.STATE_PLAYING))
    }

    private fun buildNotification(): Notification {
        val s = state.value
        val playing = job?.isActive == true
        val open = PendingIntent.getActivity(this, 0,
            Intent(this, MainActivity::class.java).putExtra("bookId", s.bookId).setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun pi(action: String) = PendingIntent.getService(this, action.hashCode(),
            Intent(this, ReaderService::class.java).setAction(action), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val progress = if (s.kind == BookKind.COMIC) "Page ${s.cursor.page + 1}/${s.pageCount.coerceAtLeast(1)}"
        else if (s.pageChunks.isNotEmpty()) "${(100L * s.cursor.index / s.pageChunks.size)}%" else ""
        return NotificationCompat.Builder(this, TapReadApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(s.title.ifBlank { "TapRead" })
            .setContentText(listOf(s.status, progress).filter { it.isNotBlank() }.joinToString(" · "))
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_previous, "Back", pi(ACTION_PREV))
            .addAction(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Pause" else "Play", pi(ACTION_TOGGLE))
            .addAction(android.R.drawable.ic_media_next, "Next", pi(ACTION_NEXT))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Stop", pi(ACTION_STOP))
            .setStyle(MediaStyle().setMediaSession(session.sessionToken).setShowActionsInCompactView(0, 1, 2))
            .setOngoing(playing)
            .build()
    }

    override fun onDestroy() {
        job?.cancel()
        app.voices.stop()
        releaseWakeLock()
        abandonFocus()
        runCatching { unregisterReceiver(noisyReceiver) }
        session.release()
        scope.cancel()
        super.onDestroy()
    }
}
