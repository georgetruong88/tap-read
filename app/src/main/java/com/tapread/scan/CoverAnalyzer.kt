package com.tapread.scan

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognizer
import com.tapread.book.Language
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

data class CoverScan(
    val isbn: String?,
    /** Best guesses for the title, biggest text first. */
    val titleCandidates: List<String>,
    val allLines: List<String>,
    val language: String,
)

/**
 * Reads a photo of a book cover: ISBN barcode (back cover) plus the largest text
 * lines (front cover) in Latin, Chinese, Japanese, Korean or Devanagari script.
 */
class CoverAnalyzer {
    private data class Line(val text: String, val height: Int, val top: Int)

    /** Last recognition error (e.g. model still downloading) for the UI to show. */
    @Volatile var lastError: String? = null
        private set

    private suspend fun run(r: TextRecognizer, image: InputImage, name: String): Text? =
        try { r.process(image).await() } catch (e: Exception) {
            lastError = e.message; com.tapread.AppLog.e("ocr $name", e); null
        }

    /**
     * Engines run one after another under a global lock: the phone kills the process
     * when five of them run at once on every camera frame.
     */
    suspend fun analyze(bitmap: Bitmap): CoverScan = Recognizers.gate.withLock {
        lastError = null
        val image = InputImage.fromBitmap(bitmap, 0)
        val codes = runCatching { Recognizers.barcodes.process(image).await() }.getOrDefault(emptyList())
        val isbn = codes.mapNotNull { it.rawValue }
            .firstOrNull { it.length == 13 && (it.startsWith("978") || it.startsWith("979")) }
            ?: codes.mapNotNull { it.rawValue }.firstOrNull { it.length == 10 }

        // Latin first (also catches Vietnamese); CJK engines only if Latin found little.
        val latLines = lines(run(Recognizers.latin, image, "latin"))
        val latinChars0 = latLines.sumOf { l -> l.text.count { it.isLetter() } }
        val needCjk = latinChars0 < 12 || latLines.any { l -> l.text.any { Language.isHan(it) || Language.isKana(it) || Language.isHangul(it) } }
        val zhLines = if (needCjk) lines(run(Recognizers.chinese, image, "chinese")) else emptyList()
        val jaLines = if (needCjk) lines(run(Recognizers.japanese, image, "japanese")) else emptyList()
        val koLines = if (needCjk) lines(run(Recognizers.korean, image, "korean")) else emptyList()
        val hiLines = emptyList<Line>()

        val kana = jaLines.sumOf { l -> l.text.count(Language::isKana) }
        val hangul = koLines.sumOf { l -> l.text.count(Language::isHangul) }
        val han = zhLines.sumOf { l -> l.text.count(Language::isHan) }
        val deva = hiLines.sumOf { l -> l.text.count { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.DEVANAGARI } }
        val latinChars = latLines.sumOf { l -> l.text.count { it.isLetter() } }

        val (chosen, lang) = when {
            kana >= 2 && kana * 3 >= han -> jaLines to "ja"
            hangul >= 2 -> koLines to "ko"
            han >= 2 -> zhLines to "zh"
            deva >= 3 && deva > latinChars -> hiLines to "hi"
            else -> latLines to Language.detect(latLines.joinToString(" ") { it.text })
        }

        val usable = chosen.filter { it.text.length >= 2 && !it.text.all { c -> c.isDigit() || !c.isLetterOrDigit() } }
        val byHeight = usable.sortedByDescending { it.height }
        val candidates = LinkedHashSet<String>()
        // Multi-line titles: join the two tallest lines if they are stacked and similar size.
        if (byHeight.size >= 2) {
            val a = byHeight[0]; val b = byHeight[1]
            if (b.height >= a.height * 0.7 && kotlin.math.abs(a.top - b.top) < a.height * 4) {
                val ordered = listOf(a, b).sortedBy { it.top }
                candidates.add(ordered.joinToString(" ") { it.text })
            }
        }
        byHeight.take(4).forEach { candidates.add(it.text) }

        CoverScan(
            isbn = isbn,
            titleCandidates = candidates.map { clean(it) }.filter { it.isNotBlank() },
            allLines = chosen.map { it.text },
            language = lang,
        ).also { com.tapread.AppLog.add("cover scan: isbn=${it.isbn} lang=${it.language} titles=${it.titleCandidates.take(2)}") }
    }

    private fun lines(t: Text?): List<Line> =
        t?.textBlocks?.flatMap { b -> b.lines.map { l -> Line(l.text.trim(), l.boundingBox?.height() ?: 0, l.boundingBox?.top ?: 0) } }
            ?: emptyList()

    private fun clean(s: String) = s.replace(Regex("[|_*#~`]+"), " ").replace(Regex("\\s+"), " ").trim()

    fun close() {}
}
