package com.purereader.app.engine.parser

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.abs

class BookImporter(
    private val context: Context,
    private val db: ReaderDatabase
) {
    private val booksDir = File(context.filesDir, "books").apply { mkdirs() }
    private val coversDir = File(context.filesDir, "covers").apply { mkdirs() }
    private val tempDir = File(context.cacheDir, "import_tmp").apply { mkdirs() }

    sealed class ImportOutcome {
        data class Imported(val book: BookEntity) : ImportOutcome()
        data class Duplicate(val existing: BookEntity) : ImportOutcome()
        data class Failed(val reason: String) : ImportOutcome()
    }

    companion object {
        private val COVER_COLORS = listOf(
            0xFF3A5A4A, 0xFF4A5D75, 0xFF6B4C3B, 0xFF544B6E,
            0xFF3E6670, 0xFF7A4B56, 0xFF4F6642, 0xFF5D534A
        )

        fun pickCoverColor(seed: String): Long {
            val idx = abs(seed.hashCode()) % COVER_COLORS.size
            return COVER_COLORS[idx]
        }

        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            val buf = ByteArray(64 * 1024)
            FileInputStream(file).use { input ->
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }

    fun importFromUri(uri: Uri): ImportOutcome {
        val displayName = queryDisplayName(uri) ?: "未命名书籍.txt"
        val ext = displayName.substringAfterLast('.', "").lowercase()
        val format = BookFormat.fromExtension(ext)
            ?: return ImportOutcome.Failed("不支持的文件格式：.$ext")

        val tempFile = File(tempDir, "import_${System.currentTimeMillis()}_${displayName.replace(Regex("[^a-zA-Z0-9._\\-\\u4e00-\\u9fa5]"), "_")}")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            } ?: return ImportOutcome.Failed("无法读取选中的文件")

            importPreparedFile(
                sourceFile = tempFile,
                originalName = displayName,
                format = format,
                sourceUri = uri.toString(),
                deleteSourceAfter = true
            )
        } catch (e: Exception) {
            tempFile.delete()
            ImportOutcome.Failed("导入失败：${e.message ?: "未知错误"}")
        }
    }

    fun importFromLocalFile(file: File): ImportOutcome {
        if (!file.exists() || !file.isFile) {
            return ImportOutcome.Failed("文件不存在：${file.absolutePath}")
        }
        val ext = file.extension.lowercase()
        val format = BookFormat.fromExtension(ext)
            ?: return ImportOutcome.Failed("不支持的文件格式：.$ext")

        return try {
            importPreparedFile(
                sourceFile = file,
                originalName = file.name,
                format = format,
                sourceUri = file.absolutePath,
                deleteSourceAfter = false
            )
        } catch (e: Exception) {
            ImportOutcome.Failed("导入失败：${e.message ?: "未知错误"}")
        }
    }

    private fun importPreparedFile(
        sourceFile: File,
        originalName: String,
        format: BookFormat,
        sourceUri: String,
        deleteSourceAfter: Boolean
    ): ImportOutcome {
        val fileHash = sha256Of(sourceFile)
        val existing = db.getBookByHash(fileHash)
        if (existing != null) {
            if (deleteSourceAfter) sourceFile.delete()
            return ImportOutcome.Duplicate(existing)
        }

        val bookId = UUID.randomUUID().toString()
        val fallbackTitle = originalName.substringBeforeLast('.').ifBlank { originalName }
        val rules = db.getChapterRules()

        var title = fallbackTitle
        var author = ""
        var encoding = "UTF-8"
        var coverPath = ""
        var totalChapters = 0
        var totalChars = 0L
        var totalPdfPages = 0
        var usedRuleId = ""
        val targetStorageFile: File

        when (format) {
            BookFormat.TXT -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val charset = CharsetDetector.detect(sourceFile)
                encoding = charset.name()
                ChapterSplitter.normalizeTxtToUtf8File(sourceFile, charset, utf8File)
                val split = ChapterSplitter.splitUtf8File(bookId, utf8File, rules, "")
                db.replaceChapters(bookId, split.chapters)
                totalChapters = split.chapters.size
                totalChars = split.totalChars
                usedRuleId = split.usedRuleId
                targetStorageFile = utf8File
            }
            BookFormat.EPUB -> {
                val epubCopy = File(booksDir, "$bookId.epub")
                sourceFile.copyTo(epubCopy, overwrite = true)
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = EpubParser.parse(bookId, epubCopy, fallbackTitle, utf8File)
                title = parsed.title
                author = parsed.author
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                db.replaceChapters(bookId, parsed.chapters)
                parsed.coverBytes?.let { bytes ->
                    val cf = File(coversDir, "$bookId.jpg")
                    cf.writeBytes(bytes)
                    coverPath = cf.absolutePath
                }
                targetStorageFile = epubCopy
            }
            BookFormat.MARKDOWN -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = MarkdownHtmlFb2Parser.parseMarkdown(bookId, sourceFile, fallbackTitle, utf8File)
                title = parsed.title
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                db.replaceChapters(bookId, parsed.chapters)
                targetStorageFile = utf8File
            }
            BookFormat.HTML -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = MarkdownHtmlFb2Parser.parseHtml(bookId, sourceFile, fallbackTitle, utf8File)
                title = parsed.title
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                db.replaceChapters(bookId, parsed.chapters)
                targetStorageFile = utf8File
            }
            BookFormat.FB2 -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = MarkdownHtmlFb2Parser.parseFb2(bookId, sourceFile, fallbackTitle, utf8File)
                title = parsed.title
                author = parsed.author
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                db.replaceChapters(bookId, parsed.chapters)
                parsed.coverBytes?.let { bytes ->
                    val cf = File(coversDir, "$bookId.jpg")
                    cf.writeBytes(bytes)
                    coverPath = cf.absolutePath
                }
                targetStorageFile = utf8File
            }
            BookFormat.PDF -> {
                val pdfCopy = File(booksDir, "$bookId.pdf")
                sourceFile.copyTo(pdfCopy, overwrite = true)
                val info = PdfBookParser.inspectPdf(pdfCopy)
                totalPdfPages = info.totalPages
                totalChapters = info.totalPages
                info.coverBytes?.let { bytes ->
                    val cf = File(coversDir, "$bookId.jpg")
                    cf.writeBytes(bytes)
                    coverPath = cf.absolutePath
                }
                targetStorageFile = pdfCopy
            }
        }

        val fileSize = sourceFile.length()
        if (deleteSourceAfter) sourceFile.delete()

        val book = BookEntity(
            id = bookId,
            title = title,
            author = author,
            format = format,
            filePath = targetStorageFile.absolutePath,
            sourceUri = sourceUri,
            fileHash = fileHash,
            fileSize = fileSize,
            encoding = encoding,
            coverPath = coverPath,
            coverColor = pickCoverColor(title),
            totalChapters = totalChapters,
            totalChars = totalChars,
            totalPdfPages = totalPdfPages,
            chapterRuleId = usedRuleId,
            addedAt = System.currentTimeMillis()
        )
        db.upsertBook(book)
        return ImportOutcome.Imported(book)
    }

    private fun queryDisplayName(uri: Uri): String? {
        if (uri.scheme == "file") {
            return uri.lastPathSegment
        }
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return c.getString(idx)
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')
    }
}
