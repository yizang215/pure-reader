package com.purereader.app.engine.backup

import android.content.Context
import android.net.Uri
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookGroupEntity
import com.purereader.app.data.model.BookmarkEntity
import com.purereader.app.data.model.ChapterRuleEntity
import com.purereader.app.data.model.PageTurnMode
import com.purereader.app.data.model.TapMode
import com.purereader.app.data.prefs.ReaderPreferences
import org.json.JSONArray
import org.json.JSONObject

object BackupManager {

    data class RestoreSummary(
        val groupsRestored: Int,
        val rulesRestored: Int,
        val bookmarksRestored: Int,
        val progressMatchedBooks: Int,
        val statsRestored: Int
    )

    fun exportToUri(
        context: Context,
        uri: Uri,
        db: ReaderDatabase,
        prefs: ReaderPreferences
    ): Boolean {
        return runCatching {
            val root = JSONObject()
            root.put("app", "PureReader")
            root.put("version", 1)
            root.put("exportedAt", System.currentTimeMillis())

            // Config
            val cfg = prefs.config.value
            val cfgJson = JSONObject().apply {
                put("themeId", cfg.themeId)
                put("customBgColor", cfg.customBgColor)
                put("customTextColor", cfg.customTextColor)
                put("useCustomColors", cfg.useCustomColors)
                put("fontSizeSp", cfg.fontSizeSp.toDouble())
                put("fontId", cfg.fontId)
                put("fontWeightBold", cfg.fontWeightBold)
                put("lineSpacingMultiplier", cfg.lineSpacingMultiplier.toDouble())
                put("paragraphSpacingDp", cfg.paragraphSpacingDp.toDouble())
                put("letterSpacingEm", cfg.letterSpacingEm.toDouble())
                put("marginHorizontalDp", cfg.marginHorizontalDp.toDouble())
                put("marginTopDp", cfg.marginTopDp.toDouble())
                put("marginBottomDp", cfg.marginBottomDp.toDouble())
                put("firstLineIndent", cfg.firstLineIndent)
                put("justifyText", cfg.justifyText)
                put("pageTurnMode", cfg.pageTurnMode.name)
                put("tapMode", cfg.tapMode.name)
                put("volumeKeyTurnPage", cfg.volumeKeyTurnPage)
                put("keepScreenOn", cfg.keepScreenOn)
                put("fullScreenImmersive", cfg.fullScreenImmersive)
                put("showHeaderFooter", cfg.showHeaderFooter)
            }
            root.put("config", cfgJson)

            // Groups
            val groupsArr = JSONArray()
            for (g in db.getGroups()) {
                groupsArr.put(JSONObject().apply {
                    put("id", g.id)
                    put("name", g.name)
                    put("sortOrder", g.sortOrder)
                    put("parentId", g.parentId)
                })
            }
            root.put("groups", groupsArr)

            // Book progress keyed by fileHash
            val booksArr = JSONArray()
            for (b in db.getAllBooks()) {
                booksArr.put(JSONObject().apply {
                    put("fileHash", b.fileHash)
                    put("title", b.title)
                    put("groupId", b.groupId)
                    put("currentChapterIndex", b.currentChapterIndex)
                    put("currentCharOffset", b.currentCharOffset)
                    put("currentPdfPage", b.currentPdfPage)
                    put("progressPercent", b.progressPercent.toDouble())
                    put("lastReadAt", b.lastReadAt)
                })
            }
            root.put("books", booksArr)

            // Bookmarks (matched via book fileHash)
            val bookHashMap = db.getAllBooks().associateBy({ it.id }, { it.fileHash })
            val bmArr = JSONArray()
            for (bm in db.getAllBookmarks()) {
                val hash = bookHashMap[bm.bookId] ?: continue
                bmArr.put(JSONObject().apply {
                    put("id", bm.id)
                    put("bookHash", hash)
                    put("chapterIndex", bm.chapterIndex)
                    put("chapterTitle", bm.chapterTitle)
                    put("charOffset", bm.charOffset)
                    put("pdfPage", bm.pdfPage)
                    put("snippet", bm.snippet)
                    put("createdAt", bm.createdAt)
                })
            }
            root.put("bookmarks", bmArr)

            // Custom chapter rules
            val rulesArr = JSONArray()
            for (r in db.getChapterRules()) {
                rulesArr.put(JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("regexPattern", r.regexPattern)
                    put("enabled", r.enabled)
                    put("isBuiltin", r.isBuiltin)
                    put("example", r.example)
                })
            }
            root.put("chapterRules", rulesArr)

            // Reading stats
            val statsArr = JSONArray()
            for (st in db.getAllReadingStats()) {
                statsArr.put(JSONObject().apply {
                    put("dateStr", st.dateStr)
                    put("totalSeconds", st.totalSeconds)
                })
            }
            root.put("readingStats", statsArr)

            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(root.toString(2).toByteArray(Charsets.UTF_8))
            } ?: return false
            true
        }.getOrDefault(false)
    }

    fun restoreFromUri(
        context: Context,
        uri: Uri,
        db: ReaderDatabase,
        prefs: ReaderPreferences
    ): RestoreSummary? {
        return runCatching {
            val jsonText = context.contentResolver.openInputStream(uri)?.use {
                it.readBytes().toString(Charsets.UTF_8)
            } ?: return null
            val root = JSONObject(jsonText)

            root.optJSONObject("config")?.let { c ->
                prefs.updateConfig { cur ->
                    cur.copy(
                        themeId = c.optString("themeId", cur.themeId),
                        customBgColor = c.optLong("customBgColor", cur.customBgColor),
                        customTextColor = c.optLong("customTextColor", cur.customTextColor),
                        useCustomColors = c.optBoolean("useCustomColors", cur.useCustomColors),
                        fontSizeSp = c.optDouble("fontSizeSp", cur.fontSizeSp.toDouble()).toFloat(),
                        fontId = c.optString("fontId", cur.fontId),
                        fontWeightBold = c.optBoolean("fontWeightBold", cur.fontWeightBold),
                        lineSpacingMultiplier = c.optDouble("lineSpacingMultiplier", cur.lineSpacingMultiplier.toDouble()).toFloat(),
                        paragraphSpacingDp = c.optDouble("paragraphSpacingDp", cur.paragraphSpacingDp.toDouble()).toFloat(),
                        letterSpacingEm = c.optDouble("letterSpacingEm", cur.letterSpacingEm.toDouble()).toFloat(),
                        marginHorizontalDp = c.optDouble("marginHorizontalDp", cur.marginHorizontalDp.toDouble()).toFloat(),
                        marginTopDp = c.optDouble("marginTopDp", cur.marginTopDp.toDouble()).toFloat(),
                        marginBottomDp = c.optDouble("marginBottomDp", cur.marginBottomDp.toDouble()).toFloat(),
                        firstLineIndent = c.optBoolean("firstLineIndent", cur.firstLineIndent),
                        justifyText = c.optBoolean("justifyText", cur.justifyText),
                        pageTurnMode = PageTurnMode.fromStorage(c.optString("pageTurnMode", cur.pageTurnMode.name)),
                        tapMode = TapMode.fromStorage(c.optString("tapMode", cur.tapMode.name)),
                        volumeKeyTurnPage = c.optBoolean("volumeKeyTurnPage", cur.volumeKeyTurnPage),
                        keepScreenOn = c.optBoolean("keepScreenOn", cur.keepScreenOn),
                        fullScreenImmersive = c.optBoolean("fullScreenImmersive", cur.fullScreenImmersive),
                        showHeaderFooter = c.optBoolean("showHeaderFooter", cur.showHeaderFooter)
                    )
                }
            }

            var groupsCount = 0
            root.optJSONArray("groups")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.upsertGroup(
                        BookGroupEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            sortOrder = o.optInt("sortOrder", i),
                            parentId = o.optString("parentId", "")
                        )
                    )
                    groupsCount++
                }
            }

            var rulesCount = 0
            root.optJSONArray("chapterRules")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.upsertChapterRule(
                        ChapterRuleEntity(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            regexPattern = o.getString("regexPattern"),
                            enabled = o.optBoolean("enabled", true),
                            isBuiltin = o.optBoolean("isBuiltin", false),
                            example = o.optString("example", "")
                        )
                    )
                    rulesCount++
                }
            }

            var matchedBooks = 0
            val hashToBook = db.getAllBooks().associateBy { it.fileHash }
            root.optJSONArray("books")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val hash = o.optString("fileHash")
                    val target = hashToBook[hash] ?: continue
                    db.updateBookMetadata(
                        target.id,
                        o.optString("title", target.title),
                        target.author,
                        o.optString("groupId", target.groupId)
                    )
                    db.updateBookProgress(
                        bookId = target.id,
                        chapterIndex = o.optInt("currentChapterIndex", target.currentChapterIndex),
                        charOffset = o.optInt("currentCharOffset", target.currentCharOffset),
                        pdfPage = o.optInt("currentPdfPage", target.currentPdfPage),
                        progressPercent = o.optDouble("progressPercent", target.progressPercent.toDouble()).toFloat(),
                        lastReadAt = o.optLong("lastReadAt", target.lastReadAt)
                    )
                    matchedBooks++
                }
            }

            var bookmarksCount = 0
            root.optJSONArray("bookmarks")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val hash = o.optString("bookHash")
                    val target = hashToBook[hash] ?: continue
                    db.insertBookmark(
                        BookmarkEntity(
                            id = o.getString("id"),
                            bookId = target.id,
                            chapterIndex = o.getInt("chapterIndex"),
                            chapterTitle = o.getString("chapterTitle"),
                            charOffset = o.getInt("charOffset"),
                            pdfPage = o.optInt("pdfPage", 0),
                            snippet = o.getString("snippet"),
                            createdAt = o.optLong("createdAt", System.currentTimeMillis())
                        )
                    )
                    bookmarksCount++
                }
            }

            var statsCount = 0
            root.optJSONArray("readingStats")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    db.upsertReadingStat(o.getString("dateStr"), o.getLong("totalSeconds"))
                    statsCount++
                }
            }

            RestoreSummary(groupsCount, rulesCount, bookmarksCount, matchedBooks, statsCount)
        }.getOrNull()
    }
}
