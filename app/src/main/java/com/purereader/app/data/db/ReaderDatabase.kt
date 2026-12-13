package com.purereader.app.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.BookGroupEntity
import com.purereader.app.data.model.BookmarkEntity
import com.purereader.app.data.model.ChapterEntity
import com.purereader.app.data.model.ChapterRuleEntity
import com.purereader.app.data.model.CustomFontEntity
import com.purereader.app.data.model.DailyReadingStat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class ReaderDatabase(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    companion object {
        private const val DB_NAME = "purereader.db"
        private const val DB_VERSION = 2

        @Volatile
        private var instance: ReaderDatabase? = null

        fun getInstance(context: Context): ReaderDatabase {
            return instance ?: synchronized(this) {
                instance ?: ReaderDatabase(context).also { instance = it }
            }
        }

        val BUILTIN_CHAPTER_RULES = listOf(
            ChapterRuleEntity(
                id = "rule_cn_standard",
                name = "中文章节标准（第X章/节/回/幕）",
                regexPattern = "^\\s*第[0-9零一二三四五六七八九十百千万两]+([章回节卷集部篇幕])[\\s:：、.\\-—]?.*$",
                enabled = true,
                isBuiltin = true,
                example = "第12章 夜雨江湖 / 第三回 风起云涌"
            ),
            ChapterRuleEntity(
                id = "rule_cn_volume_chapter",
                name = "卷 + 章复合结构",
                regexPattern = "^\\s*(第[0-9零一二三四五六七八九十百千万两]+[卷部篇集]\\s*)?第[0-9零一二三四五六七八九十百千万两]+[章回节].*$",
                enabled = true,
                isBuiltin = true,
                example = "第一卷 第三章 启程"
            ),
            ChapterRuleEntity(
                id = "rule_cn_brackets_special",
                name = "序章/楔子/尾声/番外及中括号标题",
                regexPattern = "^\\s*(楔子|序章|序言|序幕|前言|引子|尾声|后记|番外.*|终章|【第?[^】]{1,24}】|\\[第?[^\\]]{1,24}\\])\\s*.*$",
                enabled = true,
                isBuiltin = true,
                example = "楔子 / 番外 一 / 【第二章】"
            ),
            ChapterRuleEntity(
                id = "rule_en_chapter",
                name = "英文章节（Chapter / Part / Prologue）",
                regexPattern = "^\\s*(Chapter|CHAPTER|Part|PART|Book|BOOK|Prologue|Epilogue)\\s+([0-9IVXLCDM]+|\\w+).*$",
                enabled = true,
                isBuiltin = true,
                example = "Chapter 12: The Storm / PART II"
            ),
            ChapterRuleEntity(
                id = "rule_numeric_prefix",
                name = "纯数字序号标题（1. / 01、）",
                regexPattern = "^\\s*(\\d{1,4})[、.．\\s]+\\S.{1,36}$",
                enabled = true,
                isBuiltin = true,
                example = "001 初入江湖 / 12. 归途"
            )
        )
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE book_groups (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                parent_id TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_groups_parent ON book_groups(parent_id)")
        db.execSQL(
            """
            CREATE TABLE books (
                id TEXT PRIMARY KEY,
                title TEXT NOT NULL,
                author TEXT NOT NULL DEFAULT '',
                format TEXT NOT NULL,
                file_path TEXT NOT NULL,
                source_uri TEXT NOT NULL DEFAULT '',
                file_hash TEXT NOT NULL,
                file_size INTEGER NOT NULL,
                encoding TEXT NOT NULL DEFAULT 'UTF-8',
                cover_path TEXT NOT NULL DEFAULT '',
                cover_color INTEGER NOT NULL DEFAULT -12953014,
                group_id TEXT NOT NULL DEFAULT '',
                total_chapters INTEGER NOT NULL DEFAULT 0,
                total_chars INTEGER NOT NULL DEFAULT 0,
                current_chapter_index INTEGER NOT NULL DEFAULT 0,
                current_char_offset INTEGER NOT NULL DEFAULT 0,
                current_pdf_page INTEGER NOT NULL DEFAULT 0,
                total_pdf_pages INTEGER NOT NULL DEFAULT 0,
                progress_percent REAL NOT NULL DEFAULT 0,
                chapter_rule_id TEXT NOT NULL DEFAULT '',
                last_read_at INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL DEFAULT 0,
                total_read_seconds INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_books_hash ON books(file_hash)")

        db.execSQL(
            """
            CREATE TABLE chapters (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                book_id TEXT NOT NULL,
                chapter_index INTEGER NOT NULL,
                title TEXT NOT NULL,
                start_offset INTEGER NOT NULL,
                end_offset INTEGER NOT NULL,
                char_count INTEGER NOT NULL,
                level INTEGER NOT NULL DEFAULT 1,
                FOREIGN KEY(book_id) REFERENCES books(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_chapters_book_idx ON chapters(book_id, chapter_index)")

        db.execSQL(
            """
            CREATE TABLE bookmarks (
                id TEXT PRIMARY KEY,
                book_id TEXT NOT NULL,
                chapter_index INTEGER NOT NULL,
                chapter_title TEXT NOT NULL,
                char_offset INTEGER NOT NULL,
                pdf_page INTEGER NOT NULL DEFAULT 0,
                snippet TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                FOREIGN KEY(book_id) REFERENCES books(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_bookmarks_book ON bookmarks(book_id)")

        db.execSQL(
            """
            CREATE TABLE chapter_rules (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                regex_pattern TEXT NOT NULL,
                enabled INTEGER NOT NULL DEFAULT 1,
                is_builtin INTEGER NOT NULL DEFAULT 0,
                example TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE reading_sessions (
                date_str TEXT PRIMARY KEY,
                total_seconds INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE custom_fonts (
                id TEXT PRIMARY KEY,
                name TEXT NOT NULL,
                file_path TEXT NOT NULL,
                added_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        insertDefaultRules(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            var hasParentCol = false
            db.rawQuery("PRAGMA table_info(book_groups)", null).use { c ->
                val nameIdx = c.getColumnIndex("name")
                while (c.moveToNext()) {
                    if (nameIdx >= 0 && c.getString(nameIdx) == "parent_id") {
                        hasParentCol = true
                        break
                    }
                }
            }
            if (!hasParentCol) {
                db.execSQL("ALTER TABLE book_groups ADD COLUMN parent_id TEXT NOT NULL DEFAULT ''")
            }
            db.execSQL("CREATE INDEX IF NOT EXISTS idx_groups_parent ON book_groups(parent_id)")
        }
    }

    private fun insertDefaultRules(db: SQLiteDatabase) {
        for (rule in BUILTIN_CHAPTER_RULES) {
            val cv = ContentValues().apply {
                put("id", rule.id)
                put("name", rule.name)
                put("regex_pattern", rule.regexPattern)
                put("enabled", if (rule.enabled) 1 else 0)
                put("is_builtin", 1)
                put("example", rule.example)
            }
            db.insertWithOnConflict("chapter_rules", null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    // ---------- Books ----------

    fun upsertBook(book: BookEntity) {
        val db = writableDatabase
        db.insertWithOnConflict("books", null, book.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun insertBookWithChapters(book: BookEntity, chapters: List<ChapterEntity>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.insertWithOnConflict("books", null, book.toContentValues(), SQLiteDatabase.CONFLICT_REPLACE)
            db.delete("chapters", "book_id = ?", arrayOf(book.id))
            if (chapters.isNotEmpty()) {
                val stmt = db.compileStatement(
                    "INSERT INTO chapters(book_id, chapter_index, title, start_offset, end_offset, char_count, level) VALUES(?, ?, ?, ?, ?, ?, ?)"
                )
                for (ch in chapters) {
                    stmt.clearBindings()
                    stmt.bindString(1, book.id)
                    stmt.bindLong(2, ch.chapterIndex.toLong())
                    stmt.bindString(3, ch.title)
                    stmt.bindLong(4, ch.startOffset)
                    stmt.bindLong(5, ch.endOffset)
                    stmt.bindLong(6, ch.charCount.toLong())
                    stmt.bindLong(7, ch.level.toLong())
                    stmt.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAllBooks(): List<BookEntity> {
        val list = mutableListOf<BookEntity>()
        readableDatabase.rawQuery("SELECT * FROM books ORDER BY last_read_at DESC, added_at DESC", null).use { c ->
            while (c.moveToNext()) list.add(c.toBookEntity())
        }
        return list
    }

    fun getBookById(bookId: String): BookEntity? {
        readableDatabase.rawQuery("SELECT * FROM books WHERE id = ? LIMIT 1", arrayOf(bookId)).use { c ->
            if (c.moveToFirst()) return c.toBookEntity()
        }
        return null
    }

    fun getBookByHash(fileHash: String): BookEntity? {
        readableDatabase.rawQuery("SELECT * FROM books WHERE file_hash = ? LIMIT 1", arrayOf(fileHash)).use { c ->
            if (c.moveToFirst()) return c.toBookEntity()
        }
        return null
    }

    fun getAllBookHashes(): Set<String> {
        val set = mutableSetOf<String>()
        readableDatabase.rawQuery("SELECT file_hash FROM books", null).use { c ->
            while (c.moveToNext()) set.add(c.getString(0))
        }
        return set
    }

    fun updateBookProgress(
        bookId: String,
        chapterIndex: Int,
        charOffset: Int,
        pdfPage: Int,
        progressPercent: Float,
        lastReadAt: Long = System.currentTimeMillis()
    ) {
        val cv = ContentValues().apply {
            put("current_chapter_index", chapterIndex)
            put("current_char_offset", charOffset)
            put("current_pdf_page", pdfPage)
            put("progress_percent", progressPercent.coerceIn(0f, 100f))
            put("last_read_at", lastReadAt)
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId))
    }

    fun updateBookMetadata(bookId: String, title: String, author: String, groupId: String) {
        val cv = ContentValues().apply {
            put("title", title)
            put("author", author)
            put("group_id", groupId)
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId))
    }

    fun updateBooksGroup(bookIds: List<String>, groupId: String) {
        if (bookIds.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { put("group_id", groupId) }
            for (id in bookIds) {
                db.update("books", cv, "id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun updateBookSplitInfo(
        bookId: String,
        totalChapters: Int,
        totalChars: Long,
        chapterRuleId: String
    ) {
        val cv = ContentValues().apply {
            put("total_chapters", totalChapters)
            put("total_chars", totalChars)
            put("chapter_rule_id", chapterRuleId)
            put("current_chapter_index", 0)
            put("current_char_offset", 0)
            put("progress_percent", 0f)
        }
        writableDatabase.update("books", cv, "id = ?", arrayOf(bookId))
    }

    fun deleteBook(bookId: String) {
        writableDatabase.delete("books", "id = ?", arrayOf(bookId))
    }

    fun deleteBooksBatch(bookIds: List<String>): List<BookEntity> {
        if (bookIds.isEmpty()) return emptyList()
        val uniqueIds = bookIds.distinct()
        val deletedBooks = mutableListOf<BookEntity>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (chunk in uniqueIds.chunked(400)) {
                val placeholders = chunk.joinToString(",") { "?" }
                val args = chunk.toTypedArray()
                db.rawQuery("SELECT * FROM books WHERE id IN ($placeholders)", args).use { c ->
                    while (c.moveToNext()) deletedBooks.add(c.toBookEntity())
                }
                db.execSQL("DELETE FROM bookmarks WHERE book_id IN ($placeholders)", args)
                db.execSQL("DELETE FROM chapters WHERE book_id IN ($placeholders)", args)
                db.execSQL("DELETE FROM books WHERE id IN ($placeholders)", args)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return deletedBooks
    }

    fun addReadingSeconds(bookId: String, deltaSeconds: Long) {
        if (deltaSeconds <= 0) return
        val db = writableDatabase
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        db.beginTransaction()
        try {
            db.execSQL(
                "UPDATE books SET total_read_seconds = total_read_seconds + ? WHERE id = ?",
                arrayOf(deltaSeconds, bookId)
            )
            db.execSQL(
                """
                INSERT INTO reading_sessions(date_str, total_seconds) VALUES(?, ?)
                ON CONFLICT(date_str) DO UPDATE SET total_seconds = total_seconds + excluded.total_seconds
                """.trimIndent(),
                arrayOf(today, deltaSeconds)
            )
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // ---------- Chapters ----------

    fun replaceChapters(bookId: String, chapters: List<ChapterEntity>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("chapters", "book_id = ?", arrayOf(bookId))
            val stmt = db.compileStatement(
                "INSERT INTO chapters(book_id, chapter_index, title, start_offset, end_offset, char_count, level) VALUES(?, ?, ?, ?, ?, ?, ?)"
            )
            for (ch in chapters) {
                stmt.clearBindings()
                stmt.bindString(1, bookId)
                stmt.bindLong(2, ch.chapterIndex.toLong())
                stmt.bindString(3, ch.title)
                stmt.bindLong(4, ch.startOffset)
                stmt.bindLong(5, ch.endOffset)
                stmt.bindLong(6, ch.charCount.toLong())
                stmt.bindLong(7, ch.level.toLong())
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getChapters(bookId: String): List<ChapterEntity> {
        val list = mutableListOf<ChapterEntity>()
        readableDatabase.rawQuery(
            "SELECT * FROM chapters WHERE book_id = ? ORDER BY chapter_index ASC",
            arrayOf(bookId)
        ).use { c ->
            while (c.moveToNext()) list.add(c.toChapterEntity())
        }
        return list
    }

    // ---------- Bookmarks ----------

    fun getBookmarks(bookId: String): List<BookmarkEntity> {
        val list = mutableListOf<BookmarkEntity>()
        readableDatabase.rawQuery(
            "SELECT * FROM bookmarks WHERE book_id = ? ORDER BY created_at DESC",
            arrayOf(bookId)
        ).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BookmarkEntity(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        bookId = c.getString(c.getColumnIndexOrThrow("book_id")),
                        chapterIndex = c.getInt(c.getColumnIndexOrThrow("chapter_index")),
                        chapterTitle = c.getString(c.getColumnIndexOrThrow("chapter_title")),
                        charOffset = c.getInt(c.getColumnIndexOrThrow("char_offset")),
                        pdfPage = c.getInt(c.getColumnIndexOrThrow("pdf_page")),
                        snippet = c.getString(c.getColumnIndexOrThrow("snippet")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    fun getAllBookmarks(): List<BookmarkEntity> {
        val list = mutableListOf<BookmarkEntity>()
        readableDatabase.rawQuery("SELECT * FROM bookmarks ORDER BY created_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    BookmarkEntity(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        bookId = c.getString(c.getColumnIndexOrThrow("book_id")),
                        chapterIndex = c.getInt(c.getColumnIndexOrThrow("chapter_index")),
                        chapterTitle = c.getString(c.getColumnIndexOrThrow("chapter_title")),
                        charOffset = c.getInt(c.getColumnIndexOrThrow("char_offset")),
                        pdfPage = c.getInt(c.getColumnIndexOrThrow("pdf_page")),
                        snippet = c.getString(c.getColumnIndexOrThrow("snippet")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return list
    }

    fun insertBookmark(bookmark: BookmarkEntity) {
        val cv = ContentValues().apply {
            put("id", bookmark.id)
            put("book_id", bookmark.bookId)
            put("chapter_index", bookmark.chapterIndex)
            put("chapter_title", bookmark.chapterTitle)
            put("char_offset", bookmark.charOffset)
            put("pdf_page", bookmark.pdfPage)
            put("snippet", bookmark.snippet)
            put("created_at", bookmark.createdAt)
        }
        writableDatabase.insertWithOnConflict("bookmarks", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteBookmark(bookmarkId: String) {
        writableDatabase.delete("bookmarks", "id = ?", arrayOf(bookmarkId))
    }

    // ---------- Groups ----------

    fun getGroups(): List<BookGroupEntity> {
        val list = mutableListOf<BookGroupEntity>()
        readableDatabase.rawQuery("SELECT * FROM book_groups ORDER BY sort_order ASC, name ASC", null).use { c ->
            val pIdx = c.getColumnIndex("parent_id")
            while (c.moveToNext()) {
                list.add(
                    BookGroupEntity(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                        parentId = if (pIdx >= 0) (c.getString(pIdx) ?: "") else ""
                    )
                )
            }
        }
        return list
    }

    fun upsertGroup(group: BookGroupEntity) {
        val cv = ContentValues().apply {
            put("id", group.id)
            put("name", group.name)
            put("sort_order", group.sortOrder)
            put("parent_id", group.parentId)
        }
        writableDatabase.insertWithOnConflict("book_groups", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    @Synchronized
    fun getOrCreateGroupByName(name: String, parentId: String = ""): BookGroupEntity {
        val clean = name.trim().ifBlank { "未命名文件夹" }
        readableDatabase.rawQuery(
            "SELECT * FROM book_groups WHERE name = ? AND parent_id = ? LIMIT 1",
            arrayOf(clean, parentId)
        ).use { c ->
            if (c.moveToFirst()) {
                val pIdx = c.getColumnIndex("parent_id")
                return BookGroupEntity(
                    id = c.getString(c.getColumnIndexOrThrow("id")),
                    name = c.getString(c.getColumnIndexOrThrow("name")),
                    sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
                    parentId = if (pIdx >= 0) (c.getString(pIdx) ?: "") else ""
                )
            }
        }
        var nextOrder = 0
        readableDatabase.rawQuery(
            "SELECT COALESCE(MAX(sort_order), -1) + 1 FROM book_groups WHERE parent_id = ?",
            arrayOf(parentId)
        ).use { c ->
            if (c.moveToFirst()) nextOrder = c.getInt(0)
        }
        val created = BookGroupEntity(name = clean, sortOrder = nextOrder, parentId = parentId)
        upsertGroup(created)
        return created
    }

    @Synchronized
    fun getOrCreateFolderPath(pathSegments: List<String>): String {
        var currentParentId = ""
        for (seg in pathSegments) {
            val clean = seg.trim()
            if (clean.isEmpty()) continue
            currentParentId = getOrCreateGroupByName(clean, currentParentId).id
        }
        return currentParentId
    }

    fun renameGroup(groupId: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        val cv = ContentValues().apply { put("name", clean) }
        writableDatabase.update("book_groups", cv, "id = ?", arrayOf(groupId))
    }

    fun deleteGroup(groupId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            var parentId = ""
            db.rawQuery("SELECT parent_id FROM book_groups WHERE id = ? LIMIT 1", arrayOf(groupId)).use { c ->
                if (c.moveToFirst()) parentId = c.getString(0) ?: ""
            }
            val cvBook = ContentValues().apply { put("group_id", parentId) }
            db.update("books", cvBook, "group_id = ?", arrayOf(groupId))
            val cvSub = ContentValues().apply { put("parent_id", parentId) }
            db.update("book_groups", cvSub, "parent_id = ?", arrayOf(groupId))
            db.delete("book_groups", "id = ?", arrayOf(groupId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteGroupAndSubtreeBooks(groupId: String): List<BookEntity> {
        val allGroups = getGroups()
        val childrenByParent = allGroups.groupBy { it.parentId }
        val subtreeGroupIds = linkedSetOf<String>()
        val queue = ArrayDeque<String>()
        queue.addLast(groupId)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (subtreeGroupIds.add(cur)) {
                childrenByParent[cur]?.forEach { child -> queue.addLast(child.id) }
            }
        }

        val deletedBooks = mutableListOf<BookEntity>()
        val db = writableDatabase
        db.beginTransaction()
        try {
            val groupList = subtreeGroupIds.toList()
            val targetBookIds = mutableListOf<String>()
            for (gChunk in groupList.chunked(400)) {
                val ph = gChunk.joinToString(",") { "?" }
                val args = gChunk.toTypedArray()
                db.rawQuery("SELECT * FROM books WHERE group_id IN ($ph)", args).use { c ->
                    while (c.moveToNext()) {
                        val b = c.toBookEntity()
                        deletedBooks.add(b)
                        targetBookIds.add(b.id)
                    }
                }
            }
            for (bChunk in targetBookIds.chunked(400)) {
                val ph = bChunk.joinToString(",") { "?" }
                val args = bChunk.toTypedArray()
                db.execSQL("DELETE FROM bookmarks WHERE book_id IN ($ph)", args)
                db.execSQL("DELETE FROM chapters WHERE book_id IN ($ph)", args)
                db.execSQL("DELETE FROM books WHERE id IN ($ph)", args)
            }
            for (gChunk in groupList.chunked(400)) {
                val ph = gChunk.joinToString(",") { "?" }
                db.execSQL("DELETE FROM book_groups WHERE id IN ($ph)", gChunk.toTypedArray())
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return deletedBooks
    }

    // ---------- Chapter Rules ----------

    fun getChapterRules(): List<ChapterRuleEntity> {
        val list = mutableListOf<ChapterRuleEntity>()
        readableDatabase.rawQuery("SELECT * FROM chapter_rules ORDER BY is_builtin DESC, name ASC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    ChapterRuleEntity(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        regexPattern = c.getString(c.getColumnIndexOrThrow("regex_pattern")),
                        enabled = c.getInt(c.getColumnIndexOrThrow("enabled")) == 1,
                        isBuiltin = c.getInt(c.getColumnIndexOrThrow("is_builtin")) == 1,
                        example = c.getString(c.getColumnIndexOrThrow("example"))
                    )
                )
            }
        }
        return list
    }

    fun upsertChapterRule(rule: ChapterRuleEntity) {
        val cv = ContentValues().apply {
            put("id", rule.id)
            put("name", rule.name)
            put("regex_pattern", rule.regexPattern)
            put("enabled", if (rule.enabled) 1 else 0)
            put("is_builtin", if (rule.isBuiltin) 1 else 0)
            put("example", rule.example)
        }
        writableDatabase.insertWithOnConflict("chapter_rules", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteChapterRule(ruleId: String) {
        writableDatabase.delete("chapter_rules", "id = ? AND is_builtin = 0", arrayOf(ruleId))
    }

    // ---------- Custom Fonts ----------

    fun getCustomFonts(): List<CustomFontEntity> {
        val list = mutableListOf<CustomFontEntity>()
        readableDatabase.rawQuery("SELECT * FROM custom_fonts ORDER BY added_at DESC", null).use { c ->
            while (c.moveToNext()) {
                list.add(
                    CustomFontEntity(
                        id = c.getString(c.getColumnIndexOrThrow("id")),
                        name = c.getString(c.getColumnIndexOrThrow("name")),
                        filePath = c.getString(c.getColumnIndexOrThrow("file_path")),
                        addedAt = c.getLong(c.getColumnIndexOrThrow("added_at"))
                    )
                )
            }
        }
        return list
    }

    fun insertCustomFont(font: CustomFontEntity) {
        val cv = ContentValues().apply {
            put("id", font.id)
            put("name", font.name)
            put("file_path", font.filePath)
            put("added_at", font.addedAt)
        }
        writableDatabase.insertWithOnConflict("custom_fonts", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deleteCustomFont(fontId: String) {
        writableDatabase.delete("custom_fonts", "id = ?", arrayOf(fontId))
    }

    // ---------- Stats ----------

    fun getTodayReadingSeconds(): Long {
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        readableDatabase.rawQuery(
            "SELECT total_seconds FROM reading_sessions WHERE date_str = ?",
            arrayOf(today)
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return 0L
    }

    fun getTotalReadingSeconds(): Long {
        readableDatabase.rawQuery("SELECT COALESCE(SUM(total_seconds), 0) FROM reading_sessions", null).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return 0L
    }

    fun getLast7DaysStats(): List<DailyReadingStat> {
        val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        val map = mutableMapOf<String, Long>()
        readableDatabase.rawQuery(
            "SELECT date_str, total_seconds FROM reading_sessions ORDER BY date_str DESC LIMIT 14",
            null
        ).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getLong(1)
            }
        }
        val result = mutableListOf<DailyReadingStat>()
        for (i in 6 downTo 0) {
            val d = Calendar.getInstance().apply {
                time = cal.time
                add(Calendar.DAY_OF_YEAR, -i)
            }
            val key = fmt.format(d.time)
            result.add(DailyReadingStat(key, map[key] ?: 0L))
        }
        return result
    }

    fun getAllReadingStats(): List<DailyReadingStat> {
        val list = mutableListOf<DailyReadingStat>()
        readableDatabase.rawQuery("SELECT date_str, total_seconds FROM reading_sessions ORDER BY date_str ASC", null)
            .use { c ->
                while (c.moveToNext()) {
                    list.add(DailyReadingStat(c.getString(0), c.getLong(1)))
                }
            }
        return list
    }

    fun upsertReadingStat(dateStr: String, totalSeconds: Long) {
        val cv = ContentValues().apply {
            put("date_str", dateStr)
            put("total_seconds", totalSeconds)
        }
        writableDatabase.insertWithOnConflict("reading_sessions", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    // ---------- Mappers ----------

    private fun BookEntity.toContentValues() = ContentValues().apply {
        put("id", id)
        put("title", title)
        put("author", author)
        put("format", format.name)
        put("file_path", filePath)
        put("source_uri", sourceUri)
        put("file_hash", fileHash)
        put("file_size", fileSize)
        put("encoding", encoding)
        put("cover_path", coverPath)
        put("cover_color", coverColor)
        put("group_id", groupId)
        put("total_chapters", totalChapters)
        put("total_chars", totalChars)
        put("current_chapter_index", currentChapterIndex)
        put("current_char_offset", currentCharOffset)
        put("current_pdf_page", currentPdfPage)
        put("total_pdf_pages", totalPdfPages)
        put("progress_percent", progressPercent)
        put("chapter_rule_id", chapterRuleId)
        put("last_read_at", lastReadAt)
        put("added_at", addedAt)
        put("total_read_seconds", totalReadSeconds)
    }

    private fun Cursor.toBookEntity(): BookEntity = BookEntity(
        id = getString(getColumnIndexOrThrow("id")),
        title = getString(getColumnIndexOrThrow("title")),
        author = getString(getColumnIndexOrThrow("author")),
        format = BookFormat.fromStorage(getString(getColumnIndexOrThrow("format"))),
        filePath = getString(getColumnIndexOrThrow("file_path")),
        sourceUri = getString(getColumnIndexOrThrow("source_uri")),
        fileHash = getString(getColumnIndexOrThrow("file_hash")),
        fileSize = getLong(getColumnIndexOrThrow("file_size")),
        encoding = getString(getColumnIndexOrThrow("encoding")),
        coverPath = getString(getColumnIndexOrThrow("cover_path")),
        coverColor = getLong(getColumnIndexOrThrow("cover_color")),
        groupId = getString(getColumnIndexOrThrow("group_id")),
        totalChapters = getInt(getColumnIndexOrThrow("total_chapters")),
        totalChars = getLong(getColumnIndexOrThrow("total_chars")),
        currentChapterIndex = getInt(getColumnIndexOrThrow("current_chapter_index")),
        currentCharOffset = getInt(getColumnIndexOrThrow("current_char_offset")),
        currentPdfPage = getInt(getColumnIndexOrThrow("current_pdf_page")),
        totalPdfPages = getInt(getColumnIndexOrThrow("total_pdf_pages")),
        progressPercent = getFloat(getColumnIndexOrThrow("progress_percent")),
        chapterRuleId = getString(getColumnIndexOrThrow("chapter_rule_id")),
        lastReadAt = getLong(getColumnIndexOrThrow("last_read_at")),
        addedAt = getLong(getColumnIndexOrThrow("added_at")),
        totalReadSeconds = getLong(getColumnIndexOrThrow("total_read_seconds"))
    )

    private fun Cursor.toChapterEntity(): ChapterEntity = ChapterEntity(
        id = getLong(getColumnIndexOrThrow("id")),
        bookId = getString(getColumnIndexOrThrow("book_id")),
        chapterIndex = getInt(getColumnIndexOrThrow("chapter_index")),
        title = getString(getColumnIndexOrThrow("title")),
        startOffset = getLong(getColumnIndexOrThrow("start_offset")),
        endOffset = getLong(getColumnIndexOrThrow("end_offset")),
        charCount = getInt(getColumnIndexOrThrow("char_count")),
        level = getInt(getColumnIndexOrThrow("level"))
    )
}
