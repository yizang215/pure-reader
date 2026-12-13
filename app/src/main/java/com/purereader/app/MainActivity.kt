package com.purereader.app

import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import android.widget.Toast
import androidx.core.view.WindowCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.DocumentScanner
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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = AndroidColor.TRANSPARENT
        window.navigationBarColor = AndroidColor.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val isNightUi = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !isNightUi
            isAppearanceLightNavigationBars = !isNightUi
        }

        db = ReaderDatabase.getInstance(this)
        prefs = ReaderPreferences(this)
        importer = BookImporter(this, db)
        repo = BookContentRepository(this, db)

        handleIncomingIntent(intent)

        setContent {
            PureReaderTheme {
                PureReaderRoot(
                    appScope = lifecycleScope,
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
    appScope: CoroutineScope,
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
    var currentTab by rememberSaveable { mutableIntStateOf(0) } // 0=书架, 1=导入, 2=设置
    var selectedGroupId by rememberSaveable { mutableStateOf("__ALL__") }
    var shelfLoaded by remember { mutableStateOf(false) }
    val shelfScrollPositions = remember { mutableStateMapOf<String, Pair<Int, Int>>() }

    var books by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var groups by remember { mutableStateOf<List<BookGroupEntity>>(emptyList()) }
    var existingHashes by remember { mutableStateOf<Set<String>>(emptySet()) }

    var isImporting by remember { mutableStateOf(false) }
    var importProgressRatio by remember { mutableFloatStateOf(0f) }
    var importProgressText by remember { mutableStateOf("") }
    var importStatusBanner by remember { mutableStateOf<String?>(null) }

    var isShelfBusy by remember { mutableStateOf(false) }
    var shelfBusyMessage by remember { mutableStateOf("") }

    val isGrid by prefs.isGridBookshelf.collectAsState()
    val folderViewMode by prefs.folderViewMode.collectAsState()
    val sortMode by prefs.sortMode.collectAsState()

    fun refreshShelf() {
        appScope.launch(Dispatchers.IO) {
            val b = db.getAllBooks()
            val g = db.getGroups()
            val h = db.getAllBookHashes()
            withContext(Dispatchers.Main) {
                books = b
                groups = g
                existingHashes = h
                shelfLoaded = true
            }
        }
    }

    fun exitReader(exitedBook: BookEntity) {
        val bookGroupId = exitedBook.groupId
        if (bookGroupId.isNotBlank() && (!shelfLoaded || groups.any { it.id == bookGroupId })) {
            selectedGroupId = bookGroupId
        }
        currentTab = 0
        onSetActiveBook(null)
        refreshShelf()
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
                onExit = { exitReader(activeBook) }
            )
        } else {
            ReaderScreen(
                book = activeBook,
                db = db,
                prefs = prefs,
                repo = repo,
                volumeTurnEvents = volumeTurnEvents,
                onExit = { exitReader(activeBook) }
            )
        }
        return
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = currentTab == 0,
                    onClick = { currentTab = 0 },
                    icon = { Icon(Icons.AutoMirrored.Outlined.MenuBook, contentDescription = "书架") },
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
                    icon = { Icon(Icons.Outlined.Tune, contentDescription = "设置") },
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
                    selectedGroupId = selectedGroupId,
                    shelfLoaded = shelfLoaded,
                    scrollPositions = shelfScrollPositions,
                    isGrid = isGrid,
                    folderViewMode = folderViewMode,
                    sortMode = sortMode,
                    isBusyOperating = isShelfBusy || isImporting,
                    busyMessage = if (isShelfBusy) shelfBusyMessage else importProgressText,
                    onSelectGroupId = { selectedGroupId = it },
                    onToggleGrid = { prefs.setGridBookshelf(!isGrid) },
                    onToggleFolderView = { prefs.setFolderViewMode(!folderViewMode) },
                    onChangeSortMode = { prefs.setSortMode(it) },
                    onOpenBook = { b -> onSetActiveBook(b) },
                    onGoImport = { currentTab = 1 },
                    onCreateGroup = { name, parentId ->
                        appScope.launch(Dispatchers.IO) {
                            db.getOrCreateGroupByName(name, parentId)
                            refreshShelf()
                        }
                    },
                    onRenameGroup = { gid, newName ->
                        appScope.launch(Dispatchers.IO) {
                            db.renameGroup(gid, newName)
                            refreshShelf()
                        }
                    },
                    onDeleteGroupKeepBooks = { gid ->
                        appScope.launch(Dispatchers.IO) {
                            db.deleteGroup(gid)
                            refreshShelf()
                        }
                    },
                    onDeleteGroupWithBooks = { gid ->
                        appScope.launch(Dispatchers.IO) {
                            withContext(Dispatchers.Main) {
                                isShelfBusy = true
                                shelfBusyMessage = "正在批量移出文件夹及书籍…"
                            }
                            val deleted = db.deleteGroupAndSubtreeBooks(gid)
                            deleted.forEach { repo.deleteBookFiles(it) }
                            refreshShelf()
                            withContext(Dispatchers.Main) {
                                isShelfBusy = false
                                shelfBusyMessage = ""
                            }
                        }
                    },
                    onMoveBooksToGroup = { ids, gid ->
                        appScope.launch(Dispatchers.IO) {
                            db.updateBooksGroup(ids, gid)
                            refreshShelf()
                        }
                    },
                    onRenameBook = { book, newTitle, newAuthor ->
                        appScope.launch(Dispatchers.IO) {
                            db.updateBookMetadata(book.id, newTitle, newAuthor, book.groupId)
                            refreshShelf()
                        }
                    },
                    onDeleteBooks = { ids ->
                        appScope.launch(Dispatchers.IO) {
                            withContext(Dispatchers.Main) {
                                isShelfBusy = true
                                shelfBusyMessage = "正在移除 ${ids.size} 本书籍…"
                            }
                            val deleted = db.deleteBooksBatch(ids)
                            deleted.forEach { repo.deleteBookFiles(it) }
                            refreshShelf()
                            withContext(Dispatchers.Main) {
                                isShelfBusy = false
                                shelfBusyMessage = ""
                            }
                        }
                    }
                )
                1 -> ImportScreen(
                    existingHashes = existingHashes,
                    isImporting = isImporting,
                    importProgressRatio = importProgressRatio,
                    importProgressText = importProgressText,
                    statusBanner = importStatusBanner,
                    onClearStatusBanner = { importStatusBanner = null },
                    onImportUris = { uris ->
                        if (isImporting) return@ImportScreen
                        appScope.launch(Dispatchers.IO) {
                            withContext(Dispatchers.Main) {
                                isImporting = true
                                importProgressRatio = 0f
                                importProgressText = "正在导入 ${uris.size} 个文件…"
                                importStatusBanner = null
                            }
                            var okCount = 0
                            var dupCount = 0
                            var failCount = 0
                            var firstErr: String? = null
                            uris.forEachIndexed { idx, u ->
                                withContext(Dispatchers.Main) {
                                    importProgressRatio = (idx + 1).toFloat() / uris.size.coerceAtLeast(1)
                                    importProgressText = "正在导入 (${idx + 1}/${uris.size})…"
                                }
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
                            withContext(Dispatchers.Main) {
                                isImporting = false
                                importProgressText = ""
                                importStatusBanner = "导入完成：新增 $okCount 本，已存在跳过 $dupCount 本" +
                                    (if (failCount > 0) "，失败 $failCount 个（${firstErr ?: "未知错误"}）" else "")
                            }
                        }
                    },
                    onImportFolderTree = { treeUri, preserveHierarchy ->
                        if (isImporting) return@ImportScreen
                        appScope.launch(Dispatchers.IO) {
                            withContext(Dispatchers.Main) {
                                isImporting = true
                                importProgressRatio = 0f
                                importProgressText = "正在扫描文件夹目录树…"
                                importStatusBanner = null
                            }
                            val res = importer.importFolderTree(treeUri, preserveHierarchy) { done, total, name ->
                                if (done % 10 == 0) refreshShelf()
                                launch(Dispatchers.Main) {
                                    importProgressRatio = if (total > 0) done.toFloat() / total else 0f
                                    importProgressText = "正在导入 ($done/$total)：$name"
                                }
                            }
                            refreshShelf()
                            withContext(Dispatchers.Main) {
                                isImporting = false
                                importProgressText = ""
                                importStatusBanner = if (res.importedCount == 0 && res.duplicateCount == 0 && res.failedCount == 0) {
                                    "所选文件夹中未找到支持的电子书文件"
                                } else {
                                    val folderDesc = if (res.groupNames.isNotEmpty()) {
                                        " · 目录：${res.groupNames.joinToString("、")}"
                                    } else ""
                                    "整夹导入完成：新增 ${res.importedCount} 本，重复归类 ${res.duplicateCount} 本" +
                                        (if (res.failedCount > 0) "，失败 ${res.failedCount} 个（${res.firstError ?: "未知错误"}）" else "") +
                                        folderDesc
                                }
                            }
                        }
                    },
                    onImportLocalFiles = { files, autoGroupByFolder ->
                        if (isImporting) return@ImportScreen
                        appScope.launch(Dispatchers.IO) {
                            withContext(Dispatchers.Main) {
                                isImporting = true
                                importProgressRatio = 0f
                                importProgressText = "正在批量导入 ${files.size} 本扫描书籍…"
                                importStatusBanner = null
                            }
                            val res = importer.importLocalFilesWithFolderGroups(files, autoGroupByFolder)
                            refreshShelf()
                            withContext(Dispatchers.Main) {
                                isImporting = false
                                importProgressText = ""
                                val folderDesc = if (autoGroupByFolder && res.groupNames.isNotEmpty()) {
                                    " · 目录：${res.groupNames.joinToString("、")}"
                                } else ""
                                importStatusBanner = "批量导入完成：新增 ${res.importedCount} 本，重复归类 ${res.duplicateCount} 本" +
                                    (if (res.failedCount > 0) "，失败 ${res.failedCount} 个（${res.firstError ?: "未知错误"}）" else "") +
                                    folderDesc
                            }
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
