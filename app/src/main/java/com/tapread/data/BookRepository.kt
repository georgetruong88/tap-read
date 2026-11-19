package com.tapread.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tapread.book.Chunker
import com.tapread.book.Language
import com.tapread.book.TextExtractor
import com.tapread.comic.ComicImporter
import com.tapread.comic.ComicOcr
import com.tapread.model.BookKind
import com.tapread.model.ReadingOrder
import com.tapread.lookup.BookLookup
import com.tapread.lookup.BookMeta
import com.tapread.model.Book
import com.tapread.model.Chunk
import com.tapread.model.SourceType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Normalizer

class BookRepository(
    private val context: Context,
    val library: LibraryStore,
    private val lookup: BookLookup,
) {
    @Volatile private var chunkCache: Pair<String, List<Chunk>>? = null
    val comics = ComicImporter(context, library)
    val comicOcr = ComicOcr(library)

    /** Uniform access to speakable chunks: one "page" for prose, N OCR'd pages for comics. */
    interface ChunkProvider {
        val pageCount: Int
        suspend fun page(p: Int): List<Chunk>
    }

    fun isPaged(book: Book) = book.kind == BookKind.COMIC || book.sourceType == SourceType.CAMERA_PAGES

    suspend fun provider(book: Book): ChunkProvider = when {
        isPaged(book) -> object : ChunkProvider {
            override val pageCount get() = library.get(book.id)?.pageCount ?: book.pageCount
            override suspend fun page(p: Int) =
                if (p in 0 until pageCount) comicOcr.pageChunks(library.get(book.id) ?: book, p) else emptyList()
        }
        else -> {
            val all = chunks(book)
            object : ChunkProvider {
                override val pageCount = 1
                override suspend fun page(p: Int) = if (p == 0) all else emptyList()
            }
        }
    }

    // ── Comics ────────────────────────────────────────────────────────────────

    suspend fun importComic(uris: List<Uri>, title: String, language: String, order: ReadingOrder,
                            onStatus: (String) -> Unit = {}): Book {
        uris.forEach { runCatching { context.contentResolver.takePersistableUriPermission(it, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
        val id = library.newId()
        val pages = comics.import(id, uris, onStatus)
        require(pages > 0) { "No pages found in that file" }
        val book = Book(id = id, title = title, language = language, kind = BookKind.COMIC, sourceType = SourceType.COMIC,
            readingOrder = order, pageCount = pages, textReady = true)
        library.upsert(book)
        return book
    }

    /** Creates an empty comic (or prose book) that camera captures get appended to. */
    fun newCameraComic(title: String, language: String, order: ReadingOrder, prose: Boolean = false, author: String = "", isbn: String? = null): Book {
        val book = Book(id = library.newId(), title = title, author = author, isbn = isbn, language = language,
            kind = if (prose) BookKind.TEXT else BookKind.COMIC,
            sourceType = if (prose) SourceType.CAMERA_PAGES else SourceType.COMIC,
            readingOrder = order, pageCount = 0, textReady = true)
        library.upsert(book)
        return book
    }

    suspend fun appendCameraPage(book: Book, bitmap: android.graphics.Bitmap): Int {
        val idx = comics.appendPage(book.id, bitmap)
        library.update(book.id) { it.copy(pageCount = idx + 1) }
        return idx
    }

    fun setReadingOrder(book: Book, order: ReadingOrder) {
        library.update(book.id) { it.copy(readingOrder = order) }
    }

    fun setLanguage(book: Book, lang: String) {
        if (isPaged(book) && lang != book.language) comicOcr.invalidate(book)
        library.update(book.id) { it.copy(language = lang, voiceProfileId = null) }
    }

    /** Imports an EPUB/PDF/TXT picked with the file chooser or opened from another app. */
    suspend fun importFile(uri: Uri, titleHint: String? = null): Book = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val text = TextExtractor.extract(context, uri)
        require(text.length > 20) { "No readable text found in this file" }
        val name = TextExtractor.queryName(context, uri)
        val id = library.newId()
        library.textFile(id).writeText(text)
        val chunks = Chunker.chunk(text)
        val book = Book(
            id = id,
            title = titleHint?.takeIf { it.isNotBlank() } ?: name.substringBeforeLast('.').ifBlank { "Untitled" },
            language = Language.detect(text),
            sourceType = SourceType.FILE,
            sourceUri = uri.toString(),
            totalChunks = chunks.size,
            textReady = true,
        )
        library.upsert(book)
        chunkCache = id to chunks
        book
    }

    /** Adds a pasted/typed text as a book. */
    suspend fun importText(title: String, text: String): Book = withContext(Dispatchers.IO) {
        val id = library.newId()
        library.textFile(id).writeText(text)
        val chunks = Chunker.chunk(text)
        val book = Book(id = id, title = title, language = Language.detect(text), sourceType = SourceType.TEXT,
            totalChunks = chunks.size, textReady = true)
        library.upsert(book)
        chunkCache = id to chunks
        book
    }

    /** Registers a Project Gutenberg book; the text downloads on first play. */
    fun addFromMeta(meta: BookMeta, nfcTagId: String? = null): Book {
        val book = Book(
            id = library.newId(),
            title = meta.title,
            author = meta.author,
            isbn = meta.isbn,
            language = meta.language,
            sourceType = if (meta.textUrl != null) SourceType.GUTENBERG else SourceType.TEXT,
            sourceUri = meta.textUrl,
            coverUrl = meta.coverUrl,
            nfcTagId = nfcTagId,
            textReady = false,
        )
        library.upsert(book)
        return book
    }

    /** Makes sure the cached text exists (downloads Gutenberg text if needed). */
    suspend fun ensureText(book: Book, onStatus: (String) -> Unit = {}): Book = withContext(Dispatchers.IO) {
        val f = library.textFile(book.id)
        if (book.textReady && f.exists() && f.length() > 0) return@withContext book
        val text = when (book.sourceType) {
            SourceType.GUTENBERG -> {
                onStatus("Downloading text…")
                val raw = lookup.download(book.sourceUri ?: error("No text URL"))
                val cleaned = if (book.sourceUri!!.contains(".htm")) TextExtractor.html(raw) else raw
                val stripped = TextExtractor.stripGutenberg(cleaned).replace("\u000C", "\n\n") // IA page breaks
                // Gutenberg "CHAPTER I"-style headings become chapter markers.
                stripped.replace(Regex("(?m)^((CHAPTER|Chapter|BOOK|Book|PART|Part|第[一二三四五六七八九十百千0-9]+[章回卷節节])\\b[^\\n]{0,60})$")) {
                    "\n${TextExtractor.CHAPTER_MARK}${it.value.trim()}\n"
                }
            }
            SourceType.FILE -> {
                onStatus("Reading file…")
                TextExtractor.extract(context, Uri.parse(book.sourceUri ?: error("No file")))
            }
            SourceType.TEXT -> error("This book has no text yet. Import its EPUB/PDF/TXT file.")
            SourceType.COMIC, SourceType.CAMERA_PAGES -> return@withContext book
        }
        require(text.length > 20) { "The text came back empty" }
        f.writeText(text)
        val chunks = Chunker.chunk(text)
        chunkCache = book.id to chunks
        val lang = if (book.sourceType == SourceType.FILE) Language.detect(text) else book.language
        val updated = book.copy(textReady = true, totalChunks = chunks.size, language = lang)
        library.upsert(updated)
        updated
    }

    suspend fun chunks(book: Book): List<Chunk> = withContext(Dispatchers.IO) {
        chunkCache?.takeIf { it.first == book.id }?.second ?: run {
            val c = Chunker.chunk(library.textFile(book.id).readText())
            chunkCache = book.id to c
            c
        }
    }

    // ── Cover matching ────────────────────────────────────────────────────────

    fun matchTitle(candidates: List<String>): Book? {
        var best: Book? = null
        var bestScore = 0.0
        for (b in library.books.value) for (c in candidates) {
            val s = similarity(b.title, c)
            if (s > bestScore) { bestScore = s; best = b }
        }
        return if (bestScore >= 0.5) best else null
    }

    companion object {
        fun normalize(s: String): String =
            Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
                .replace(Regex("\\p{M}+"), "").replace('đ', 'd')
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ").replace(Regex("\\s+"), " ").trim()

        /** Jaccard on words for alphabetic text, on character bigrams for CJK. */
        fun similarity(a: String, b: String): Double {
            val na = normalize(a); val nb = normalize(b)
            if (na.isEmpty() || nb.isEmpty()) return 0.0
            if (na == nb) return 1.0
            if (na.length > 3 && nb.contains(na) || nb.length > 3 && na.contains(nb)) return 0.85
            val cjk = Language.isCjk(na + nb)
            val sa = if (cjk) na.replace(" ", "").windowed(2).toSet() else na.split(" ").toSet()
            val sb = if (cjk) nb.replace(" ", "").windowed(2).toSet() else nb.split(" ").toSet()
            if (sa.isEmpty() || sb.isEmpty()) return 0.0
            return sa.intersect(sb).size.toDouble() / sa.union(sb).size
        }
    }
}
