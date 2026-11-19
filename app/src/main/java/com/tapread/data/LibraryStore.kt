package com.tapread.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.tapread.model.Book
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.util.UUID

/**
 * Tiny JSON-file library. A handful of books does not justify a database, and keeping
 * this dependency-free keeps the build fast.
 */
class LibraryStore(context: Context) {
    private val gson = Gson()
    private val file = File(context.filesDir, "library.json")
    private val textDir = File(context.filesDir, "books").apply { mkdirs() }
    private val comicsDir = File(context.filesDir, "comics").apply { mkdirs() }
    private val lock = Any()

    private val _books = MutableStateFlow(load())
    val books: StateFlow<List<Book>> = _books

    fun get(id: String): Book? = _books.value.firstOrNull { it.id == id }

    fun byTag(tagId: String): Book? =
        _books.value.firstOrNull { it.nfcTagId.equals(tagId, ignoreCase = true) }

    fun byIsbn(isbn: String): Book? {
        val clean = isbn.filter { it.isDigit() || it == 'X' }
        return _books.value.firstOrNull { it.isbn?.filter { c -> c.isDigit() || c == 'X' } == clean }
    }

    fun upsert(book: Book) {
        synchronized(lock) {
            val list = _books.value.toMutableList()
            val i = list.indexOfFirst { it.id == book.id }
            if (i >= 0) list[i] = book else list.add(0, book)
            _books.value = list
            save(list)
        }
    }

    fun update(id: String, f: (Book) -> Book) {
        get(id)?.let { upsert(f(it)) }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val list = _books.value.filterNot { it.id == id }
            _books.value = list
            save(list)
        }
        textFile(id).delete()
        comicDir(id).deleteRecursively()
    }

    fun textFile(id: String): File = File(textDir, "$id.txt")

    fun comicDir(id: String): File = File(comicsDir, id).apply { mkdirs() }
    fun pageFile(id: String, page: Int): File = File(comicDir(id), "page_%04d.jpg".format(page))
    fun pageOcrFile(id: String, page: Int): File = File(comicDir(id), "page_%04d.json".format(page))

    fun newId(): String = UUID.randomUUID().toString().substring(0, 8)

    private fun load(): List<Book> = try {
        if (!file.exists()) emptyList()
        else gson.fromJson(file.readText(), object : TypeToken<List<Book>>() {}.type) ?: emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(list: List<Book>) {
        val tmp = File(file.parentFile, "library.json.tmp")
        tmp.writeText(gson.toJson(list))
        tmp.renameTo(file)
    }
}
