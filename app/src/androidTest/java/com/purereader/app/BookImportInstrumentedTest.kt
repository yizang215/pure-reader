package com.purereader.app

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.ReaderConfig
import com.purereader.app.engine.pagination.TextPaginator
import com.purereader.app.engine.parser.BookContentRepository
import com.purereader.app.engine.parser.BookImporter
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.charset.Charset

@RunWith(AndroidJUnit4::class)
class BookImportInstrumentedTest {

    @Test
    fun importsGbkTxtBookWithForeignKeyAndPaginates() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = ReaderDatabase.getInstance(context)
        val importer = BookImporter(context, db)
        val repo = BookContentRepository(context, db)

        val tmpFile = File(context.cacheDir, "inst_gbk_novel_${System.currentTimeMillis()}.txt")
        var importedBookId: String? = null
        try {
            val novel = buildString {
                append("第1章 山雾初散\n")
                append("清晨的风吹过松林，露珠从叶片滑落。\n".repeat(30))
                append("\n第2章 流水长鸣\n")
                append("溪水绕过青石，发出清越的回响。\n".repeat(30))
            }
            tmpFile.writeBytes(novel.toByteArray(Charset.forName("GB18030")))

            val outcome = importer.importFromUri(Uri.fromFile(tmpFile))
            assertTrue("Expected Imported but got $outcome", outcome is BookImporter.ImportOutcome.Imported)
            val book = (outcome as BookImporter.ImportOutcome.Imported).book
            importedBookId = book.id

            val savedBook = db.getBookById(book.id)
            assertNotNull(savedBook)
            val chapters = db.getChapters(book.id)
            assertEquals(2, chapters.size)
            assertEquals("第1章 山雾初散", chapters[0].title)

            val ch1Text = repo.loadChapterText(book, chapters[0])
            assertTrue(ch1Text.contains("清晨的风吹过松林"))

            val paged = TextPaginator.paginate(
                context = context,
                book = book,
                chapterIndex = 0,
                chapterTitle = chapters[0].title,
                rawText = ch1Text,
                config = ReaderConfig(),
                customFonts = emptyList(),
                contentWidthPx = 920,
                contentHeightPx = 1600
            )
            assertTrue("Expected >=1 page", paged.pages.isNotEmpty())
        } finally {
            tmpFile.delete()
            importedBookId?.let { id ->
                db.getBookById(id)?.let { repo.deleteBookFiles(it) }
                db.deleteBook(id)
            }
        }
    }

    @Test
    fun importsFolderFilesIntoSingleGroupInNaturalOrder() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val db = ReaderDatabase.getInstance(context)
        val importer = BookImporter(context, db)
        val repo = BookContentRepository(context, db)

        val folder = File(context.cacheDir, "测试合集_${System.currentTimeMillis()}").apply { mkdirs() }
        val importedIds = mutableListOf<String>()
        var createdGroupId: String? = null
        try {
            val f2 = File(folder, "小说第2部.txt").apply { writeText("第1章 第二部内容\n" + "正文。\n".repeat(20)) }
            val f10 = File(folder, "小说第10部.txt").apply { writeText("第1章 第十部内容\n" + "正文。\n".repeat(20)) }
            val f1 = File(folder, "小说第1部.txt").apply { writeText("第1章 第一部内容\n" + "正文。\n".repeat(20)) }

            val res = importer.importLocalFilesWithFolderGroups(listOf(f2, f10, f1), autoGroupByFolder = true)
            assertEquals(3, res.importedCount)
            assertEquals(0, res.failedCount)
            assertEquals(listOf(folder.name), res.groupNames)

            val group = db.getGroups().firstOrNull { it.name == folder.name }
            assertNotNull(group)
            createdGroupId = group!!.id

            val booksInGroup = db.getAllBooks().filter { it.groupId == group.id }
            assertEquals(3, booksInGroup.size)
            importedIds.addAll(booksInGroup.map { it.id })
        } finally {
            for (id in importedIds) {
                db.getBookById(id)?.let { repo.deleteBookFiles(it) }
                db.deleteBook(id)
            }
            createdGroupId?.let { db.deleteGroup(it) }
            folder.deleteRecursively()
        }
    }
}
