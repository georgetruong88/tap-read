package com.tapread.ui

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.os.Build
import androidx.compose.runtime.DisposableEffect
import kotlinx.coroutines.delay
import kotlin.math.sqrt
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import android.util.Size
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.accompanist.permissions.ExperimentalPermissionsApi
import com.google.accompanist.permissions.isGranted
import com.google.accompanist.permissions.rememberPermissionState
import com.tapread.TapReadApp
import com.tapread.lookup.BookMeta
import com.tapread.model.Book
import com.tapread.model.Cursor
import com.tapread.model.ReadingOrder
import com.tapread.playback.ReaderService
import com.tapread.scan.CoverAnalyzer
import com.tapread.scan.CoverScan
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private enum class Mode { COVER, COMIC_PAGE }

private sealed class ScanUi {
    object Idle : ScanUi()
    data class Busy(val msg: String) : ScanUi()
    data class CoverResult(val scan: CoverScan, val local: Book?, val meta: BookMeta?, val free: List<BookMeta>, val searching: Boolean) : ScanUi()
    data class Error(val msg: String) : ScanUi()
}

@OptIn(ExperimentalPermissionsApi::class)
@Composable
fun ScanScreen(nfcAvailable: Boolean, openReader: (String) -> Unit, message: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val scope = rememberCoroutineScope()
    val cam = rememberPermissionState(Manifest.permission.CAMERA)
    val analyzer = remember { CoverAnalyzer() }
    val modules by com.tapread.scan.Recognizers.moduleStatus.collectAsState()
    LaunchedEffect(modules) { if (modules != "ready") { kotlinx.coroutines.delay(8000); com.tapread.scan.Recognizers.recheck(ctx) } }
    var mode by remember { mutableStateOf(Mode.COVER) }
    var ui by remember { mutableStateOf<ScanUi>(ScanUi.Idle) }
    var capture by remember { mutableStateOf<ImageCapture?>(null) }
    val playback by ReaderService.state.collectAsState()
    val settings by app.prefs.settings.collectAsState()
    val autoBusy = remember { AtomicBoolean(false) }
    var lastSeen by remember { mutableStateOf<String?>(null) }
    var liveDetected by remember { mutableStateOf<String?>(null) }
    var autoPaused by remember { mutableStateOf(false) }
    /** Last live-frame result + when it was seen: a physical tap commits to it. */
    var recentScan by remember { mutableStateOf<Pair<CoverScan, Long>?>(null) }
    var tapFlash by remember { mutableStateOf(false) }
    var peakG by remember { mutableStateOf(0f) }

    // Live comic session
    var comic by remember { mutableStateOf<Book?>(null) }
    var comicSetup by remember { mutableStateOf(false) }
    var comicProse by remember { mutableStateOf(false) }
    var comicTitle by remember { mutableStateOf("Camera comic") }
    var comicLang by remember { mutableStateOf("en") }
    var comicOrder by remember { mutableStateOf(ReadingOrder.LTR) }

    LaunchedEffect(Unit) { if (!cam.status.isGranted) cam.launchPermissionRequest() }

    /** Free full texts from Project Gutenberg + Internet Archive matching any of [queries]. */
    suspend fun searchFree(queries: List<String>, language: String): List<BookMeta> {
        val free = LinkedHashMap<String, BookMeta>()
        for (q in queries) {
            if (q.count { it.isLetterOrDigit() } < 3) continue
            val hits = runCatching { app.lookup.gutenberg(q, language.takeIf { it != "en" }) }.getOrDefault(emptyList()) +
                       runCatching { app.lookup.internetArchive(q, language) }.getOrDefault(emptyList())
            hits.filter { g -> queries.any { com.tapread.data.BookRepository.similarity(g.title, it) >= 0.4 } }
                .forEach { free.putIfAbsent(it.textUrl ?: it.title, it) }
            if (free.size >= 4) break
        }
        return free.values.toList()
    }

    fun resolveCover(scan: CoverScan) {
        val local = scan.isbn?.let { app.library.byIsbn(it) } ?: app.repo.matchTitle(scan.titleCandidates)
        if (local != null) {
            if (app.prefs.value.autoReadOnTap) ReaderService.play(ctx, local.id)
            openReader(local.id)
            ui = ScanUi.Idle
            return
        }
        ui = ScanUi.CoverResult(scan, null, null, emptyList(), searching = true)
        scope.launch {
            val meta = scan.isbn?.let { runCatching { app.lookup.byIsbn(it) }.getOrNull() }
            val queries = buildList { meta?.title?.let(::add); addAll(scan.titleCandidates.take(3)) }.distinct()
            val free = searchFree(queries, scan.language)
            val finalMeta = meta ?: queries.firstOrNull()?.let { q ->
                runCatching { app.lookup.googleBooks(q) }.getOrDefault(emptyList())
                    .firstOrNull { com.tapread.data.BookRepository.similarity(it.title, q) >= 0.4 }
            }
            ui = ScanUi.CoverResult(scan, null, finalMeta, free, searching = false)
            // Fully automatic path: a public-domain hit reads immediately.
            val best = free.firstOrNull()
            if (best != null && app.prefs.value.autoReadOnTap) {
                val b = app.repo.addFromMeta(best.copy(isbn = scan.isbn ?: best.isbn, coverUrl = best.coverUrl ?: finalMeta?.coverUrl))
                ReaderService.play(ctx, b.id)
                openReader(b.id)
            }
        }
    }

    /** Live frames: recognise the cover without a shutter press. Two agreeing frames (or an ISBN) start the book. */
    fun onFrame(bmp: Bitmap) {
        val wanted = mode == Mode.COVER && settings.autoScan && !autoPaused && ui is ScanUi.Idle
        if (!wanted || !autoBusy.compareAndSet(false, true)) { bmp.recycle(); return }
        scope.launch {
            try {
                val scan = runCatching { analyzer.analyze(bmp) }.getOrNull() ?: return@launch
                if (mode != Mode.COVER || autoPaused || ui !is ScanUi.Idle) return@launch
                val top = scan.titleCandidates.firstOrNull()?.takeIf { it.count { c -> c.isLetter() } >= 3 }
                liveDetected = top
                if (top != null || scan.isbn != null) recentScan = scan to System.currentTimeMillis()
                val local = scan.isbn?.let { app.library.byIsbn(it) } ?: app.repo.matchTitle(scan.titleCandidates)
                val stable = top != null && lastSeen != null && com.tapread.data.BookRepository.similarity(lastSeen!!, top) >= 0.6
                lastSeen = top
                if (scan.isbn != null || local != null || stable) {
                    autoPaused = true
                    resolveCover(scan)
                }
            } finally {
                bmp.recycle()
                autoBusy.set(false)
            }
        }
    }

    fun onCaptured(bmp: Bitmap) {
        scope.launch {
            try { when (mode) {
                Mode.COVER -> {
                    ui = ScanUi.Busy("Reading the cover…")
                    runCatching { analyzer.analyze(bmp) }
                        .onSuccess { scan ->
                            if (scan.titleCandidates.isEmpty() && scan.isbn == null) ui = ScanUi.Error(analyzer.lastError?.let { "Text recognition failed: $it" } ?: "Couldn't read any text on the cover. Try more light or move closer.")
                            else resolveCover(scan)
                        }
                        .onFailure { ui = ScanUi.Error("Scan failed: ${it.message}") }
                }
                Mode.COMIC_PAGE -> {
                    val book = comic ?: app.repo.newCameraComic(comicTitle, comicLang, comicOrder, prose = comicProse).also { comic = it }
                    ui = ScanUi.Busy("Saving page…")
                    val idx = app.repo.appendCameraPage(book, bmp)
                    com.tapread.AppLog.add("camera page $idx saved for '${book.title}' (${bmp.width}x${bmp.height}) kind=${book.kind}")
                    ReaderService.play(ctx, book.id, Cursor(idx, 0))
                    ui = ScanUi.Idle
                    message("Reading page ${idx + 1}. Photograph the next page when ready.")
                }
            } } catch (t: Throwable) {
                com.tapread.AppLog.e("onCaptured", t)
                ui = ScanUi.Error("Failed: ${t.javaClass.simpleName}: ${t.message}")
            } finally { runCatching { bmp.recycle() } }
        }
    }

    fun buzz() {
        runCatching {
            val v = if (Build.VERSION.SDK_INT >= 31) (ctx.getSystemService(VibratorManager::class.java)).defaultVibrator
                    else @Suppress("DEPRECATION") ctx.getSystemService(Vibrator::class.java)
            v.vibrate(VibrationEffect.createOneShot(70, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    /**
     * The phone was physically tapped on something. Use the cover the camera saw in the
     * last few seconds on the way down; otherwise take a photo once the phone is lifted.
     */
    fun onBump() {
        if (mode != Mode.COVER || autoPaused || ui is ScanUi.Busy) return
        if (ui !is ScanUi.Idle) ui = ScanUi.Idle
        buzz()
        tapFlash = true
        val recent = recentScan?.takeIf { System.currentTimeMillis() - it.second < 5000 }?.first
        if (recent != null) {
            autoPaused = true
            resolveCover(recent)
            return
        }
        val ic = capture ?: return
        autoPaused = true
        ui = ScanUi.Busy("Tapped — lift the phone a little…")
        scope.launch {
            delay(1300)
            runCatching { takeBitmap(ic, ctx) }
                .onSuccess(::onCaptured)
                .onFailure { ui = ScanUi.Error("Camera error: ${it.message}") }
        }
    }

    // Accelerometer bump detector: a sharp spike = the phone touched the cover.
    DisposableEffect(Unit) {
        val sm = ctx.getSystemService(SensorManager::class.java)
        val accel = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var lastBump = 0L
        var smooth = SensorManager.GRAVITY_EARTH   // slow-moving baseline (gravity + hand motion)
        var lastUi = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val g = sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2])
                // A tap is a brief spike above the recent baseline; slow tilting/walking barely moves it.
                val spike = kotlin.math.abs(g - smooth)
                smooth += (g - smooth) * 0.05f
                val now = System.currentTimeMillis()
                if (spike > peakG) peakG = spike
                if (now - lastUi > 300) { lastUi = now; peakG *= 0.6f }
                if (spike > 3.5f && now - lastBump > 1500) {
                    lastBump = now
                    onBump()
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (accel != null) sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_FASTEST)
        onDispose { sm.unregisterListener(listener) }
    }
    LaunchedEffect(tapFlash) { if (tapFlash) { delay(400); tapFlash = false } }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(12.dp, 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(mode == Mode.COVER, { mode = Mode.COVER }, label = { Text("Book cover") })
            FilterChip(mode == Mode.COMIC_PAGE, { if (comic == null) comicSetup = true else mode = Mode.COMIC_PAGE },
                label = { Text(comic?.let { "${if (it.kind == com.tapread.model.BookKind.TEXT) "Book" else "Comic"} pages (${it.pageCount} so far)" } ?: "Read pages (live)") })
        }
        Box(Modifier.fillMaxWidth().weight(1f).background(Color.Black)) {
            if (cam.status.isGranted) {
                CameraPreview(onReady = { capture = it }, onFrame = ::onFrame)
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Camera permission is needed to read covers.", color = Color.White)
                    Button(onClick = { cam.launchPermissionRequest() }, Modifier.padding(top = 12.dp)) { Text("Allow camera") }
                }
            }
            if (tapFlash) Box(Modifier.fillMaxSize().background(Color(0x66F9A03F)))
            // Touching the preview counts as a tap too.
            Box(Modifier.fillMaxSize().pointerInput(mode) {
                detectTapGestures { if (mode == Mode.COVER) { autoPaused = false; onBump() } else capture?.let { ic ->
                    ui = ScanUi.Busy("Capturing…"); scope.launch { runCatching { takeBitmap(ic, ctx) }.onSuccess(::onCaptured).onFailure { ui = ScanUi.Error("Camera error: ${it.message}") } } } }
            })
            Card(Modifier.align(Alignment.TopCenter).padding(12.dp)) {
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Nfc, null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        when {
                            modules == "downloading" -> "Downloading text-recognition models from Google Play (one time, needs internet)… scanning starts when done."
                            modules.startsWith("failed") -> "Text recognition unavailable: $modules"
                            mode == Mode.COMIC_PAGE && comic?.kind == com.tapread.model.BookKind.TEXT -> "Fill the frame with one page (or a two-page spread), tap the shutter, and it reads it. Snap the next page whenever you like — it keeps going."
                            mode == Mode.COMIC_PAGE -> "Fill the frame with one comic page, then tap the shutter. Bubbles are read in ${comic?.readingOrder?.label ?: comicOrder.label} order."
                            settings.autoScan && !autoPaused -> liveDetected?.let { "Seeing: “$it” — hold still…" }
                                ?: "Bring the phone down onto the front cover and tap it on the book — or just hover 20–30 cm above it. Either starts the book." + if (nfcAvailable) " NFC stickers work too." else ""
                            nfcAvailable -> "Tap the phone on the cover's NFC sticker — or frame the cover and tap the shutter."
                            else -> "Frame the front cover (or the ISBN barcode on the back) and tap the shutter."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (mode == Mode.COVER) {
                val armed = settings.autoScan && !autoPaused && ui is ScanUi.Idle
                Text(
                    if (armed) "● Tap sensor armed  ·  bump %.1f".format(peakG) else "○ Tap sensor paused — press “Scan again”",
                    Modifier.align(Alignment.BottomStart).padding(16.dp, 0.dp, 16.dp, 110.dp).background(Color(0x99000000)).padding(6.dp, 3.dp),
                    color = if (armed) Color(0xFF9CFF9C) else Color(0xFFFFD27F), style = MaterialTheme.typography.labelSmall,
                )
            }
            Button(
                onClick = {
                    val ic = capture ?: return@Button
                    ui = ScanUi.Busy("Capturing…")
                    scope.launch {
                        runCatching { takeBitmap(ic, ctx) }
                            .onSuccess(::onCaptured)
                            .onFailure { com.tapread.AppLog.e("capture", it); ui = ScanUi.Error("Camera error: ${it.message}") }
                    }
                },
                enabled = capture != null && ui !is ScanUi.Busy,
                modifier = Modifier.align(Alignment.BottomCenter).padding(20.dp).size(76.dp),
                shape = androidx.compose.foundation.shape.CircleShape,
            ) { Icon(Icons.Filled.CameraAlt, "Capture", Modifier.size(32.dp)) }
        }

        // Result panel
        Column(Modifier.fillMaxWidth().heightIn(max = 320.dp).verticalScroll(rememberScrollState()).padding(12.dp)) {
            when (val u = ui) {
                ScanUi.Idle -> if (playback.bookId != null) Column {
                    Text("Now: ${playback.title} — ${playback.status}" + (playback.current?.let { "\n“${it.text.take(120)}”" } ?: ""), style = MaterialTheme.typography.bodySmall)
                    playback.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
                is ScanUi.Busy -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp)); Spacer(Modifier.width(10.dp)); Text(u.msg)
                }
                is ScanUi.Error -> Column { Text(u.msg, color = MaterialTheme.colorScheme.error); TextButton(onClick = { ui = ScanUi.Idle; autoPaused = false; lastSeen = null }) { Text("Scan again") } }
                is ScanUi.CoverResult -> CoverResultPanel(u, openReader = openReader, retry = { ui = ScanUi.Idle; autoPaused = false; lastSeen = null },
                    onSearch = { q ->
                        ui = u.copy(searching = true)
                        scope.launch { ui = u.copy(free = searchFree(listOf(q), u.scan.language), searching = false, scan = u.scan.copy(titleCandidates = listOf(q) + u.scan.titleCandidates)) }
                    },
                    onReadPages = { title, lang ->
                        comic = app.repo.newCameraComic(title, lang, ReadingOrder.LTR, prose = true, author = u.meta?.author ?: "", isbn = u.scan.isbn)
                        ui = ScanUi.Idle; mode = Mode.COMIC_PAGE
                        message("Photograph the first page and tap the shutter.")
                    })
            }
        }
    }

    if (comicSetup) {
        AlertDialog(
            onDismissRequest = { comicSetup = false },
            title = { Text("Read pages with the camera") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(comicTitle, { comicTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LanguageDropdown(comicLang, { comicLang = it; comicOrder = defaultOrder(it) }, Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(comicProse, { comicProse = true }, label = { Text("Book / novel") })
                        FilterChip(!comicProse, { comicProse = false }, label = { Text("Comic / manga") })
                    }
                    if (!comicProse) ReadingOrder.entries.forEach { ro ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(comicOrder == ro, onClick = { comicOrder = ro }); Text(ro.label)
                        }
                    }
                }
            },
            confirmButton = { Button(onClick = { comicSetup = false; mode = Mode.COMIC_PAGE }) { Text("Start") } },
            dismissButton = { TextButton(onClick = { comicSetup = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CoverResultPanel(u: ScanUi.CoverResult, openReader: (String) -> Unit, retry: () -> Unit,
                             onSearch: (String) -> Unit, onReadPages: (title: String, lang: String) -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val scope = rememberCoroutineScope()
    var query by remember(u.scan) { mutableStateOf(u.meta?.title ?: u.scan.titleCandidates.firstOrNull() ?: "") }
    val pick = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            runCatching { app.repo.importFile(uri, titleHint = u.meta?.title ?: u.scan.titleCandidates.firstOrNull()) }
                .onSuccess { b ->
                    app.library.update(b.id) { it.copy(author = u.meta?.author ?: "", isbn = u.scan.isbn, coverUrl = u.meta?.coverUrl) }
                    ReaderService.play(ctx, b.id); openReader(b.id)
                }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Cover text: " + u.scan.titleCandidates.joinToString(" / "), style = MaterialTheme.typography.bodySmall)
        u.scan.isbn?.let { Text("ISBN $it", style = MaterialTheme.typography.bodySmall) }
        u.meta?.let { Text("${it.title}${if (it.author.isNotBlank()) " — " + it.author else ""}  (${it.source})", fontWeight = FontWeight.SemiBold) }
        if (u.searching) Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Looking for a free full text…")
        }
        u.free.forEach { g ->
            Card {
                Column(Modifier.padding(10.dp)) {
                    Text(g.title, fontWeight = FontWeight.SemiBold)
                    Text("${g.author}  ·  ${g.source}  ·  ${langLabel(g.language)}", style = MaterialTheme.typography.bodySmall)
                    Button(onClick = {
                        val b = app.repo.addFromMeta(g.copy(isbn = u.scan.isbn))
                        ReaderService.play(ctx, b.id); openReader(b.id)
                    }, Modifier.padding(top = 6.dp)) { Text("Read this now") }
                }
            }
        }
        if (!u.searching && u.free.isEmpty()) {
            Text(
                if (u.meta != null) "Found the title, but no free full text exists (Project Gutenberg + Internet Archive checked) — it's still in copyright. You can read the physical pages with the camera, or attach the ebook you own."
                else "No free copy found for that cover text. Fix the title below and search again, read the pages with the camera, or attach the ebook file.",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(query, { query = it }, label = { Text("Title to search") }, singleLine = true, modifier = Modifier.weight(1f))
                Button(onClick = { onSearch(query) }, enabled = query.length >= 3) { Text("Search") }
            }
            Button(onClick = { onReadPages(u.meta?.title ?: query.ifBlank { "Camera book" }, u.meta?.language?.takeIf { it != "en" } ?: u.scan.language) },
                Modifier.fillMaxWidth()) { Text("📷 Read the pages with the camera") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { pick.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "application/octet-stream")) }) { Text("Attach ebook file") }
                OutlinedButton(onClick = {
                    val b = app.repo.addFromMeta(u.meta ?: BookMeta(title = u.scan.titleCandidates.firstOrNull() ?: query.ifBlank { "Untitled" }, isbn = u.scan.isbn, language = u.scan.language, source = "cover scan"))
                    openReader(b.id)
                }) { Text("Save to shelf") }
            }
        }
        TextButton(onClick = retry) { Text("Scan again") }
    }
}

@Composable
private fun CameraPreview(onReady: (ImageCapture) -> Unit, onFrame: (Bitmap) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    AndroidView(factory = { c ->
        val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
        val future = ProcessCameraProvider.getInstance(c)
        future.addListener({
            val provider = future.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            // ~4 MP is plenty for OCR and keeps the decode under control (12 MP + rotation OOM'd the app).
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setResolutionSelector(ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(2400, 1800), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                .build()
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(ResolutionSelector.Builder()
                    .setResolutionStrategy(ResolutionStrategy(Size(1280, 960), ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)).build())
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            var lastFrame = 0L
            analysis.setAnalyzer(executor) { proxy ->
                val now = System.currentTimeMillis()
                if (now - lastFrame < 1200) { proxy.close(); return@setAnalyzer }
                lastFrame = now
                try {
                    val raw = proxy.toBitmap()
                    val rot = proxy.imageInfo.rotationDegrees
                    val bmp = if (rot != 0) Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else raw
                    if (bmp !== raw) raw.recycle()
                    onFrame(bmp)
                } catch (_: Throwable) {
                } finally { proxy.close() }
            }
            runCatching {
                provider.unbindAll()
                provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture, analysis)
                onReady(capture)
            }
        }, ContextCompat.getMainExecutor(c))
        view
    }, modifier = Modifier.fillMaxSize())
}

private suspend fun takeBitmap(capture: ImageCapture, ctx: android.content.Context): Bitmap = suspendCoroutine { cont ->
    capture.takePicture(ContextCompat.getMainExecutor(ctx), object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            try {
                val rot = image.imageInfo.rotationDegrees
                val raw = image.toBitmap()
                image.close()
                // Rotate and downscale in one step, then drop the full-size decode right away.
                val longest = maxOf(raw.width, raw.height)
                val scale = if (longest > 2400) 2400f / longest else 1f
                val m = Matrix().apply { postScale(scale, scale); postRotate(rot.toFloat()) }
                val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
                if (out !== raw) raw.recycle()
                com.tapread.AppLog.add("captured ${out.width}x${out.height}")
                cont.resume(out)
            } catch (e: Throwable) {
                com.tapread.AppLog.e("capture decode", e)
                runCatching { image.close() }
                cont.resumeWithException(Exception(e.message ?: e.javaClass.simpleName))
            }
        }
        override fun onError(e: ImageCaptureException) { cont.resumeWithException(e) }
    })
}
