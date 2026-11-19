package com.tapread

import com.tapread.book.Chunker
import com.tapread.book.Language
import com.tapread.book.TextExtractor
import com.tapread.data.BookRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LogicTest {
    @Test fun detectsLanguages() {
        assertEquals("vi", Language.detect("Hôm nay trời nắng đẹp, tôi ngồi đọc sách bên hiên nhà. Chương một."))
        assertEquals("zh", Language.detect("话说天下大势，分久必合，合久必分。周末七国分争，并入于秦。"))
        assertEquals("yue", Language.detect("今日天氣好好，我坐喺度睇書。佢哋唔知道。"))
        assertEquals("ja", Language.detect("吾輩は猫である。名前はまだ無い。どこで生れたかとんと見当がつかぬ。"))
        assertEquals("ko", Language.detect("오늘은 날씨가 좋아서 책을 읽기에 딱 좋은 날입니다."))
        assertEquals("en", Language.detect("It was a bright cold day in April, and the clocks were striking thirteen."))
    }

    @Test fun chunksLatinProseWithChapters() {
        val text = "${TextExtractor.CHAPTER_MARK}Chapter One\n\nIt was a bright cold day. The clocks were striking thirteen! Winston slipped quickly through the glass doors.\n\nA new paragraph here."
        val c = Chunker.chunk(text)
        assertEquals("Chapter One", c[0].text)
        assertTrue(c.all { it.chapter == "Chapter One" })
        assertTrue(c[1].text.startsWith("It was a bright cold day."))
        assertEquals("A new paragraph here.", c.last().text)
    }

    @Test fun chunksCjkOnFullStops() {
        val text = "话说天下大势，分久必合，合久必分。周末七国分争，并入于秦。及秦灭之后，楚、汉分争，又并入于汉。".repeat(6)
        val c = Chunker.chunk(text)
        assertTrue(c.size >= 2)
        assertTrue(c.all { it.text.length <= 300 })
        assertTrue(c.first().text.endsWith("。"))
    }

    @Test fun stripsGutenbergBoilerplate() {
        val t = "junk header\n*** START OF THE PROJECT GUTENBERG EBOOK 1342 ***\nThe real text.\n*** END OF THE PROJECT GUTENBERG EBOOK 1342 ***\nlicence"
        assertEquals("The real text.", TextExtractor.stripGutenberg(t))
    }

    @Test fun titleSimilarityToleratesOcrAndDiacritics() {
        assertTrue(BookRepository.similarity("Số Đỏ", "SO DO") >= 0.5)
        assertTrue(BookRepository.similarity("Pride and Prejudice", "PRIDE AND PREJUDICE Jane Austen") >= 0.5)
        assertTrue(BookRepository.similarity("三国演义", "三国演义 罗贯中") >= 0.5)
        assertTrue(BookRepository.similarity("Dracula", "Frankenstein") < 0.5)
    }
}
