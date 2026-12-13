package com.purereader.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.lifecycleScope
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.BookGroupEntity
import com.purereader.app.data.prefs.ReaderPreferences
import com.purereader.app.engine.parser.BookContentRepository
import com.purereader.app.engine.parser.BookImporter
import com.purereader.app.ui.bookshelf.BookshelfScreen
import com.purereader.app.ui.importer.ImportScreen
import com.purereader.app.ui.mine.MineScreen
import com.purereader.app.ui.reader.PdfReaderScreen
import com.purereader.app.ui.reader.ReaderScreen
import com.purereader.app.ui.theme.PureReaderTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MainActivity : ComponentActivity() {

    private lateinit var db: ReaderDatabase
    private lateinit var prefs: ReaderPreferences
    private lateinit var importer: BookImporter
    private lateinit var repo: BookContentRepository

    private val volumeTurnEvents = MutableSharedFlow<Int>(extraBufferCapacity = 8)
    private var activeBookState = mutableStateOf<BookEntity?>(null)
    private var reloadTriggerState = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        db = ReaderDatabase.getInstance(this)
        prefs = ReaderPreferences(this)
        importer = BookImporter(this, db)
        repo = BookContentRepository(this, db)

        handleIncomingIntent(intent)

        setContent {
            PureReaderTheme {
                PureReaderRoot(
                    db = db,
                    prefs = prefs,
                    importer = importer,
                    repo = repo,
                    volumeTurnEvents = volumeTurnEvents,
                    activeBook = activeBookState.value,
                    reloadTrigger = reloadTriggerState.intValue,
                    onSetActiveBook = { activeBookState.value = it },
                    onRequestReload = { reloadTriggerState.intValue++ }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val dataUri: Uri = intent?.data ?: return
        if (intent.action != Intent.ACTION_VIEW) return
        lifecycleScope.launch(Dispatchers.IO) {
            val outcome = importer.importFromUri(dataUri)
            withContext(Dispatchers.Main) {
                when (outcome) {
                    is BookImporter.ImportOutcome.Imported -> {
                        reloadTriggerState.intValue++
                        activeBookState.value = outcome.book
                    }
                    is BookImporter.ImportOutcome.Duplicate -> {
                        reloadTriggerState.intValue++
                        activeBookState.value = outcome.existing
                    }
                    is BookImporter.ImportOutcome.Failed -> {
                        Toast.makeText(this@MainActivity, outcome.reason, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val bookOpen = activeBookState.value != null
        if (bookOpen && prefs.config.value.volumeKeyTurnPage) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        volumeTurnEvents.tryEmit(1)
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        volumeTurnEvents.tryEmit(-1)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }
}

@Composable
private fun PureReaderRoot(
    db: ReaderDatabase,
    prefs: ReaderPreferences,
    importer: BookImporter,
    repo: BookContentRepository,
    volumeTurnEvents: MutableSharedFlow<Int>,
    activeBook: BookEntity?,
    reloadTrigger: Int,
    onSetActiveBook: (BookEntity?) -> Unit,
    onRequestReload: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var currentTab by remember { mutableIntStateOf(0) } // 0=书架, 1=导入, 2=我的

    var books by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var groups by remember { mutableStateOf<List<BookGroupEntity>>(emptyList()) }
    var existingHashes by remember { mutableStateOf<Set<String>>(emptySet()) }

    val isGrid by prefs.isGridBookshelf.collectAsState()
    val folderViewMode by prefs.folderViewMode.collectAsState()
    val sortMode by prefs.sortMode.collectAsState()

    fun refreshShelf() {
        scope.launch(Dispatchers.IO) {
            val b = db.getAllBooks()
            val g = db.getGroups()
            val h = db.getAllBookHashes()
            withContext(Dispatchers.Main) {
                books = b
                groups = g
                existingHashes = h
            }
        }
    }

    LaunchedEffect(reloadTrigger, activeBook) {
        refreshShelf()
    }

    if (activeBook != null) {
        if (activeBook.format == BookFormat.PDF) {
            PdfReaderScreen(
                book = activeBook,
                db = db,
                volumeTurnEvents = volumeTurnEvents,
                onExit = {
                    onSetActiveBook(null)
                    refreshShelf()
                }
            )
        } else {
            ReaderScreen(
                book = activeBook,
                db = db,
                prefs = prefs,
                repo = repo,
                volumeTurnEvents = volumeTurnEvents,
                onExit = {
                    onSetActiveBook(null)
                    refreshShelf()
                }
            )
        }
        return
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.Outlined.MenuBook, contentDescription = "书架") },
                    label = { Text("书架") }
                )
                NavigationBarItem(
                    selected = currentTab == 1,
                    onClick = { currentTab = 1 },
                    icon = { Icon(Icons.Outlined.DocumentScanner, contentDescription = "导入") },
                    label = { Text("导入") }
                )
                NavigationBarItem(
                    selected = currentTab == 2,
                    onClick = { currentTab = 2 },
                    icon = { Icon(Icons.Outlined.Tune, contentDescription = "我的") },
                    label = { Text("设置") }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when (currentTab) {
                0 -> BookshelfScreen(
                    books = books,
                    groups = groups,
                    isGrid = isGrid,
                    folderViewMode = folderViewMode,
                    sortMode = sortMode,
                    onToggleGrid = { prefs.setGridBookshelf(!isGrid) },
                    onToggleFolderView = { prefs.setFolderViewMode(!folderViewMode) },
                    onChangeSortMode = { prefs.setSortMode(it) },
                    onOpenBook = { b -> onSetActiveBook(b) },
                    onGoImport = { currentTab = 1 },
                    onCreateGroup = { name ->
                        scope.launch(Dispatchers.IO) {
                            db.upsertGroup(BookGroupEntity(name = name, sortOrder = groups.size))
                            refreshShelf()
                        }
                    },
                    onRenameGroup = { gid, newName ->
                        scope.launch(Dispatchers.IO) {
                            db.renameGroup(gid, newName)
                            refreshShelf()
                        }
                    },
                    onDeleteGroup = { gid ->
                        scope.launch(Dispatchers.IO) {
                            db.deleteGroup(gid)
                            refreshShelf()
                        }
                    },
                    onMoveBooksToGroup = { ids, gid ->
                        scope.launch(Dispatchers.IO) {
                            db.updateBooksGroup(ids, gid)
                            refreshShelf()
                        }
                    },
                    onRenameBook = { book, newTitle, newAuthor ->
                        scope.launch(Dispatchers.IO) {
                            db.updateBookMetadata(book.id, newTitle, newAuthor, book.groupId)
                            refreshShelf()
                        }
                    },
                    onDeleteBooks = { ids ->
                        scope.launch(Dispatchers.IO) {
                            for (id in ids) {
                                db.getBookById(id)?.let { repo.deleteBookFiles(it) }
                                db.deleteBook(id)
                            }
                            refreshShelf()
                        }
                    }
                )
                1 -> ImportScreen(
                    existingHashes = existingHashes,
                    onImportUris = { uris ->
                        withContext(Dispatchers.IO) {
                            var okCount = 0
                            var dupCount = 0
                            var failCount = 0
                            var firstErr: String? = null
                            for (u in uris) {
                                when (val out = importer.importFromUri(u)) {
                                    is BookImporter.ImportOutcome.Imported -> okCount++
                                    is BookImporter.ImportOutcome.Duplicate -> dupCount++
                                    is BookImporter.ImportOutcome.Failed -> {
                                        failCount++
                                        if (firstErr == null) firstErr = out.reason
                                    }
                                }
                            }
                            refreshShelf()
                            "导入完成：新增 $okCount 本，已存在跳过 $dupCount 本" +
                                (if (failCount > 0) "，失败 $failCount 个（${firstErr ?: "未知错误"}）" else "")
                        }
                    },
                    onImportFolderTree = { treeUri, splitSubfolders, onProgress ->
                        withContext(Dispatchers.IO) {
                            val res = importer.importFolderTree(treeUri, splitSubfolders) { done, total, name ->
                                launch(Dispatchers.Main) {
                                    onProgress(done, total, name)
                                }
                            }
                            refreshShelf()
                            if (res.importedCount == 0 && res.duplicateCount == 0 && res.failedCount == 0) {
                                "所选文件夹中未找到支持的电子书文件"
                            } else {
                                val folderDesc = if (res.groupNames.isNotEmpty()) {
                                    " · 归入分类：${res.groupNames.joinToString("、")}"
                                } else ""
                                "整夹导入完成：新增 ${res.importedCount} 本，跳过 ${res.duplicateCount} 本" +
                                    (if (res.failedCount > 0) "，失败 ${res.failedCount} 个（${res.firstError ?: "未知错误"}）" else "") +
                                    folderDesc
                            }
                        }
                    },
                    onImportLocalFiles = { files, autoGroupByFolder ->
                        withContext(Dispatchers.IO) {
                            val res = importer.importLocalFilesWithFolderGroups(files, autoGroupByFolder)
                            refreshShelf()
                            val folderDesc = if (autoGroupByFolder && res.groupNames.isNotEmpty()) {
                                " · 已建分类：${res.groupNames.joinToString("、")}"
                            } else ""
                            "批量导入完成：新增 ${res.importedCount} 本，重复跳过 ${res.duplicateCount} 本" +
                                (if (res.failedCount > 0) "，失败 ${res.failedCount} 个（${res.firstError ?: "未知错误"}）" else "") +
                                folderDesc
                        }
                    },
                    onDoneNavigateBookshelf = { currentTab = 0 }
                )
                2 -> MineScreen(
                    db = db,
                    prefs = prefs,
                    onDataRestored = {
                        onRequestReload()
                        refreshShelf()
                    }
                )
            }
        }
    }
}
