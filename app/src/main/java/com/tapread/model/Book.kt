package com.tapread.model

enum class SourceType { FILE, GUTENBERG, TEXT, COMIC, CAMERA_PAGES }

enum class BookKind(val label: String) { TEXT("Book"), COMIC("Comic") }

/** Panel/bubble reading order for comics. */
enum class ReadingOrder(val label: String, val hint: String) {
    LTR("Left → right", "Western comics, Vietnamese comics, manhua, most graphic novels"),
    RTL("Right → left", "Manga and Japanese-orientation translations"),
    VERTICAL("Top → bottom", "Webtoon / manhwa vertical strips"),
}

/**
 * One book in the library. Text is cached at [LibraryStore.textFile] once it has been
 * parsed/downloaded so re-reads never touch the original file or network again.
 * Comics keep their pages under LibraryStore.comicDir(id) and are OCR'd page by page.
 */
data class Book(
    val id: String,
    val title: String,
    val author: String = "",
    val isbn: String? = null,
    /** BCP-47 language of the text, e.g. "en", "vi", "zh", "yue", "ja", "ko". */
    val language: String = "en",
    val kind: BookKind = BookKind.TEXT,
    val sourceType: SourceType = SourceType.FILE,
    /** content:// uri for FILE, download url for GUTENBERG/IA, null for TEXT/COMIC/CAMERA_PAGES. */
    val sourceUri: String? = null,
    val coverUrl: String? = null,
    /** Hex UID of the NFC sticker on the physical cover, if one has been linked. */
    val nfcTagId: String? = null,
    /** Voice profile id override; null = default profile for [language]. */
    val voiceProfileId: String? = null,
    val readingOrder: ReadingOrder = ReadingOrder.LTR,
    val pageCount: Int = 0,
    val progressPage: Int = 0,
    val progressChunk: Int = 0,
    val totalChunks: Int = 0,
    val textReady: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
)

data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2
    val centerY get() = (top + bottom) / 2
}

/** A unit of speech: a sentence or two of prose, or one speech bubble of a comic. */
data class Chunk(
    val index: Int,
    val text: String,
    val chapter: String,
    val page: Int = 0,
    val box: Box? = null,
)

/** Position inside a book: page (always 0 for prose) + chunk index inside that page. */
data class Cursor(val page: Int = 0, val index: Int = 0)
