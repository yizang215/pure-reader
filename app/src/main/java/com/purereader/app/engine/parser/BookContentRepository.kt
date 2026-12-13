package com.purereader.app.engine.parser

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.ChapterEntity
import com.purereader.app.data.model.SearchMatch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.ZipFile

class BookContentRepository(
    private val context: Context,
    private val db: ReaderDatabase
) {
    private val booksDir = File(context.filesDir, "books")

    private val chapterCache = object : LruCache<String, String>(12) {}
    private val imageCache = object : LruCache<String, Bitmap>(16) {}

    fun getUtf8ContentFile(book: BookEntity): File {
        return when (book.format) {
            BookFormat.EPUB -> File(booksDir, "${book.id}.utf8.txt")
            else -> File(book.filePath)
        }
    }

    suspend fun loadChapterText(book: BookEntity, chapter: ChapterEntity): String =
        withContext(Dispatchers.IO) {
            val cacheKey = "${book.id}:${chapter.chapterIndex}:${chapter.startOffset}"
            chapterCache.get(cacheKey)?.let { return@withContext it }

            val file = getUtf8ContentFile(book)
            if (!file.exists()) return@withContext ""
            val len = (chapter.endOffset - chapter.startOffset).coerceAtLeast(0L).toInt()
            if (len == 0) return@withContext ""

            val bytes = ByteArray(len)
            RandomAccessFile(file, "r").use { raf ->
                raf.seek(chapter.startOffset)
                raf.readFully(bytes)
            }
            val text = String(bytes, Charsets.UTF_8)
            chapterCache.put(cacheKey, text)
            text
        }

    fun loadEpubImageSync(book: BookEntity, entryPath: String): Bitmap? {
        if (book.format != BookFormat.EPUB) return null
        val cacheKey = "${book.id}:$entryPath"
        imageCache.get(cacheKey)?.let { return it }

        val epubFile = File(book.filePath)
        if (!epubFile.exists()) return null
        return runCatching {
            ZipFile(epubFile).use { zip ->
                val bytes = EpubParser.readZipEntryBytes(zip, entryPath) ?: return null
                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                var sample = 1
                while (opts.outWidth / sample > 1200 || opts.outHeight / sample > 1800) {
                    sample *= 2
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
                if (bmp != null) imageCache.put(cacheKey, bmp)
                bmp
            }
        }.getOrNull()
    }

    suspend fun resplitTxtBook(book: BookEntity, ruleId: String): SplitResult =
        withContext(Dispatchers.IO) {
            val utf8File = getUtf8ContentFile(book)
            val rules = db.getChapterRules()
            val result = ChapterSplitter.splitUtf8File(book.id, utf8File, rules, ruleId)
            db.replaceChapters(book.id, result.chapters)
            db.updateBookSplitInfo(book.id, result.chapters.size, result.totalChars, result.usedRuleId)
            invalidateBookCache(book.id)
            result
        }

    suspend fun searchInBook(
        book: BookEntity,
        chapters: List<ChapterEntity>,
        query: String,
        maxResults: Int = 80
    ): List<SearchMatch> = withContext(Dispatchers.IO) {
        val needle = query.trim()
        if (needle.isEmpty()) return@withContext emptyList()
        val matches = mutableListOf<SearchMatch>()
        val file = getUtf8ContentFile(book)
        if (!file.exists()) return@withContext emptyList()

        RandomAccessFile(file, "r").use { raf ->
            for (ch in chapters) {
                val len = (ch.endOffset - ch.startOffset).coerceAtLeast(0L).toInt()
                if (len <= 0) continue
                val bytes = ByteArray(len)
                raf.seek(ch.startOffset)
                raf.readFully(bytes)
                val text = String(bytes, Charsets.UTF_8)

                var searchFrom = 0
                while (true) {
                    val idx = text.indexOf(needle, searchFrom, ignoreCase = true)
                    if (idx < 0) break
                    val startSnippet = (idx - 22).coerceAtLeast(0)
                    val endSnippet = (idx + needle.length + 34).coerceAtMost(text.length)
                    val rawSnippet = text.substring(startSnippet, endSnippet).replace('\n', ' ')
                    val prefix = if (startSnippet > 0) "…" else ""
                    val suffix = if (endSnippet < text.length) "…" else ""
                    val snippet = prefix + rawSnippet + suffix
                    val hlStart = prefix.length + (idx - startSnippet)
                    val hlEnd = hlStart + needle.length
                    matches.add(
                        SearchMatch(
                            chapterIndex = ch.chapterIndex,
                            chapterTitle = ch.title,
                            charOffset = idx,
                            snippet = snippet,
                            highlightStart = hlStart,
                            highlightEnd = hlEnd
                        )
                    )
                    if (matches.size >= maxResults) return@withContext matches
                    searchFrom = idx + needle.length
                }
            }
        }
        matches
    }

    fun deleteBookFiles(book: BookEntity) {
        invalidateBookCache(book.id)
        File(book.filePath).delete()
        File(booksDir, "${book.id}.utf8.txt").delete()
        if (book.coverPath.isNotBlank()) {
            File(book.coverPath).delete()
        }
    }

    private fun invalidateBookCache(bookId: String) {
        val snap = chapterCache.snapshot()
        for (k in snap.keys) {
            if (k.startsWith("$bookId:")) chapterCache.remove(k)
        }
        val imgSnap = imageCache.snapshot()
        for (k in imgSnap.keys) {
            if (k.startsWith("$bookId:")) imageCache.remove(k)
        }
    }
}
