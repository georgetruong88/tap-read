package com.tapread.comic

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.github.junrar.Archive
import com.tapread.book.TextExtractor
import com.tapread.data.LibraryStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Copies comic pages into the app's storage as normalised JPEGs.
 * Accepts CBZ/ZIP, CBR/RAR, PDF, or a set of image files.
 */
class ComicImporter(private val context: Context, private val library: LibraryStore) {

    companion object {
        const val MAX_SIDE = 2200
        private val imageExt = setOf("jpg", "jpeg", "png", "webp", "gif", "bmp")
        fun isImageName(n: String) = n.substringAfterLast('.', "").lowercase() in imageExt && !n.startsWith("__MACOSX")
    }

    /** Returns the number of pages written for book [id]. */
    suspend fun import(id: String, uris: List<Uri>, onStatus: (String) -> Unit = {}): Int = withContext(Dispatchers.IO) {
        val dir = library.comicDir(id)
        dir.listFiles()?.forEach { it.delete() }
        var page = 0
        if (uris.size == 1) {
            val uri = uris[0]
            val name = TextExtractor.queryName(context, uri).lowercase()
            val mime = context.contentResolver.getType(uri) ?: ""
            when {
                name.endsWith(".cbz") || name.endsWith(".zip") || mime == "application/zip" || mime == "application/vnd.comicbook+zip" ->
                    return@withContext importZip(id, uri, onStatus)
                name.endsWith(".cbr") || name.endsWith(".rar") || mime == "application/vnd.comicbook-rar" || mime == "application/x-rar-compressed" ->
                    return@withContext importRar(id, uri, onStatus)
                name.endsWith(".pdf") || mime == "application/pdf" ->
                    return@withContext importPdf(id, uri, onStatus)
            }
        }
        val named = uris.map { it to TextExtractor.queryName(context, it) }.sortedWith(compareBy(naturalOrder()) { it.second })
        for ((uri, _) in named) {
            onStatus("Importing page ${page + 1}/${named.size}…")
            context.contentResolver.openInputStream(uri)?.use { input ->
                if (savePage(id, page, input)) page++
            }
        }
        page
    }

    /** Appends a photographed page (camera mode) and returns its index. */
    suspend fun appendPage(id: String, bitmap: Bitmap): Int = withContext(Dispatchers.IO) {
        val existing = library.comicDir(id).listFiles { f -> f.name.endsWith(".jpg") }?.size ?: 0
        writeBitmap(library.pageFile(id, existing), bitmap)
        existing
    }

    private fun importZip(id: String, uri: Uri, onStatus: (String) -> Unit): Int {
        // Zip entries are not guaranteed to be in page order, so stage them by name first.
        val stage = File(context.cacheDir, "cbz-$id").apply { deleteRecursively(); mkdirs() }
        context.contentResolver.openInputStream(uri)!!.use { raw ->
            ZipInputStream(raw).use { zip ->
                var e = zip.nextEntry
                while (e != null) {
                    if (!e.isDirectory && isImageName(e.name)) {
                        File(stage, e.name.replace('/', '_')).outputStream().use { zip.copyTo(it) }
                    }
                    e = zip.nextEntry
                }
            }
        }
        return importStaged(id, stage, onStatus)
    }

    private fun importRar(id: String, uri: Uri, onStatus: (String) -> Unit): Int {
        val stage = File(context.cacheDir, "cbr-$id").apply { deleteRecursively(); mkdirs() }
        val tmp = File(context.cacheDir, "cbr-$id.rar")
        context.contentResolver.openInputStream(uri)!!.use { input -> tmp.outputStream().use { input.copyTo(it) } }
        Archive(tmp).use { archive ->
            for (h in archive.fileHeaders) {
                val name = h.fileName
                if (!h.isDirectory && isImageName(name)) {
                    File(stage, name.replace('\\', '_').replace('/', '_')).outputStream().use { archive.extractFile(h, it) }
                }
            }
        }
        tmp.delete()
        return importStaged(id, stage, onStatus)
    }

    private fun importStaged(id: String, stage: File, onStatus: (String) -> Unit): Int {
        val files = stage.listFiles()?.sortedWith(compareBy(naturalOrder()) { it.name }) ?: emptyList()
        var page = 0
        for (f in files) {
            onStatus("Importing page ${page + 1}/${files.size}…")
            f.inputStream().use { if (savePage(id, page, it)) page++ }
        }
        stage.deleteRecursively()
        return page
    }

    private fun importPdf(id: String, uri: Uri, onStatus: (String) -> Unit): Int {
        val pfd: ParcelFileDescriptor = context.contentResolver.openFileDescriptor(uri, "r") ?: return 0
        pfd.use {
            PdfRenderer(it).use { renderer ->
                for (i in 0 until renderer.pageCount) {
                    onStatus("Rendering page ${i + 1}/${renderer.pageCount}…")
                    renderer.openPage(i).use { p ->
                        val scale = (MAX_SIDE.toFloat() / maxOf(p.width, p.height)).coerceAtMost(3f)
                        val bmp = Bitmap.createBitmap((p.width * scale).toInt(), (p.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                        Canvas(bmp).drawColor(Color.WHITE)
                        p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        writeBitmap(library.pageFile(id, i), bmp)
                        bmp.recycle()
                    }
                }
                return renderer.pageCount
            }
        }
    }

    private fun savePage(id: String, page: Int, input: InputStream): Boolean {
        val bytes = input.readBytes()
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0) return false
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_SIDE * 1.5) sample *= 2
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return false
        writeBitmap(library.pageFile(id, page), bmp)
        bmp.recycle()
        return true
    }

    private fun writeBitmap(file: File, src: Bitmap) {
        val longest = maxOf(src.width, src.height)
        val bmp = if (longest > MAX_SIDE) {
            val s = MAX_SIDE.toFloat() / longest
            Bitmap.createScaledBitmap(src, (src.width * s).toInt(), (src.height * s).toInt(), true)
        } else src
        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 88, it) }
        if (bmp !== src) bmp.recycle()
    }

    /** Natural sort so page_2 comes before page_10. */
    private fun naturalOrder(): Comparator<String> = Comparator { a, b ->
        val ra = Regex("\\d+|\\D+").findAll(a.lowercase()).map { it.value }.toList()
        val rb = Regex("\\d+|\\D+").findAll(b.lowercase()).map { it.value }.toList()
        for (i in 0 until minOf(ra.size, rb.size)) {
            val x = ra[i]; val y = rb[i]
            val c = if (x[0].isDigit() && y[0].isDigit()) x.toBigInteger().compareTo(y.toBigInteger()) else x.compareTo(y)
            if (c != 0) return@Comparator c
        }
        ra.size - rb.size
    }
}
