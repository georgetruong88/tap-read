package com.tapread.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tapread.TapReadApp
import com.tapread.model.Book
import com.tapread.model.BookKind
import com.tapread.model.Chunk
import com.tapread.model.Cursor
import com.tapread.model.ReadingOrder
import com.tapread.playback.ReaderService
import com.tapread.voice.VoiceProfiles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(bookId: String, back: () -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val books by app.library.books.collectAsState()
    val book = books.firstOrNull { it.id == bookId }
    val pb by ReaderService.state.collectAsState()
    val settings by app.prefs.settings.collectAsState()
    val active = pb.bookId == bookId

    if (book == null) {
        Column(Modifier.fillMaxSize().padding(24.dp)) { Text("Book not found."); TextButton(onClick = back) { Text("Back") } }
        return
    }

    val cursor = if (active) pb.cursor else Cursor(book.progressPage, book.progressChunk)
    val paged = app.repo.isPaged(book)
    val profile = VoiceProfiles.get(book.voiceProfileId)
        ?: VoiceProfiles.get(settings.defaultVoices[book.language.substringBefore('-')])
        ?: VoiceProfiles.defaultFor(book.language)

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Column { Text(book.title, maxLines = 1); if (book.author.isNotBlank()) Text(book.author, style = MaterialTheme.typography.bodySmall) } },
            navigationIcon = { IconButton(onClick = back) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
        )

        // Voice + language row
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            var voiceMenu by remember { mutableStateOf(false) }
            Box(Modifier.weight(1f)) {
                OutlinedButton(onClick = { voiceMenu = true }, Modifier.fillMaxWidth()) { Text(profile.name, maxLines = 1) }
                DropdownMenu(expanded = voiceMenu, onDismissRequest = { voiceMenu = false }) {
                    VoiceProfiles.forLanguage(book.language).forEach { p ->
                        DropdownMenuItem(
                            text = { Column { Text(p.name); Text(p.fidelity.name.lowercase().replaceFirstChar { it.uppercase() } + (if (p.note.isNotBlank()) " · " + p.note.take(60) else ""), style = MaterialTheme.typography.labelSmall) } },
                            onClick = {
                                voiceMenu = false
                                if (active) ReaderService.setVoice(ctx, p.id) else app.library.update(book.id) { it.copy(voiceProfileId = p.id) }
                            })
                    }
                }
            }
            var langMenu by remember { mutableStateOf(false) }
            Box {
                OutlinedButton(onClick = { langMenu = true }) { Text(langLabel(book.language), maxLines = 1) }
                DropdownMenu(expanded = langMenu, onDismissRequest = { langMenu = false }) {
                    LANGUAGES.forEach { l ->
                        DropdownMenuItem(text = { Text(l.label) }, onClick = {
                            langMenu = false
                            if (active) ReaderService.pause(ctx)
                            app.repo.setLanguage(book, l.code)
                        })
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            FidelityChip(profile.fidelity)
            Spacer(Modifier.width(8.dp))
            Text(if (active && pb.source.isNotBlank()) pb.source else (app.voices.providerFor(profile)?.label ?: "On-device voice"),
                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (profile.note.isNotBlank()) Text(profile.note, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        if (book.kind == BookKind.COMIC) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReadingOrder.entries.forEach { ro ->
                    FilterChip(book.readingOrder == ro, {
                        if (active) ReaderService.pause(ctx)
                        app.repo.setReadingOrder(book, ro)
                    }, label = { Text(ro.label) })
                }
            }
        }

        // Body
        Box(Modifier.fillMaxWidth().weight(1f)) {
            if (book.kind == BookKind.COMIC) ComicBody(book, cursor, if (active) pb.pageChunks else emptyList(), active)
            else ProseBody(book, cursor, if (active) pb.pageChunks else null, paged)
        }

        // Status
        Column(Modifier.padding(horizontal = 16.dp)) {
            val status = when {
                !active -> if (paged) "Page ${cursor.page + 1} of ${book.pageCount}" else if (book.totalChunks > 0) "${100 * cursor.index / book.totalChunks}% read" else "Not started"
                pb.isBusy -> pb.status
                else -> pb.status
            }
            Text(status, style = MaterialTheme.typography.labelMedium)
            pb.error?.takeIf { active }?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            if (active && pb.isBusy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            else if (!paged) {
                val total = (if (active) pb.pageChunks.size else book.totalChunks).coerceAtLeast(1)
                Slider(value = cursor.index.toFloat(), valueRange = 0f..(total - 1).toFloat().coerceAtLeast(1f),
                    onValueChange = {}, onValueChangeFinished = {}, enabled = false, modifier = Modifier.height(24.dp))
            }
        }

        // Speed + transport
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Speed ${"%.2f".format(settings.speechRate)}×", style = MaterialTheme.typography.labelMedium, modifier = Modifier.width(96.dp))
            Slider(value = settings.speechRate, valueRange = 0.5f..2.0f, steps = 14,
                onValueChange = { v -> app.prefs.update { it.copy(speechRate = v) } })
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (active) ReaderService.prev(ctx) }) { Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(32.dp)) }
            if (paged) TextButton(onClick = { if (active) ReaderService.prevPage(ctx) else ReaderService.play(ctx, book.id, Cursor((cursor.page - 1).coerceAtLeast(0), 0)) }) { Text("◀ Page") }
            FilledIconButton(onClick = {
                if (active && pb.isPlaying) ReaderService.pause(ctx)
                else if (active) ReaderService.resume(ctx)
                else ReaderService.play(ctx, book.id)
            }, Modifier.size(64.dp)) {
                Icon(if (active && pb.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play/Pause", Modifier.size(36.dp))
            }
            if (paged) TextButton(onClick = { if (active) ReaderService.nextPage(ctx) else ReaderService.play(ctx, book.id, Cursor((cursor.page + 1).coerceAtMost(book.pageCount - 1), 0)) }) { Text("Page ▶") }
            IconButton(onClick = { if (active) ReaderService.next(ctx) }) { Icon(Icons.Filled.SkipNext, "Next", Modifier.size(32.dp)) }
            IconButton(onClick = { ReaderService.stop(ctx) }) { Icon(Icons.Filled.Stop, "Stop") }
        }
    }
}

