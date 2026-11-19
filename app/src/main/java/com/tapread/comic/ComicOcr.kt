package com.tapread.comic

import android.graphics.BitmapFactory
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.tapread.scan.Recognizers
import com.tapread.book.Chunker
import com.tapread.book.Language
import com.tapread.model.BookKind
import com.tapread.data.LibraryStore
import com.tapread.model.Book
import com.tapread.model.Box
import com.tapread.model.Chunk
import com.tapread.model.ReadingOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

/**
 * OCRs one comic page into speech bubbles ordered the way a human would read them.
 * Results are cached as JSON next to the page so a re-read costs nothing.
 */
class ComicOcr(private val library: LibraryStore) {
    private val gson = Gson()
    private val locks = HashMap<String, Mutex>()


    private data class Bubble(val text: String, val box: Box)

    suspend fun pageChunks(book: Book, page: Int): List<Chunk> {
        val cache = library.pageOcrFile(book.id, page)
        val key = "${book.id}:$page:${book.readingOrder}:${book.language}"
        val lock = synchronized(locks) { locks.getOrPut(key) { Mutex() } }
        return lock.withLock {
            withContext(Dispatchers.IO) {
                val bubbles: List<Bubble> = if (cache.exists()) {
                    gson.fromJson(cache.readText(), object : TypeToken<List<Bubble>>() {}.type)
                } else {
                    val raw = recognize(book, page)
                    cache.writeText(gson.toJson(raw))
                    raw
                }
                val ordered = order(bubbles, book.readingOrder)
                if (book.kind == BookKind.TEXT) {
                    // A photographed prose page: blocks become paragraphs, then normal sentence chunks.
                    val text = ordered.joinToString("\n\n") { it.text }
                    Chunker.chunk(text).mapIndexed { i, c -> c.copy(index = i, chapter = "Page ${page + 1}", page = page) }
                } else ordered.mapIndexed { i, b ->
                    Chunk(index = i, text = b.text, chapter = "Page ${page + 1}", page = page, box = b.box)
                }
            }
        }
    }

    fun invalidate(book: Book) {
        library.comicDir(book.id).listFiles { f -> f.name.endsWith(".json") }?.forEach { it.delete() }
    }

    private suspend fun recognize(book: Book, page: Int): List<Bubble> {
        val file = library.pageFile(book.id, page)
        if (!file.exists()) return emptyList()
        val bmp = BitmapFactory.decodeFile(file.absolutePath) ?: return emptyList()
        val image = InputImage.fromBitmap(bmp, 0)
        val result: Text = try {
            Recognizers.gate.withLock { Recognizers.forLanguage(book.language).process(image).await() }
        } catch (e: Exception) {
            com.tapread.AppLog.e("ocr page $page (${book.language})", e); throw e
        } finally {
            bmp.recycle()
        }
        com.tapread.AppLog.add("ocr page $page: ${result.textBlocks.size} blocks, ${result.text.length} chars (${bmp.width}x${bmp.height})")
        val cjk = book.language.substringBefore('-') in setOf("ja", "zh", "yue", "cmn", "nan")
        return result.textBlocks.mapNotNull { block ->
            val r = block.boundingBox ?: return@mapNotNull null
            val text = joinLines(block, cjk)
            if (text.count { it.isLetterOrDigit() } < 1) return@mapNotNull null
            Bubble(text, Box(r.left, r.top, r.right, r.bottom))
        }
    }

    /**
     * Joins the lines of a block. Vertical Japanese (tategaki) comes back as many
     * 1–2 character lines; those are re-ordered right-to-left, top-to-bottom.
     */
    private fun joinLines(block: Text.TextBlock, cjk: Boolean): String {
        val lines = block.lines
        val vertical = cjk && lines.size >= 3 && lines.count { it.text.length <= 2 } > lines.size * 0.7
        val ordered = if (vertical) {
            lines.sortedWith(compareByDescending<Text.Line> { it.boundingBox?.centerX() ?: 0 }.thenBy { it.boundingBox?.top ?: 0 })
        } else lines
        val sep = if (cjk) "" else " "
        return ordered.joinToString(sep) { it.text.trim() }
            .replace(Regex("(?<=\\p{L})-\\s+(?=\\p{Ll})"), "") // hyphenated line breaks
            .replace(Regex("\\s+"), " ").trim()
    }

    /**
     * Reading order: cluster blocks into horizontal bands (or a single column for
     * webtoons), then read each band left→right or right→left.
     */
    private fun order(bubbles: List<Bubble>, ro: ReadingOrder): List<Bubble> {
        if (bubbles.size <= 1) return bubbles
        if (ro == ReadingOrder.VERTICAL) return bubbles.sortedWith(compareBy({ it.box.centerY }, { it.box.centerX }))

        val medianH = bubbles.map { it.box.height }.sorted()[bubbles.size / 2].coerceAtLeast(1)
        val bands = ArrayList<MutableList<Bubble>>()
        var bandBottom = Int.MIN_VALUE
        for (b in bubbles.sortedBy { it.box.top }) {
            // Same band if this bubble's top starts before the current band ends (minus a little slack).
            if (bands.isNotEmpty() && b.box.top < bandBottom - medianH * 0.3) {
                bands.last().add(b)
                bandBottom = maxOf(bandBottom, b.box.bottom)
            } else {
                bands.add(mutableListOf(b))
                bandBottom = b.box.bottom
            }
        }
        val out = ArrayList<Bubble>(bubbles.size)
        for (band in bands) {
            out += if (ro == ReadingOrder.RTL) band.sortedWith(compareByDescending<Bubble> { it.box.centerX }.thenBy { it.box.top })
            else band.sortedWith(compareBy<Bubble> { it.box.centerX }.thenBy { it.box.top })
        }
        return out
    }
}
