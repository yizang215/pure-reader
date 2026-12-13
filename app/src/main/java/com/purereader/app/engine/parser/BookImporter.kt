package com.purereader.app.engine.parser

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.ChapterEntity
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

    data class FolderImportResult(
        val importedCount: Int,
        val duplicateCount: Int,
        val failedCount: Int,
        val groupNames: List<String>,
        val firstError: String? = null
    )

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

    fun importFromUri(
        uri: Uri,
        targetGroupId: String = "",
        displayNameOverride: String? = null,
        addedAtOverride: Long? = null,
        reassignGroupIfDuplicate: Boolean = false
    ): ImportOutcome {
        val rawDisplayName = (displayNameOverride?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(uri)
            ?: "未命名书籍.txt").trim()
        val ext = rawDisplayName.substringAfterLast('.', "").lowercase()
        val format = BookFormat.fromExtension(ext)
            ?: formatFromMime(context.contentResolver.getType(uri))
            ?: return ImportOutcome.Failed("不支持的文件格式：$rawDisplayName")

        val displayName = if (BookFormat.fromExtension(ext) != null) rawDisplayName
        else "$rawDisplayName.${format.extensions.first()}"

        val tempFile = File(tempDir, "import_${UUID.randomUUID()}.tmp")
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                tempFile.outputStream().use { out -> input.copyTo(out, 64 * 1024) }
            } ?: return ImportOutcome.Failed("无法读取选中的文件")

            importPreparedFile(
                sourceFile = tempFile,
                originalName = displayName,
                format = format,
                sourceUri = uri.toString(),
                deleteSourceAfter = true,
                targetGroupId = targetGroupId,
                addedAtOverride = addedAtOverride,
                reassignGroupIfDuplicate = reassignGroupIfDuplicate
            )
        } catch (e: Exception) {
            Log.e("BookImporter", "Import failed for $displayName ($uri)", e)
            tempFile.delete()
            ImportOutcome.Failed("导入失败：${e.javaClass.simpleName}: ${e.message ?: "未知错误"}")
        }
    }

    private fun formatFromMime(mime: String?): BookFormat? {
        val lower = mime?.lowercase()?.substringBefore(';')?.trim() ?: return null
        return when (lower) {
            "text/plain" -> BookFormat.TXT
            "application/epub+zip" -> BookFormat.EPUB
            "application/pdf" -> BookFormat.PDF
            "text/markdown", "text/x-markdown" -> BookFormat.MARKDOWN
            "text/html", "application/xhtml+xml" -> BookFormat.HTML
            "application/x-fictionbook+xml" -> BookFormat.FB2
            else -> null
        }
    }

    fun importFromLocalFile(
        file: File,
        targetGroupId: String = "",
        addedAtOverride: Long? = null,
        reassignGroupIfDuplicate: Boolean = false
    ): ImportOutcome {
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
                deleteSourceAfter = false,
                targetGroupId = targetGroupId,
                addedAtOverride = addedAtOverride,
                reassignGroupIfDuplicate = reassignGroupIfDuplicate
            )
        } catch (e: Exception) {
            Log.e("BookImporter", "Import local failed: ${file.absolutePath}", e)
            ImportOutcome.Failed("导入失败：${e.javaClass.simpleName}: ${e.message ?: "未知错误"}")
        }
    }

    fun importFolderTree(
        treeUri: Uri,
        preserveHierarchy: Boolean = true,
        onProgress: (done: Int, total: Int, currentName: String) -> Unit = { _, _, _ -> }
    ): FolderImportResult {
        val treeDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val rootName = queryDocDisplayName(rootDocUri)
            ?.ifBlank { null }
            ?: treeDocId.substringAfterLast(':').substringAfterLast('/').ifBlank { "导入文件夹" }

        data class TreeCandidate(
            val docUri: Uri,
            val displayName: String,
            val pathSegments: List<String>
        )

        val candidates = mutableListOf<TreeCandidate>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE
        )

        fun walkTree(parentDocId: String, pathSegments: List<String>, depth: Int) {
            if (depth > 12) return
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
            try {
                context.contentResolver.query(childrenUri, projection, null, null, null)?.use { c ->
                    val idIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val nameIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    val mimeIdx = c.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    while (c.moveToNext()) {
                        val childId = c.getString(idIdx) ?: continue
                        val childName = c.getString(nameIdx) ?: continue
                        val mime = c.getString(mimeIdx) ?: ""
                        if (childName.startsWith(".")) continue
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            walkTree(childId, pathSegments + childName, depth + 1)
                        } else {
                            val ext = childName.substringAfterLast('.', "").lowercase()
                            if (BookFormat.fromExtension(ext) != null) {
                                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, childId)
                                val assignedPath = if (preserveHierarchy) pathSegments else listOf(rootName)
                                candidates.add(TreeCandidate(docUri, childName, assignedPath))
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.w("BookImporter", "walkTree error at $parentDocId ($pathSegments)", e)
            }
        }

        walkTree(treeDocId, listOf(rootName), 0)
        if (candidates.isEmpty()) {
            return FolderImportResult(0, 0, 0, emptyList())
        }

        val sorted = candidates.sortedWith { a, b ->
            val minSize = minOf(a.pathSegments.size, b.pathSegments.size)
            for (i in 0 until minSize) {
                val cmp = NaturalSortComparator.compare(a.pathSegments[i], b.pathSegments[i])
                if (cmp != 0) return@sortedWith cmp
            }
            val sizeCmp = a.pathSegments.size.compareTo(b.pathSegments.size)
            if (sizeCmp != 0) sizeCmp else NaturalSortComparator.compare(a.displayName, b.displayName)
        }

        val pathCache = linkedMapOf<List<String>, String>()
        val topAndLeafNames = linkedSetOf<String>()
        var ok = 0
        var dup = 0
        var fail = 0
        var firstErr: String? = null
        val baseTime = System.currentTimeMillis()

        sorted.forEachIndexed { idx, item ->
            onProgress(idx + 1, sorted.size, item.displayName)
            val groupId = pathCache.getOrPut(item.pathSegments) {
                db.getOrCreateFolderPath(item.pathSegments)
            }
            topAndLeafNames.add(item.pathSegments.joinToString("/"))
            when (
                val out = importFromUri(
                    uri = item.docUri,
                    targetGroupId = groupId,
                    displayNameOverride = item.displayName,
                    addedAtOverride = baseTime + idx,
                    reassignGroupIfDuplicate = true
                )
            ) {
                is ImportOutcome.Imported -> ok++
                is ImportOutcome.Duplicate -> dup++
                is ImportOutcome.Failed -> {
                    fail++
                    if (firstErr == null) firstErr = out.reason
                }
            }
        }
        return FolderImportResult(ok, dup, fail, topAndLeafNames.take(5), firstErr)
    }

    fun importLocalFilesWithFolderGroups(
        files: List<File>,
        autoGroupByFolder: Boolean
    ): FolderImportResult {
        if (files.isEmpty()) return FolderImportResult(0, 0, 0, emptyList())
        val storageRoot = runCatching {
            android.os.Environment.getExternalStorageDirectory().canonicalPath
        }.getOrDefault("")
        val ignoredFolderNames = setOf("", "0", "emulated", "sdcard", "storage")
        val genericTopFolders = setOf("download", "downloads", "documents")

        fun extractFolderSegments(file: File): List<String> {
            val parent = file.parentFile ?: return emptyList()
            val parentCanonical = runCatching { parent.canonicalPath }.getOrDefault(parent.absolutePath)
            val rawSegs = if (storageRoot.isNotEmpty() && parentCanonical.startsWith(storageRoot)) {
                parentCanonical.removePrefix(storageRoot).trim(File.separatorChar).split(File.separatorChar)
            } else {
                listOf(parent.name)
            }.filter { it.isNotBlank() && it.lowercase() !in ignoredFolderNames }

            return if (rawSegs.size >= 2 && rawSegs.first().lowercase() in genericTopFolders) {
                rawSegs.drop(1)
            } else {
                rawSegs
            }
        }

        val items = files.map { f -> f to extractFolderSegments(f) }
        val sorted = items.sortedWith { (fa, pa), (fb, pb) ->
            val minSize = minOf(pa.size, pb.size)
            for (i in 0 until minSize) {
                val cmp = NaturalSortComparator.compare(pa[i], pb[i])
                if (cmp != 0) return@sortedWith cmp
            }
            val sizeCmp = pa.size.compareTo(pb.size)
            if (sizeCmp != 0) sizeCmp else NaturalSortComparator.compare(fa.name, fb.name)
        }

        val pathCache = linkedMapOf<List<String>, String>()
        val folderSummary = linkedSetOf<String>()
        var ok = 0
        var dup = 0
        var fail = 0
        var firstErr: String? = null
        val baseTime = System.currentTimeMillis()

        sorted.forEachIndexed { idx, (file, segments) ->
            val groupId = if (autoGroupByFolder && segments.isNotEmpty()) {
                folderSummary.add(segments.joinToString("/"))
                pathCache.getOrPut(segments) {
                    db.getOrCreateFolderPath(segments)
                }
            } else ""
            when (
                val out = importFromLocalFile(
                    file = file,
                    targetGroupId = groupId,
                    addedAtOverride = baseTime + idx,
                    reassignGroupIfDuplicate = autoGroupByFolder
                )
            ) {
                is ImportOutcome.Imported -> ok++
                is ImportOutcome.Duplicate -> dup++
                is ImportOutcome.Failed -> {
                    fail++
                    if (firstErr == null) firstErr = out.reason
                }
            }
        }
        return FolderImportResult(ok, dup, fail, folderSummary.take(5), firstErr)
    }

    private fun queryDocDisplayName(docUri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    private fun importPreparedFile(
        sourceFile: File,
        originalName: String,
        format: BookFormat,
        sourceUri: String,
        deleteSourceAfter: Boolean,
        targetGroupId: String = "",
        addedAtOverride: Long? = null,
        reassignGroupIfDuplicate: Boolean = false
    ): ImportOutcome {
        val fileHash = sha256Of(sourceFile)
        val existing = db.getBookByHash(fileHash)
        if (existing != null) {
            if (targetGroupId.isNotBlank() && (existing.groupId.isBlank() || (reassignGroupIfDuplicate && existing.groupId != targetGroupId))) {
                db.updateBooksGroup(listOf(existing.id), targetGroupId)
            }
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
        var parsedChapters: List<ChapterEntity> = emptyList()
        val targetStorageFile: File

        when (format) {
            BookFormat.TXT -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val charset = CharsetDetector.detect(sourceFile)
                encoding = charset.name()
                ChapterSplitter.normalizeTxtToUtf8File(sourceFile, charset, utf8File)
                val split = ChapterSplitter.splitUtf8File(bookId, utf8File, rules, "")
                parsedChapters = split.chapters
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
                parsedChapters = parsed.chapters
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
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
                parsedChapters = parsed.chapters
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                targetStorageFile = utf8File
            }
            BookFormat.HTML -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = MarkdownHtmlFb2Parser.parseHtml(bookId, sourceFile, fallbackTitle, utf8File)
                title = parsed.title
                parsedChapters = parsed.chapters
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
                targetStorageFile = utf8File
            }
            BookFormat.FB2 -> {
                val utf8File = File(booksDir, "$bookId.utf8.txt")
                val parsed = MarkdownHtmlFb2Parser.parseFb2(bookId, sourceFile, fallbackTitle, utf8File)
                title = parsed.title
                author = parsed.author
                parsedChapters = parsed.chapters
                totalChapters = parsed.chapters.size
                totalChars = parsed.totalChars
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
            groupId = targetGroupId,
            totalChapters = totalChapters,
            totalChars = totalChars,
            totalPdfPages = totalPdfPages,
            chapterRuleId = usedRuleId,
            addedAt = addedAtOverride ?: System.currentTimeMillis()
        )
        db.insertBookWithChapters(book, parsedChapters)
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