@Composable
private fun ProseBody(book: Book, cursor: Cursor, liveChunks: List<Chunk>?, paged: Boolean) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    var loaded by remember(book.id, cursor.page) { mutableStateOf<List<Chunk>?>(null) }
    LaunchedEffect(book.id, book.textReady, cursor.page, book.pageCount) {
        if (liveChunks == null && book.textReady) loaded = runCatching {
            if (paged) app.repo.comicOcr.pageChunks(book, cursor.page) else app.repo.chunks(book)
        }.getOrNull()
    }
    val chunks = liveChunks ?: loaded
    if (chunks == null || (paged && chunks.isEmpty())) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(
                when {
                    paged && book.pageCount == 0 -> "No pages yet. Go to Tap / Scan → “Read pages (live)” and photograph the first page."
                    paged -> "${book.pageCount} pages photographed — press play to read page ${cursor.page + 1}."
                    book.textReady -> "Loading…"
                    else -> "Text will download when you press play."
                }, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val listState = rememberLazyListState()
    LaunchedEffect(cursor.index, chunks.size) {
        if (cursor.index in chunks.indices) listState.animateScrollToItem((cursor.index - 1).coerceAtLeast(0))
    }
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp, 8.dp)) {
        itemsIndexed(chunks, key = { i, _ -> i }) { i, c ->
            val current = i == cursor.index
            if (c.text == c.chapter && c.chapter.isNotBlank()) {
                Text(c.text, Modifier.padding(top = 18.dp, bottom = 6.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            } else {
                Text(
                    c.text,
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                        .background(if (current) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { ReaderService.play(ctx, book.id, Cursor(if (paged) cursor.page else 0, i)) }
                        .padding(6.dp, 4.dp),
                    fontSize = 17.sp, lineHeight = 26.sp,
                    color = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

@Composable
private fun ComicBody(book: Book, cursor: Cursor, liveChunks: List<Chunk>, active: Boolean) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val page = cursor.page.coerceIn(0, (book.pageCount - 1).coerceAtLeast(0))
    val file = app.library.pageFile(book.id, page)
    var chunks by remember(book.id, page, book.readingOrder, book.language) { mutableStateOf(liveChunks) }
    LaunchedEffect(book.id, page, book.readingOrder, book.language, liveChunks) {
        chunks = if (liveChunks.isNotEmpty() && liveChunks.first().page == page) liveChunks
        else if (file.exists()) runCatching { app.repo.comicOcr.pageChunks(book, page) }.getOrDefault(emptyList()) else emptyList()
    }
    val dims = remember(file.path, book.pageCount) {
        BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { if (file.exists()) BitmapFactory.decodeFile(file.path, it) }
    }
    if (!file.exists() || dims.outWidth <= 0) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text("No pages yet. Use Tap / Scan → Comic page to photograph pages, or import a CBZ/PDF.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        return
    }
    val ratio = dims.outWidth.toFloat() / dims.outHeight
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().aspectRatio(ratio)) {
            AsyncImage(file, "Page ${page + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            val cur = if (active) cursor.index else -1
            Canvas(Modifier.fillMaxSize().pointerInput(chunks) {
                detectTapGestures { pos ->
                    val sx = size.width.toFloat() / dims.outWidth; val sy = size.height.toFloat() / dims.outHeight
                    chunks.firstOrNull { c -> c.box != null && pos.x in c.box.left * sx..c.box.right * sx && pos.y in c.box.top * sy..c.box.bottom * sy }
                        ?.let { ReaderService.play(ctx, book.id, Cursor(page, it.index)) }
                }
            }) {
                val sx = size.width / dims.outWidth; val sy = size.height / dims.outHeight
                chunks.forEach { c ->
                    val b = c.box ?: return@forEach
                    val tl = Offset(b.left * sx, b.top * sy); val sz = Size(b.width * sx, b.height * sy)
                    val isCur = c.index == cur
                    drawRect(if (isCur) Color(0xFFF9A03F).copy(alpha = 0.35f) else Color(0xFF5FA8D3).copy(alpha = 0.12f), tl, sz)
                    drawRect(if (isCur) Color(0xFFF9A03F) else Color(0xFF5FA8D3), tl, sz, style = Stroke(if (isCur) 5f else 2f))
                }
            }
        }
        Text("Page ${page + 1} / ${book.pageCount}  ·  ${chunks.size} bubbles  ·  tap a bubble to read from there",
            Modifier.padding(12.dp, 6.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        chunks.getOrNull(if (active) cursor.index else -1)?.let {
            Text(it.text, Modifier.padding(horizontal = 12.dp), fontSize = 16.sp, lineHeight = 24.sp)
        }
    }
}
