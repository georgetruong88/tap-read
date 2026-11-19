package com.tapread.book

import com.tapread.model.Chunk

/**
 * Splits book text into speakable chunks (a sentence or a few) keeping chapter names.
 * CJK text is split on 。！？；and newlines; everything else on sentence punctuation.
 */
object Chunker {
    private const val TARGET = 260
    private const val HARD_MAX = 900

    fun chunk(text: String): List<Chunk> {
        val out = ArrayList<Chunk>()
        var chapter = ""
        val paragraphs = text.split(Regex("\\n\\s*\\n"))
        val cjk = Language.isCjk(text)
        val buf = StringBuilder()

        fun flush() {
            val t = buf.toString().trim()
            if (t.isNotEmpty()) out.add(Chunk(out.size, t, chapter))
            buf.setLength(0)
        }

        for (rawPara in paragraphs) {
            var para = rawPara.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
            if (para.isEmpty()) continue
            if (para.startsWith(TextExtractor.CHAPTER_MARK)) {
                flush()
                chapter = para.removePrefix(TextExtractor.CHAPTER_MARK).trim().take(80)
                if (chapter.isNotEmpty()) out.add(Chunk(out.size, chapter, chapter))
                continue
            }
            para = para.replace(TextExtractor.CHAPTER_MARK, "")
            for (sentence in sentences(para, cjk)) {
                if (buf.isNotEmpty() && buf.length + sentence.length > TARGET) flush()
                if (sentence.length > HARD_MAX) {
                    flush()
                    sentence.chunked(HARD_MAX).forEach { out.add(Chunk(out.size, it, chapter)) }
                } else {
                    if (buf.isNotEmpty()) buf.append(if (cjk) "" else " ")
                    buf.append(sentence)
                }
            }
            flush() // paragraph boundary = pause
        }
        flush()
        return out
    }

    private val latinSplit = Regex("(?<=[.!?…][\"'”’)]?)\\s+(?=[\\p{Lu}\\p{N}\"“‘(\\[])")
    private val cjkSplit = Regex("(?<=[。！？；!?…」』】）])")

    private fun sentences(p: String, cjk: Boolean): List<String> =
        (if (cjk) p.split(cjkSplit) else p.split(latinSplit))
            .map { it.trim() }.filter { it.isNotEmpty() }
}

/** Cheap script-based language guess; good enough to pick a default voice. */
object Language {
    private val vietMarks = Regex("[ăâđêôơưĂÂĐÊÔƠƯạảãàáâậầấẩẫăắằẳẵặẹẻẽéèêếềểễệỉĩíìịọỏõóòôốồổỗộơớờởỡợụủũúùưứừửữựỳỷỹýỵ]")

    fun isCjk(text: String): Boolean {
        val sample = text.take(4000)
        val cjk = sample.count { isHan(it) || isKana(it) || isHangul(it) }
        return cjk > sample.length / 6
    }

    fun isHan(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HAN
    fun isKana(c: Char) = Character.UnicodeScript.of(c.code).let {
        it == Character.UnicodeScript.HIRAGANA || it == Character.UnicodeScript.KATAKANA
    }
    fun isHangul(c: Char) = Character.UnicodeScript.of(c.code) == Character.UnicodeScript.HANGUL

    fun detect(text: String): String {
        val s = text.take(6000)
        val han = s.count(::isHan)
        val kana = s.count(::isKana)
        val hangul = s.count(::isHangul)
        val letters = s.count { it.isLetter() }.coerceAtLeast(1)
        return when {
            hangul > letters / 4 -> "ko"
            kana > letters / 10 -> "ja"
            han > letters / 4 -> if (s.contains(Regex("[嘅咗喺唔啲嗰佢哋咁]"))) "yue" else "zh"
            vietMarks.findAll(s).count() > letters / 40 -> "vi"
            else -> "en"
        }
    }
}
