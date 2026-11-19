package com.tapread.book

import android.content.Context
import android.net.Uri
import android.text.Html
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile

/**
 * Turns an ebook file into plain text with chapter markers ("\n\n# Title\n\n").
 * Supports EPUB (zip + OPF spine), PDF (pdfbox), TXT and HTML.
 */
object TextExtractor {

    const val CHAPTER_MARK = "␞" // record separator; never appears in real prose

    fun extract(context: Context, uri: Uri): String {
        val resolver = context.contentResolver
        val name = queryName(context, uri).lowercase()
        val mime = resolver.getType(uri) ?: ""
        val tmp = File(context.cacheDir, "import-${System.nanoTime()}")
        try {
            resolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            return when {
                name.endsWith(".epub") || mime == "application/epub+zip" -> epub(tmp)
                name.endsWith(".pdf") || mime == "application/pdf" -> pdf(context, tmp)
                name.endsWith(".html") || name.endsWith(".htm") || mime == "text/html" -> html(tmp.readText())
                else -> plain(tmp.inputStream())
            }
        } finally {
            tmp.delete()
        }
    }

    fun queryName(context: Context, uri: Uri): String {
        if (uri.scheme == "file") return uri.lastPathSegment ?: ""
        context.contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { c -> if (c.moveToFirst()) return c.getString(0) ?: "" }
        return uri.lastPathSegment ?: ""
    }

    fun plain(input: InputStream): String {
        val bytes = input.readBytes()
        val text = decode(bytes)
        return stripGutenberg(text)
    }

    /** Handles UTF-8 with/without BOM, UTF-16 BOMs, and falls back to GBK/Shift-JIS/Big5 for legacy CJK files. */
    private fun decode(b: ByteArray): String {
        if (b.size >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte())
            return String(b, 3, b.size - 3, Charsets.UTF_8)
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0xFE.toByte()) return String(b, Charsets.UTF_16LE)
        if (b.size >= 2 && b[0] == 0xFE.toByte() && b[1] == 0xFF.toByte()) return String(b, Charsets.UTF_16BE)
        val utf8 = String(b, Charsets.UTF_8)
        if (!utf8.contains('�')) return utf8
        for (cs in listOf("GBK", "Big5", "Shift_JIS", "EUC-KR", "windows-1258")) {
            runCatching { java.nio.charset.Charset.forName(cs) }.getOrNull()?.let { charset ->
                val s = String(b, charset)
                if (!s.contains('�')) return s
            }
        }
        return utf8
    }

    /** Project Gutenberg wraps every text in a licence header/footer; drop them. */
    fun stripGutenberg(text: String): String {
        var t = text
        val start = Regex("\\*\\*\\* ?START OF (THE|THIS) PROJECT GUTENBERG EBOOK.*?\\*\\*\\*", RegexOption.IGNORE_CASE).find(t)
        if (start != null) t = t.substring(start.range.last + 1)
        val end = Regex("\\*\\*\\* ?END OF (THE|THIS) PROJECT GUTENBERG EBOOK", RegexOption.IGNORE_CASE).find(t)
        if (end != null) t = t.substring(0, end.range.first)
        return t.trim()
    }

    fun html(html: String): String {
        var h = html
        h = h.replace(Regex("(?is)<(script|style|head)[^>]*>.*?</\\1>"), " ")
        h = h.replace(Regex("(?i)<h[1-3][^>]*>(.*?)</h[1-3]>")) { "\n\n$CHAPTER_MARK${it.groupValues[1]}\n\n" }
        h = h.replace(Regex("(?i)<(br|/p|/div|/li|/tr|/h[4-6]|/blockquote)\\s*/?>"), "\n")
        h = h.replace(Regex("(?i)<p[^>]*>"), "\n")
        val text = Html.fromHtml(h.replace(Regex("<[^>]+>"), " "), Html.FROM_HTML_MODE_LEGACY).toString()
        return text.replace(Regex("[ \\t\\u00A0]+"), " ").replace(Regex("\\n{3,}"), "\n\n").trim()
    }

    fun epub(file: File): String {
        val sb = StringBuilder()
        ZipFile(file).use { zip ->
            val container = zip.getEntry("META-INF/container.xml") ?: error("Not an EPUB (no container.xml)")
            val opfPath = zip.getInputStream(container).use { firstAttr(it, "rootfile", "full-path") }
                ?: error("EPUB container has no rootfile")
            val opfDir = opfPath.substringBeforeLast('/', "")
            val manifest = HashMap<String, String>()
            val spine = ArrayList<String>()
            zip.getInputStream(zip.getEntry(opfPath)).use { input ->
                val p = newParser(input)
                while (p.eventType != XmlPullParser.END_DOCUMENT) {
                    if (p.eventType == XmlPullParser.START_TAG) {
                        when (p.name) {
                            "item" -> {
                                val id = p.getAttributeValue(null, "id")
                                val href = p.getAttributeValue(null, "href")
                                if (id != null && href != null) manifest[id] = href
                            }
                            "itemref" -> p.getAttributeValue(null, "idref")?.let(spine::add)
                        }
                    }
                    p.next()
                }
            }
            for (idref in spine) {
                val href = manifest[idref] ?: continue
                val path = if (opfDir.isEmpty()) href else "$opfDir/$href"
                val entry = zip.getEntry(Uri.decode(path)) ?: zip.getEntry(path) ?: continue
                val raw = zip.getInputStream(entry).use { it.readBytes() }
                val text = html(String(raw, Charsets.UTF_8))
                if (text.isNotBlank()) {
                    if (!text.contains(CHAPTER_MARK)) sb.append("\n\n").append(CHAPTER_MARK).append("Section ${spine.indexOf(idref) + 1}\n\n")
                    sb.append(text).append("\n\n")
                }
            }
        }
        return sb.toString().trim()
    }

    fun pdf(context: Context, file: File): String {
        PDFBoxResourceLoader.init(context.applicationContext)
        PDDocument.load(file).use { doc ->
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            val sb = StringBuilder()
            val n = doc.numberOfPages
            // Extract in blocks of pages so very long PDFs get natural chapter-ish markers.
            var page = 1
            while (page <= n) {
                val end = minOf(page + 19, n)
                stripper.startPage = page
                stripper.endPage = end
                val t = stripper.getText(doc)
                if (t.isNotBlank()) {
                    sb.append("\n\n").append(CHAPTER_MARK).append("Pages $page–$end\n\n")
                    sb.append(t.replace(Regex("-\\n(?=[a-z])"), "")) // rejoin hyphenated words
                }
                page = end + 1
            }
            return sb.toString().trim()
        }
    }

    private fun newParser(input: InputStream): XmlPullParser =
        XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }.newPullParser().apply {
            setInput(input, null)
        }

    private fun firstAttr(input: InputStream, tag: String, attr: String): String? {
        val p = newParser(input)
        while (p.eventType != XmlPullParser.END_DOCUMENT) {
            if (p.eventType == XmlPullParser.START_TAG && p.name == tag) return p.getAttributeValue(null, attr)
            p.next()
        }
        return null
    }
}
