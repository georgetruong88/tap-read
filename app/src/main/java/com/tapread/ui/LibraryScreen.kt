package com.tapread.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tapread.TapReadApp
import com.tapread.model.Book
import com.tapread.model.BookKind
import com.tapread.model.ReadingOrder
import com.tapread.playback.ReaderService
import kotlinx.coroutines.launch

@Composable
fun LibraryScreen(openReader: (String) -> Unit, message: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    val books by app.library.books.collectAsState()
    val pendingWrite by AppEvents.pendingTagWrite.collectAsState()
    val scope = rememberCoroutineScope()
    var fabMenu by remember { mutableStateOf(false) }
    var comicDialog by remember { mutableStateOf(false) }
    var pasteDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf<String?>(null) }

    val pickBook = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            busy = "Importing book…"
            runCatching { app.repo.importFile(uri) }
                .onSuccess { openReader(it.id) }
                .onFailure { message("Import failed: ${it.message}") }
            busy = null
        }
    }

    var comicTitle by remember { mutableStateOf("") }
    var comicLang by remember { mutableStateOf("en") }
    var comicOrder by remember { mutableStateOf(ReadingOrder.LTR) }
    val pickComic = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            busy = "Importing comic…"
            runCatching {
                app.repo.importComic(uris, comicTitle.ifBlank { "Comic ${books.size + 1}" }, comicLang, comicOrder) { busy = it }
            }.onSuccess { openReader(it.id) }
                .onFailure { message("Import failed: ${it.message}") }
            busy = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        if (books.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                Icon(Icons.Filled.MenuBook, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text("Your shelf is empty", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text("Add a book or comic with +, or go to Tap / Scan and photograph a cover — public-domain books are fetched automatically.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp, 12.dp, 12.dp, 96.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(books, key = { it.id }) { b ->
                    BookRow(b, onOpen = { openReader(b.id) },
                        onPlay = { ReaderService.play(ctx, b.id); openReader(b.id) },
                        onLinkTag = { AppEvents.pendingTagWrite.value = b.id },
                        onDelete = { ReaderService.stop(ctx); app.library.delete(b.id) },
                        onImportText = { pickBook.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "text/html")) },
                        message = message)
                }
            }
        }

        busy?.let {
            Card(Modifier.align(Alignment.TopCenter).padding(16.dp)) {
                Column(Modifier.padding(16.dp)) { Text(it); LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp)) }
            }
        }

        pendingWrite?.let { id ->
            AlertDialog(
                onDismissRequest = { AppEvents.pendingTagWrite.value = null },
                icon = { Icon(Icons.Filled.Nfc, null) },
                title = { Text("Tap a sticker on the cover") },
                text = { Text("Hold the phone against the NFC sticker on “${app.library.get(id)?.title}”. The tag will be written so tapping it starts this book.") },
                confirmButton = { TextButton(onClick = { AppEvents.pendingTagWrite.value = null }) { Text("Cancel") } },
            )
        }

        Column(Modifier.align(Alignment.BottomEnd).padding(16.dp), horizontalAlignment = Alignment.End) {
            DropdownMenu(expanded = fabMenu, onDismissRequest = { fabMenu = false }) {
                DropdownMenuItem(text = { Text("Import book (EPUB · PDF · TXT)") }, onClick = {
                    fabMenu = false
                    pickBook.launch(arrayOf("application/epub+zip", "application/pdf", "text/plain", "text/html", "application/octet-stream"))
                })
                DropdownMenuItem(text = { Text("Import comic / manga (CBZ · CBR · PDF · images)") }, onClick = {
                    fabMenu = false; comicDialog = true
                })
                DropdownMenuItem(text = { Text("Paste text") }, onClick = { fabMenu = false; pasteDialog = true })
            }
            FloatingActionButton(onClick = { fabMenu = true }) { Icon(Icons.Filled.Add, "Add") }
        }
    }

    if (comicDialog) {
        AlertDialog(
            onDismissRequest = { comicDialog = false },
            title = { Text("Import comic") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(comicTitle, { comicTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    LanguageDropdown(comicLang, { comicLang = it; comicOrder = defaultOrder(it) }, Modifier.fillMaxWidth(), "Language of the text")
                    Text("Reading order", style = MaterialTheme.typography.labelLarge)
                    ReadingOrder.entries.forEach { ro ->
                        Row(Modifier.fillMaxWidth().selectable(comicOrder == ro) { comicOrder = ro }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(comicOrder == ro, onClick = { comicOrder = ro })
                            Column { Text(ro.label); Text(ro.hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        }
                    }
                    Text("Pick one CBZ/CBR/PDF, or select all page images at once.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                Button(onClick = {
                    comicDialog = false
                    pickComic.launch(arrayOf("application/zip", "application/vnd.comicbook+zip", "application/vnd.comicbook-rar",
                        "application/x-rar-compressed", "application/x-cbz", "application/x-cbr", "application/pdf", "image/*", "application/octet-stream"))
                }) { Text("Choose files") }
            },
            dismissButton = { TextButton(onClick = { comicDialog = false }) { Text("Cancel") } },
        )
    }

    if (pasteDialog) {
        var t by remember { mutableStateOf("") }
        var body by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { pasteDialog = false },
            title = { Text("Paste text") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(t, { t = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(body, { body = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth().height(220.dp))
                }
            },
            confirmButton = {
                Button(enabled = body.length > 20, onClick = {
                    pasteDialog = false
                    scope.launch { openReader(app.repo.importText(t.ifBlank { "Pasted text" }, body).id) }
                }) { Text("Add") }
            },
            dismissButton = { TextButton(onClick = { pasteDialog = false }) { Text("Cancel") } },
        )
    }
}

fun defaultOrder(lang: String) = when (lang) { "ja" -> ReadingOrder.RTL; "ko" -> ReadingOrder.VERTICAL; else -> ReadingOrder.LTR }

@Composable
private fun BookRow(b: Book, onOpen: () -> Unit, onPlay: () -> Unit, onLinkTag: () -> Unit, onDelete: () -> Unit,
                    onImportText: () -> Unit, message: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = TapReadApp.get(ctx)
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth().clickable(onClick = onOpen)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            val cover: Any? = when {
                app.repo.isPaged(b) && b.pageCount > 0 -> app.library.pageFile(b.id, 0)
                else -> b.coverUrl
            }
            Box(Modifier.size(56.dp, 76.dp).clip(RoundedCornerShape(6.dp))) {
                if (cover != null) AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Box(Modifier.fillMaxSize().clickable(onClick = onOpen), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MenuBook, null, tint = MaterialTheme.colorScheme.primary)
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(b.title, fontWeight = FontWeight.SemiBold, maxLines = 2)
                if (b.author.isNotBlank()) Text(b.author, style = MaterialTheme.typography.bodySmall)
                val meta = buildList {
                    add(b.kind.label); add(langLabel(b.language))
                    if (b.kind == BookKind.COMIC) add("${b.pageCount} pages · ${b.readingOrder.label}")
                    else if (b.sourceType == com.tapread.model.SourceType.CAMERA_PAGES) add("${b.pageCount} camera pages")
                    if (b.nfcTagId != null) add("NFC linked")
                    if (!b.textReady && b.sourceType != com.tapread.model.SourceType.GUTENBERG) add("no text yet")
                }
                Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val progress = when {
                    app.repo.isPaged(b) && b.pageCount > 0 -> b.progressPage.toFloat() / b.pageCount
                    b.totalChunks > 0 -> b.progressChunk.toFloat() / b.totalChunks
                    else -> 0f
                }
                if (progress > 0f) LinearProgressIndicator(progress = { progress }, Modifier.fillMaxWidth().padding(top = 6.dp))
            }
            IconButton(onClick = onPlay) { Icon(Icons.Filled.PlayArrow, "Read") }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Link NFC tag on cover") }, onClick = { menu = false; onLinkTag() })
                    if (!b.textReady && b.sourceType == com.tapread.model.SourceType.TEXT)
                        DropdownMenuItem(text = { Text("Attach ebook file") }, onClick = { menu = false; onImportText() })
                    DropdownMenuItem(text = { Text("Restart from beginning") }, onClick = {
                        menu = false; app.library.update(b.id) { it.copy(progressPage = 0, progressChunk = 0) }
                    })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = { menu = false; confirmDelete = true })
                }
            }
        }
    }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false },
        title = { Text("Delete “${b.title}”?") },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDelete(); message("Deleted") }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
    )
}
