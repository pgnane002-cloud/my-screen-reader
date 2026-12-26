package com.example.grantha

import android.content.Context
import com.example.data.model.GranthaBookContent
import com.example.data.model.GranthaBookMeta
import com.example.data.model.GranthaSettings
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Offline persistent storage for downloaded Grantha Library books, bookmarks,
 * reading positions, and separate book speech settings.
 */
class GranthaRepository(context: Context) {

    private val appContext = context.applicationContext
    private val baseDir = File(appContext.filesDir, "grantha_library").apply { mkdirs() }
    private val booksDir = File(baseDir, "books").apply { mkdirs() }
    private val indexFile = File(baseDir, "index.json")
    private val settingsFile = File(baseDir, "settings.json")

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val metaListType = Types.newParameterizedType(List::class.java, GranthaBookMeta::class.java)
    private val metaListAdapter = moshi.adapter<List<GranthaBookMeta>>(metaListType)
    private val contentAdapter = moshi.adapter(GranthaBookContent::class.java)
    private val settingsAdapter = moshi.adapter(GranthaSettings::class.java)

    private val _books = MutableStateFlow<List<GranthaBookMeta>>(emptyList())
    val books: StateFlow<List<GranthaBookMeta>> = _books.asStateFlow()

    private val _settings = MutableStateFlow(GranthaSettings())
    val settings: StateFlow<GranthaSettings> = _settings.asStateFlow()

    suspend fun loadAll() = withContext(Dispatchers.IO) {
        val loadedBooks = if (indexFile.exists()) {
            runCatching { metaListAdapter.fromJson(indexFile.readText()) }.getOrNull().orEmpty()
        } else {
            emptyList()
        }
        _books.value = loadedBooks.sortedByDescending { it.downloadedAtMs }

        val loadedSettings = if (settingsFile.exists()) {
            runCatching { settingsAdapter.fromJson(settingsFile.readText()) }.getOrNull() ?: GranthaSettings()
        } else {
            GranthaSettings()
        }
        _settings.value = loadedSettings
    }

    suspend fun saveBook(content: GranthaBookContent): GranthaBookMeta = withContext(Dispatchers.IO) {
        val existing = _books.value.firstOrNull { it.id == content.meta.id }
        val mergedMeta = if (existing != null) {
            content.meta.copy(
                lastShlokaIndex = existing.lastShlokaIndex.coerceIn(0, (content.shlokas.size - 1).coerceAtLeast(0)),
                bookmarks = existing.bookmarks.filter { it in content.shlokas.indices },
                downloadedAtMs = System.currentTimeMillis()
            )
        } else {
            content.meta
        }
        val toWrite = content.copy(meta = mergedMeta)
        File(booksDir, "${mergedMeta.id}.json").writeText(contentAdapter.toJson(toWrite))

        val updatedList = (_books.value.filterNot { it.id == mergedMeta.id } + mergedMeta)
            .sortedByDescending { it.downloadedAtMs }
        persistIndex(updatedList)
        mergedMeta
    }

    suspend fun loadBookContent(bookId: String): GranthaBookContent? = withContext(Dispatchers.IO) {
        val file = File(booksDir, "$bookId.json")
        if (!file.exists()) return@withContext null
        runCatching { contentAdapter.fromJson(file.readText()) }.getOrNull()
    }

    suspend fun deleteBook(bookId: String) = withContext(Dispatchers.IO) {
        File(booksDir, "$bookId.json").delete()
        val updated = _books.value.filterNot { it.id == bookId }
        persistIndex(updated)
    }

    suspend fun updateLastShloka(bookId: String, shlokaIndex: Int) = withContext(Dispatchers.IO) {
        val updated = _books.value.map { meta ->
            if (meta.id == bookId) meta.copy(lastShlokaIndex = shlokaIndex.coerceAtLeast(0)) else meta
        }
        if (updated != _books.value) {
            persistIndex(updated)
        }
    }

    suspend fun toggleBookmark(bookId: String, shlokaIndex: Int): List<Int> = withContext(Dispatchers.IO) {
        var result: List<Int> = emptyList()
        val updated = _books.value.map { meta ->
            if (meta.id == bookId) {
                val next = if (shlokaIndex in meta.bookmarks) {
                    meta.bookmarks - shlokaIndex
                } else {
                    (meta.bookmarks + shlokaIndex).sorted()
                }
                result = next
                meta.copy(bookmarks = next)
            } else {
                meta
            }
        }
        persistIndex(updated)
        result
    }

    suspend fun saveSettings(newSettings: GranthaSettings) = withContext(Dispatchers.IO) {
        settingsFile.writeText(settingsAdapter.toJson(newSettings))
        _settings.value = newSettings
    }

    private fun persistIndex(list: List<GranthaBookMeta>) {
        indexFile.writeText(metaListAdapter.toJson(list))
        _books.value = list
    }
}
