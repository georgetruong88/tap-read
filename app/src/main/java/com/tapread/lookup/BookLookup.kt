package com.tapread.lookup

import com.google.gson.Gson
import com.google.gson.JsonObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class BookMeta(
    val title: String,
    val author: String = "",
    val isbn: String? = null,
    val language: String = "en",
    val coverUrl: String? = null,
    /** Direct URL to the full text when the book is public domain (Project Gutenberg). */
    val textUrl: String? = null,
    val source: String,
)

/**
 * Identifies a scanned cover and finds a free full text if one exists.
 * Open Library / Google Books give metadata; Gutendex (Project Gutenberg) gives the text.
 */
class BookLookup {
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    private val gson = Gson()

    suspend fun byIsbn(isbn: String): BookMeta? = withContext(Dispatchers.IO) {
        openLibraryIsbn(isbn) ?: googleBooks("isbn:$isbn").firstOrNull()
    }

    suspend fun gutenberg(query: String, language: String? = null): List<BookMeta> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val langParam = language?.let { "&languages=${it.substringBefore('-')}" } ?: ""
        val json = getJson("https://gutendex.com/books?search=$q$langParam") ?: return@withContext emptyList()
        json.getAsJsonArray("results")?.mapNotNull { el ->
            val o = el.asJsonObject
            val formats = o.getAsJsonObject("formats") ?: return@mapNotNull null
            val textUrl = formats.entrySet()
                .firstOrNull { it.key.startsWith("text/plain") && !it.value.asString.endsWith(".zip") }?.value?.asString
                ?: formats.entrySet().firstOrNull { it.key.startsWith("text/html") && !it.value.asString.endsWith(".zip") }?.value?.asString
                ?: return@mapNotNull null
            BookMeta(
                title = o.get("title").asString,
                author = o.getAsJsonArray("authors")?.firstOrNull()?.asJsonObject?.get("name")?.asString ?: "",
                language = o.getAsJsonArray("languages")?.firstOrNull()?.asString ?: "en",
                coverUrl = formats.get("image/jpeg")?.asString,
                textUrl = textUrl,
                source = "Project Gutenberg #${o.get("id").asInt}",
            )
        } ?: emptyList()
    }

    /**
     * Internet Archive: millions of scanned + OCR'd books, including Vietnamese and
     * Chinese titles Gutenberg lacks. Full text comes from the item's DjVu text file.
     */
    suspend fun internetArchive(query: String, language: String? = null): List<BookMeta> = withContext(Dispatchers.IO) {
        val iaLang = when (language?.substringBefore('-')) {
            "vi" -> "vie"; "zh", "yue" -> "chi"; "ja" -> "jpn"; "ko" -> "kor"; "en" -> "eng"; else -> null
        }
        val q = "title:(${query.replace("\"", "")}) AND mediatype:texts" + (iaLang?.let { " AND language:($it)" } ?: "")
        val url = "https://archive.org/advancedsearch.php?q=${URLEncoder.encode(q, "UTF-8")}&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=language&rows=6&output=json"
        val json = getJson(url) ?: return@withContext emptyList()
        val docs = json.getAsJsonObject("response")?.getAsJsonArray("docs") ?: return@withContext emptyList()
        docs.mapNotNull { el ->
            val d = el.asJsonObject
            val id = d.get("identifier")?.asString ?: return@mapNotNull null
            val title = d.get("title")?.let { if (it.isJsonArray) it.asJsonArray.firstOrNull()?.asString else it.asString } ?: return@mapNotNull null
            val creator = d.get("creator")?.let { if (it.isJsonArray) it.asJsonArray.firstOrNull()?.asString else it.asString } ?: ""
            val lang = d.get("language")?.let { if (it.isJsonArray) it.asJsonArray.firstOrNull()?.asString else it.asString } ?: ""
            // Only items that actually have OCR text.
            val files = getJson("https://archive.org/metadata/$id/files")?.getAsJsonArray("result") ?: return@mapNotNull null
            val txt = files.map { it.asJsonObject }.firstOrNull { it.get("format")?.asString == "DjVuTXT" }?.get("name")?.asString
                ?: return@mapNotNull null
            BookMeta(
                title = title, author = creator,
                language = when (lang.lowercase().take(3)) { "vie" -> "vi"; "chi", "zho" -> "zh"; "jpn" -> "ja"; "kor" -> "ko"; else -> "en" },
                coverUrl = "https://archive.org/services/img/$id",
                textUrl = "https://archive.org/download/$id/${URLEncoder.encode(txt, "UTF-8").replace("+", "%20")}",
                source = "Internet Archive · $id",
            )
        }
    }

    suspend fun googleBooks(query: String): List<BookMeta> = withContext(Dispatchers.IO) {
        val q = URLEncoder.encode(query, "UTF-8")
        val json = getJson("https://www.googleapis.com/books/v1/volumes?q=$q&maxResults=5") ?: return@withContext emptyList()
        json.getAsJsonArray("items")?.mapNotNull { el ->
            val v = el.asJsonObject.getAsJsonObject("volumeInfo") ?: return@mapNotNull null
            val isbn = v.getAsJsonArray("industryIdentifiers")
                ?.map { it.asJsonObject }
                ?.firstOrNull { it.get("type")?.asString == "ISBN_13" }?.get("identifier")?.asString
            BookMeta(
                title = v.get("title")?.asString ?: return@mapNotNull null,
                author = v.getAsJsonArray("authors")?.firstOrNull()?.asString ?: "",
                isbn = isbn,
                language = v.get("language")?.asString ?: "en",
                coverUrl = v.getAsJsonObject("imageLinks")?.get("thumbnail")?.asString?.replace("http://", "https://"),
                source = "Google Books",
            )
        } ?: emptyList()
    }

    suspend fun download(url: String): String = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(url).header("User-Agent", "TapRead/1.0").build()).execute().use { r ->
            if (!r.isSuccessful) error("HTTP ${r.code} downloading text")
            r.body?.string() ?: error("Empty response")
        }
    }

    private fun openLibraryIsbn(isbn: String): BookMeta? {
        val json = getJson("https://openlibrary.org/api/books?bibkeys=ISBN:$isbn&format=json&jscmd=data") ?: return null
        val o = json.getAsJsonObject("ISBN:$isbn") ?: return null
        return BookMeta(
            title = o.get("title")?.asString ?: return null,
            author = o.getAsJsonArray("authors")?.firstOrNull()?.asJsonObject?.get("name")?.asString ?: "",
            isbn = isbn,
            coverUrl = o.getAsJsonObject("cover")?.get("medium")?.asString,
            source = "Open Library",
        )
    }

    private fun getJson(url: String): JsonObject? = try {
        http.newCall(Request.Builder().url(url).header("User-Agent", "TapRead/1.0").build()).execute().use { r ->
            if (!r.isSuccessful) null else gson.fromJson(r.body?.string(), JsonObject::class.java)
        }
    } catch (e: Exception) {
        null
    }
}
