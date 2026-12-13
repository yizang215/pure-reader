package com.purereader.app.ui.bookshelf

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.DriveFileMove
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purereader.app.data.model.BookEntity
import com.purereader.app.data.model.BookFormat
import com.purereader.app.data.model.BookGroupEntity
import com.purereader.app.data.model.BookshelfSortMode
import com.purereader.app.engine.parser.NaturalSortComparator
import java.io.File
import java.util.Locale

private object CoverBitmapCache {
    private val cache = object : LruCache<String, Bitmap>(64) {}

    fun getOrLoad(path: String): Bitmap? {
        if (path.isBlank()) return null
        cache.get(path)?.let { return it }
        val f = File(path)
        if (!f.exists()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            while (bounds.outWidth / sample > 300 || bounds.outHeight / sample > 420) {
                sample *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            val bmp = BitmapFactory.decodeFile(path, opts)
            if (bmp != null) cache.put(path, bmp)
            bmp
        }.getOrNull()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    books: List<BookEntity>,
    groups: List<BookGroupEntity>,
    selectedGroupId: String,
    shelfLoaded: Boolean,
    scrollPositions: MutableMap<String, Pair<Int, Int>>,
    isGrid: Boolean,
    folderViewMode: Boolean,
    sortMode: BookshelfSortMode,
    isBusyOperating: Boolean,
    busyMessage: String,
    onSelectGroupId: (String) -> Unit,
    onToggleGrid: () -> Unit,
    onToggleFolderView: () -> Unit,
    onChangeSortMode: (BookshelfSortMode) -> Unit,
    onOpenBook: (BookEntity) -> Unit,
    onGoImport: () -> Unit,
    onCreateGroup: (name: String, parentId: String) -> Unit,
    onRenameGroup: (groupId: String, newName: String) -> Unit,
    onDeleteGroupKeepBooks: (groupId: String) -> Unit,
    onDeleteGroupWithBooks: (groupId: String) -> Unit,
    onMoveBooksToGroup: (bookIds: List<String>, groupId: String) -> Unit,
    onRenameBook: (BookEntity, String, String) -> Unit,
    onDeleteBooks: (List<String>) -> Unit
) {
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortMenuOpen by remember { mutableStateOf(false) }

    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf(setOf<String>()) }

    var createGroupParentId by remember { mutableStateOf<String?>(null) }
    var newGroupName by remember { mutableStateOf("") }
    var manageGroupTarget by remember { mutableStateOf<BookGroupEntity?>(null) }

    var showMoveGroupDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf<BookEntity?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val initialPos = remember { scrollPositions[selectedGroupId] ?: (0 to 0) }
    val gridState = rememberLazyGridState(
        initialFirstVisibleItemIndex = initialPos.first,
        initialFirstVisibleItemScrollOffset = initialPos.second
    )
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = initialPos.first,
        initialFirstVisibleItemScrollOffset = initialPos.second
    )
    val latestGroupId by rememberUpdatedState(selectedGroupId)
    val latestIsGrid by rememberUpdatedState(isGrid)

    fun saveCurrentScroll() {
        val pos = if (latestIsGrid) {
            gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
        } else {
            listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
        scrollPositions[latestGroupId] = pos
    }

    fun navigateToGroup(targetId: String) {
        if (targetId != selectedGroupId) {
            saveCurrentScroll()
            onSelectGroupId(targetId)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            saveCurrentScroll()
        }
    }

    fun sortBooks(list: List<BookEntity>): List<BookEntity> = when (sortMode) {
        BookshelfSortMode.RECENT_READ -> list.sortedWith { a, b ->
            val cmpRead = b.lastReadAt.compareTo(a.lastReadAt)
            if (cmpRead != 0) cmpRead
            else NaturalSortComparator.compare(a.title, b.title)
        }
        BookshelfSortMode.ADDED_TIME -> list.sortedByDescending { it.addedAt }
        BookshelfSortMode.TITLE -> list.sortedWith { a, b ->
            NaturalSortComparator.compare(a.title, b.title)
        }
        BookshelfSortMode.PROGRESS -> list.sortedByDescending { it.progressPercent }
    }

    // 树索引结构一次性预计算
    val groupMap = remember(groups) { groups.associateBy { it.id } }
    val childrenGroupsByParent = remember(groups) {
        groups.groupBy { it.parentId }.mapValues { (_, list) ->
            list.sortedWith { a, b -> NaturalSortComparator.compare(a.name, b.name) }
        }
    }
    val directBooksByGroup = remember(books, groupMap, sortMode) {
        books.groupBy { if (it.groupId.isBlank() || it.groupId !in groupMap) "" else it.groupId }
            .mapValues { (_, list) -> sortBooks(list) }
    }

    // 若当前选中的文件夹被外部删除/解散，安全回退到顶层
    LaunchedEffect(shelfLoaded, groups, selectedGroupId) {
        if (shelfLoaded && selectedGroupId != "__ALL__" && selectedGroupId != "__UNGROUPED__" && selectedGroupId !in groupMap) {
            navigateToGroup("__ALL__")
        }
    }

    val subtreeBooksCache = remember(books, groups, sortMode) {
        val memo = HashMap<String, List<BookEntity>>()
        fun compute(gid: String, visited: MutableSet<String>): List<BookEntity> {
            memo[gid]?.let { return it }
            if (!visited.add(gid)) return emptyList()
            val list = ArrayList<BookEntity>()
            directBooksByGroup[gid]?.let { list.addAll(it) }
            childrenGroupsByParent[gid]?.forEach { child ->
                list.addAll(compute(child.id, visited))
            }
            val sorted = sortBooks(list)
            memo[gid] = sorted
            return sorted
        }
        groups.forEach { g -> compute(g.id, HashSet()) }
        memo
    }

    val subtreeSubfolderCountCache = remember(groups) {
        val memo = HashMap<String, Int>()
        fun countSub(gid: String, visited: MutableSet<String>): Int {
            memo[gid]?.let { return it }
            if (!visited.add(gid)) return 0
            val children = childrenGroupsByParent[gid].orEmpty()
            var total = children.size
            for (c in children) total += countSub(c.id, visited)
            memo[gid] = total
            return total
        }
        groups.forEach { g -> countSub(g.id, HashSet()) }
        memo
    }

    // 扁平缩进文件夹列表（用于移动分组弹窗）
    val indentedFolderPaths = remember(groups, childrenGroupsByParent) {
        val out = mutableListOf<Pair<BookGroupEntity, String>>()
        fun dfs(parentId: String, prefix: String, visited: MutableSet<String>) {
            childrenGroupsByParent[parentId]?.forEach { g ->
                if (visited.add(g.id)) {
                    val full = if (prefix.isEmpty()) g.name else "$prefix / ${g.name}"
                    out.add(g to full)
                    dfs(g.id, full, visited)
                }
            }
        }
        dfs("", "", HashSet())
        out
    }

    val currentActiveGroup = groupMap[selectedGroupId]
    val breadcrumbs = remember(currentActiveGroup, groupMap) {
        val chain = mutableListOf<BookGroupEntity>()
        var cur = currentActiveGroup
        val seen = HashSet<String>()
        while (cur != null && seen.add(cur.id)) {
            chain.add(cur)
            cur = if (cur.parentId.isNotBlank()) groupMap[cur.parentId] else null
        }
        chain.reversed()
    }

    // 计算当前视图中需要展示的文件夹列表和书籍列表
    val isSearching = searchQuery.isNotBlank()
    val visibleSubfolders: List<Pair<BookGroupEntity, List<BookEntity>>> = remember(
        selectedGroupId, folderViewMode, isSearching, multiSelectMode, childrenGroupsByParent, subtreeBooksCache
    ) {
        if (isSearching || multiSelectMode) {
            emptyList()
        } else if (selectedGroupId == "__ALL__" && folderViewMode) {
            childrenGroupsByParent[""].orEmpty().mapNotNull { g ->
                val subBooks = subtreeBooksCache[g.id].orEmpty()
                val subFolders = subtreeSubfolderCountCache[g.id] ?: 0
                if (subBooks.isEmpty() && subFolders == 0) null else g to subBooks
            }
        } else if (currentActiveGroup != null) {
            childrenGroupsByParent[currentActiveGroup.id].orEmpty().map { g ->
                g to subtreeBooksCache[g.id].orEmpty()
            }
        } else {
            emptyList()
        }
    }

    val visibleBooks: List<BookEntity> = remember(
        books, selectedGroupId, folderViewMode, searchQuery, sortMode, directBooksByGroup, subtreeBooksCache
    ) {
        val base = when {
            isSearching -> {
                val scopeBooks = when (selectedGroupId) {
                    "__ALL__" -> books
                    "__UNGROUPED__" -> directBooksByGroup[""].orEmpty()
                    else -> subtreeBooksCache[selectedGroupId].orEmpty()
                }
                val q = searchQuery.trim().lowercase()
                sortBooks(scopeBooks.filter {
                    it.title.lowercase().contains(q) || it.author.lowercase().contains(q)
                })
            }
            selectedGroupId == "__ALL__" -> {
                if (folderViewMode && visibleSubfolders.isNotEmpty()) {
                    directBooksByGroup[""].orEmpty()
                } else {
                    sortBooks(books)
                }
            }
            selectedGroupId == "__UNGROUPED__" -> directBooksByGroup[""].orEmpty()
            else -> directBooksByGroup[selectedGroupId].orEmpty()
        }
        base
    }

    // 切换目录/视图模式/搜索词时恢复或回到顶部，从阅读器返回时不重置已有滚动位置
    var prevScrollKey by remember { mutableStateOf(Triple(selectedGroupId, folderViewMode, searchQuery)) }
    var prevGridFlag by remember { mutableStateOf(isGrid) }
    LaunchedEffect(selectedGroupId, isGrid, folderViewMode, searchQuery) {
        val curKey = Triple(selectedGroupId, folderViewMode, searchQuery)
        if (curKey != prevScrollKey || isGrid != prevGridFlag) {
            val targetPos = if (curKey.first == prevScrollKey.first && curKey.second == prevScrollKey.second && curKey.third != prevScrollKey.third) {
                0 to 0
            } else if (curKey.second != prevScrollKey.second) {
                0 to 0
            } else {
                scrollPositions[selectedGroupId] ?: (0 to 0)
            }
            prevScrollKey = curKey
            prevGridFlag = isGrid
            if (isGrid) {
                gridState.scrollToItem(targetPos.first, targetPos.second)
            } else {
                listState.scrollToItem(targetPos.first, targetPos.second)
            }
        }
    }

    BackHandler(enabled = multiSelectMode || selectedGroupId != "__ALL__") {
        when {
            multiSelectMode -> {
                multiSelectMode = false
                selectedBookIds = emptySet()
            }
            currentActiveGroup != null -> {
                navigateToGroup(currentActiveGroup.parentId.ifBlank { "__ALL__" })
            }
            else -> {
                navigateToGroup("__ALL__")
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (multiSelectMode) {
                TopAppBar(
                    title = { Text("已选 ${selectedBookIds.size} 本") },
                    navigationIcon = {
                        IconButton(onClick = {
                            multiSelectMode = false
                            selectedBookIds = emptySet()
                        }) {
                            Icon(Icons.Outlined.Close, contentDescription = "取消多选")
                        }
                    },
                    actions = {
                        TextButton(onClick = {
                            val allIds = visibleBooks.map { it.id }.toSet()
                            selectedBookIds = if (allIds.isNotEmpty() && selectedBookIds.containsAll(allIds)) {
                                emptySet()
                            } else {
                                allIds
                            }
                        }) {
                            val allIds = visibleBooks.map { it.id }.toSet()
                            Text(if (allIds.isNotEmpty() && selectedBookIds.containsAll(allIds)) "全不选" else "全选")
                        }
                        if (selectedBookIds.size == 1) {
                            IconButton(onClick = {
                                val target = books.firstOrNull { it.id == selectedBookIds.first() }
                                if (target != null) showRenameDialog = target
                            }) {
                                Icon(Icons.Outlined.Edit, contentDescription = "重命名")
                            }
                        }
                        IconButton(
                            enabled = selectedBookIds.isNotEmpty(),
                            onClick = { showMoveGroupDialog = true }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.DriveFileMove, contentDescription = "移动分组")
                        }
                        IconButton(
                            enabled = selectedBookIds.isNotEmpty() && !isBusyOperating,
                            onClick = { showDeleteConfirm = true }
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "删除")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
            } else {
                TopAppBar(
                    title = {
                        Column {
                            Text("清阅书架", fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                            Text(
                                "共 ${books.size} 本本地书籍 · ${groups.size} 个文件夹",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    actions = {
                        IconButton(onClick = { searchVisible = !searchVisible }) {
                            Icon(Icons.Outlined.Search, contentDescription = "搜索书架")
                        }
                        IconButton(onClick = onToggleFolderView) {
                            Icon(
                                if (folderViewMode) Icons.Outlined.FolderOpen else Icons.Outlined.Folder,
                                contentDescription = if (folderViewMode) "切换平铺视图" else "切换文件夹视图",
                                tint = if (folderViewMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(onClick = onToggleGrid) {
                            Icon(
                                if (isGrid) Icons.AutoMirrored.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "切换视图"
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.AutoMirrored.Outlined.Sort, contentDescription = "排序方式")
                            }
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false }
                            ) {
                                BookshelfSortMode.entries.forEach { m ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                if (m == sortMode) "✓ ${m.label}" else "   ${m.label}",
                                                fontWeight = if (m == sortMode) FontWeight.Bold else FontWeight.Normal
                                            )
                                        },
                                        onClick = {
                                            onChangeSortMode(m)
                                            sortMenuOpen = false
                                        }
                                    )
                                }
                            }
                        }
                        IconButton(onClick = onGoImport) {
                            Icon(Icons.Outlined.Add, contentDescription = "导入书籍")
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isBusyOperating) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                if (busyMessage.isNotBlank()) {
                    Text(
                        text = busyMessage,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
            }

            if (searchVisible) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("按书名或作者搜索…") },
                    singleLine = true,
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Outlined.Close, contentDescription = "清除")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                )
            }

            // 顶层分类筛选芯片栏（LazyRow 避免大量分组引发测量溢出）
            val topLevelGroups = childrenGroupsByParent[""].orEmpty()
            val ungroupedCount = directBooksByGroup[""]?.size ?: 0
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item(key = "__ALL__") {
                    FilterChip(
                        selected = selectedGroupId == "__ALL__",
                        onClick = { navigateToGroup("__ALL__") },
                        label = { Text("全部 (${books.size})") }
                    )
                }
                item(key = "__UNGROUPED__") {
                    FilterChip(
                        selected = selectedGroupId == "__UNGROUPED__",
                        onClick = { navigateToGroup("__UNGROUPED__") },
                        label = { Text("未分组 ($ungroupedCount)") }
                    )
                }
                items(topLevelGroups, key = { it.id }) { g ->
                    val cnt = subtreeBooksCache[g.id]?.size ?: 0
                    val isAncestorOrSelf = breadcrumbs.any { it.id == g.id }
                    FilterChip(
                        selected = isAncestorOrSelf,
                        onClick = { navigateToGroup(g.id) },
                        label = { Text("${g.name} ($cnt)") }
                    )
                }
                item(key = "__ADD_GROUP__") {
                    IconButton(
                        onClick = { createGroupParentId = currentActiveGroup?.id ?: "" },
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            Icons.Outlined.CreateNewFolder,
                            contentDescription = "新建文件夹",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // 面包屑导航栏（当进入任意文件夹时展示完整层级路径）
            if (currentActiveGroup != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = {
                                navigateToGroup(currentActiveGroup.parentId.ifBlank { "__ALL__" })
                            },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "返回上级",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .horizontalScroll(rememberScrollState()),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "书架",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(4.dp))
                                    .clickable { navigateToGroup("__ALL__") }
                                    .padding(horizontal = 4.dp, vertical = 2.dp)
                            )
                            breadcrumbs.forEachIndexed { idx, crumb ->
                                Icon(
                                    Icons.Outlined.ChevronRight,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                val isLast = idx == breadcrumbs.lastIndex
                                Text(
                                    text = crumb.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = if (isLast) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isLast) MaterialTheme.colorScheme.onSurface
                                    else MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .clickable(enabled = !isLast) { navigateToGroup(crumb.id) }
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                )
                            }
                        }
                        IconButton(
                            onClick = { createGroupParentId = currentActiveGroup.id },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.CreateNewFolder, contentDescription = "新建子文件夹", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = { manageGroupTarget = currentActiveGroup },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "管理文件夹", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (visibleSubfolders.isEmpty() && visibleBooks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Outlined.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (books.isEmpty()) "书架还没有书籍" else "当前文件夹下没有书籍",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "支持整文件夹嵌套导入，或一键扫描 TXT / EPUB / PDF / MD / HTML / FB2",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(20.dp))
                        Button(onClick = onGoImport) {
                            Icon(Icons.Outlined.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("去导入书籍")
                        }
                    }
                }
            } else if (isGrid) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleSubfolders, key = { "folder_${it.first.id}" }) { (group, subBooks) ->
                        FolderGridCard(
                            group = group,
                            books = subBooks,
                            subfolderCount = subtreeSubfolderCountCache[group.id] ?: 0,
                            onClick = { navigateToGroup(group.id) },
                            onLongClick = { manageGroupTarget = group }
                        )
                    }
                    items(visibleBooks, key = { it.id }) { book ->
                        val selected = book.id in selectedBookIds
                        BookGridCard(
                            book = book,
                            multiSelectMode = multiSelectMode,
                            selected = selected,
                            onClick = {
                                if (multiSelectMode) {
                                    selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                } else {
                                    saveCurrentScroll()
                                    onOpenBook(book)
                                }
                            },
                            onLongClick = {
                                multiSelectMode = true
                                selectedBookIds = selectedBookIds + book.id
                            }
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }, key = "__FOOTER__") {
                        Text(
                            text = "— 本级共 ${visibleSubfolders.size} 个文件夹 · ${visibleBooks.size} 本直属书籍 —",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(visibleSubfolders, key = { "folder_list_${it.first.id}" }) { (group, subBooks) ->
                        FolderListCard(
                            group = group,
                            books = subBooks,
                            subfolderCount = subtreeSubfolderCountCache[group.id] ?: 0,
                            onClick = { navigateToGroup(group.id) },
                            onLongClick = { manageGroupTarget = group }
                        )
                    }
                    items(visibleBooks, key = { it.id }) { book ->
                        val selected = book.id in selectedBookIds
                        BookListCard(
                            book = book,
                            multiSelectMode = multiSelectMode,
                            selected = selected,
                            onClick = {
                                if (multiSelectMode) {
                                    selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                } else {
                                    saveCurrentScroll()
                                    onOpenBook(book)
                                }
                            },
                            onLongClick = {
                                multiSelectMode = true
                                selectedBookIds = selectedBookIds + book.id
                            }
                        )
                    }
                    item(key = "__FOOTER__") {
                        Text(
                            text = "— 本级共 ${visibleSubfolders.size} 个文件夹 · ${visibleBooks.size} 本直属书籍 —",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp)
                        )
                    }
                }
            }
        }
    }

    createGroupParentId?.let { parentId ->
        val parentName = groupMap[parentId]?.name
        AlertDialog(
            onDismissRequest = { createGroupParentId = null },
            title = {
                Text(if (parentName != null) "在「$parentName」下新建子文件夹" else "新建书架文件夹")
            },
            text = {
                OutlinedTextField(
                    value = newGroupName,
                    onValueChange = { newGroupName = it },
                    label = { Text("文件夹名称") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newGroupName.isNotBlank(),
                    onClick = {
                        onCreateGroup(newGroupName.trim(), parentId)
                        newGroupName = ""
                        createGroupParentId = null
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { createGroupParentId = null }) { Text("取消") }
            }
        )
    }

    if (showMoveGroupDialog) {
        AlertDialog(
            onDismissRequest = { showMoveGroupDialog = false },
            title = { Text("移动 ${selectedBookIds.size} 本书到文件夹") },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                ) {
                    item(key = "__ROOT__") {
                        TextButton(
                            onClick = {
                                onMoveBooksToGroup(selectedBookIds.toList(), "")
                                showMoveGroupDialog = false
                                multiSelectMode = false
                                selectedBookIds = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("未分组（书架顶层）", modifier = Modifier.fillMaxWidth())
                        }
                        HorizontalDivider(thickness = 0.5.dp)
                    }
                    items(indentedFolderPaths, key = { it.first.id }) { (g, pathLabel) ->
                        TextButton(
                            onClick = {
                                onMoveBooksToGroup(selectedBookIds.toList(), g.id)
                                showMoveGroupDialog = false
                                multiSelectMode = false
                                selectedBookIds = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                pathLabel,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMoveGroupDialog = false }) { Text("取消") }
            }
        )
    }

    showRenameDialog?.let { target ->
        var titleInput by remember(target.id) { mutableStateOf(target.title) }
        var authorInput by remember(target.id) { mutableStateOf(target.author) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = null },
            title = { Text("编辑书籍信息") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = titleInput,
                        onValueChange = { titleInput = it },
                        label = { Text("书名") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = authorInput,
                        onValueChange = { authorInput = it },
                        label = { Text("作者（可选）") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = titleInput.isNotBlank(),
                    onClick = {
                        onRenameBook(target, titleInput.trim(), authorInput.trim())
                        showRenameDialog = null
                        multiSelectMode = false
                        selectedBookIds = emptySet()
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = null }) { Text("取消") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("批量移除书籍") },
            text = { Text("确定从书架移除选中的 ${selectedBookIds.size} 本书籍吗？（不会删除你手机原目录中的源文件）") },
            confirmButton = {
                TextButton(onClick = {
                    val toDelete = selectedBookIds.toList()
                    showDeleteConfirm = false
                    multiSelectMode = false
                    selectedBookIds = emptySet()
                    onDeleteBooks(toDelete)
                }) {
                    Text("确认移除 (${selectedBookIds.size})", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    manageGroupTarget?.let { targetGroup ->
        var groupNameInput by remember(targetGroup.id) { mutableStateOf(targetGroup.name) }
        var confirmDeleteTree by remember(targetGroup.id) { mutableStateOf(false) }
        val totalInSubtree = subtreeBooksCache[targetGroup.id]?.size ?: 0
        val subFolderCnt = subtreeSubfolderCountCache[targetGroup.id] ?: 0

        AlertDialog(
            onDismissRequest = { manageGroupTarget = null },
            title = { Text("管理文件夹「${targetGroup.name}」") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = groupNameInput,
                        onValueChange = { groupNameInput = it },
                        label = { Text("文件夹名称") },
                        singleLine = true
                    )
                    Text(
                        "内含 $subFolderCnt 个子文件夹，共 $totalInSubtree 本书。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            onDeleteGroupKeepBooks(targetGroup.id)
                            if (selectedGroupId == targetGroup.id) {
                                navigateToGroup(targetGroup.parentId.ifBlank { "__ALL__" })
                            }
                            manageGroupTarget = null
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("仅解散此夹（书籍与子夹上移至上级）", fontSize = 12.sp)
                    }
                    if (!confirmDeleteTree) {
                        OutlinedButton(
                            onClick = { confirmDeleteTree = true },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                "连同内部所有子夹与 $totalInSubtree 本书一并移出书架",
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 12.sp
                            )
                        }
                    } else {
                        Button(
                            onClick = {
                                onDeleteGroupWithBooks(targetGroup.id)
                                if (selectedGroupId == targetGroup.id) {
                                    navigateToGroup(targetGroup.parentId.ifBlank { "__ALL__" })
                                }
                                manageGroupTarget = null
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("再次点击确认移出全部 $totalInSubtree 本书")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = groupNameInput.isNotBlank(),
                    onClick = {
                        onRenameGroup(targetGroup.id, groupNameInput.trim())
                        manageGroupTarget = null
                    }
                ) { Text("保存新名称") }
            },
            dismissButton = {
                TextButton(onClick = { manageGroupTarget = null }) { Text("关闭") }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderGridCard(
    group: BookGroupEntity,
    books: List<BookEntity>,
    subfolderCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val previews = books.take(4)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0xFFEAE3D7))
                .border(1.dp, Color(0xFFBCA992).copy(alpha = 0.6f), RoundedCornerShape(10.dp))
                .padding(7.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                for (rowIdx in 0 until 2) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        for (colIdx in 0 until 2) {
                            val b = previews.getOrNull(rowIdx * 2 + colIdx)
                            val thumbBmp = remember(b?.coverPath) {
                                b?.coverPath?.let { CoverBitmapCache.getOrLoad(it) }
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (b != null) Color(0xFF957456)
                                        else Color(0xFFF6F1E8).copy(alpha = 0.7f)
                                    )
                            ) {
                                if (thumbBmp != null) {
                                    Image(
                                        bitmap = thumbBmp.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else if (b != null) {
                                    Text(
                                        text = b.title,
                                        color = Color(0xFFFCF7EE),
                                        fontSize = 7.sp,
                                        lineHeight = 9.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.9f),
                shape = RoundedCornerShape(6.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(2.dp)
            ) {
                Text(
                    text = "${books.size}本",
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Outlined.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = group.name,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(2.dp))
        Text(
            text = if (subfolderCount > 0) "含 $subfolderCount 个子夹 · ${books.size} 本" else "文件夹 · 共 ${books.size} 本",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderListCard(
    group: BookGroupEntity,
    books: List<BookEntity>,
    subfolderCount: Int,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = 2.dp,
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.size(56.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Outlined.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val prefix = if (subfolderCount > 0) "$subfolderCount 个子夹 · " else ""
                val sampleNames = books.take(3).joinToString("、") { it.title }
                Text(
                    text = "${prefix}共 ${books.size} 本" + if (sampleNames.isNotEmpty()) " · $sampleNames" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookGridCard(
    book: BookEntity,
    multiSelectMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(2.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(RoundedCornerShape(8.dp))
                .then(
                    if (selected) Modifier.border(2.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
                    else Modifier.border(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                )
        ) {
            BookCoverArt(book = book, modifier = Modifier.fillMaxSize())

            Surface(
                color = Color(0x73302014),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
            ) {
                Text(
                    text = book.format.label,
                    color = Color(0xFFFAF4EB),
                    fontSize = 10.sp,
                    modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }

            if (multiSelectMode) {
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .size(22.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = book.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(2.dp))
        val progressTxt = if (book.format == BookFormat.PDF && book.totalPdfPages > 0) {
            "${book.currentPdfPage + 1}/${book.totalPdfPages}页"
        } else {
            String.format(Locale.US, "%.1f%%", book.progressPercent)
        }
        Text(
            text = if (book.lastReadAt == 0L) "未读 · ${book.totalChapters}章" else "已读 $progressTxt",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookListCard(
    book: BookEntity,
    multiSelectMode: Boolean,
    selected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        tonalElevation = if (selected) 4.dp else 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (selected) Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
                else Modifier
            )
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .height(78.dp)
                    .clip(RoundedCornerShape(6.dp))
            ) {
                BookCoverArt(book = book, modifier = Modifier.fillMaxSize())
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = book.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(4.dp)
                    ) {
                        Text(
                            text = book.format.label,
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = listOfNotNull(
                        book.author.takeIf { it.isNotBlank() },
                        if (book.format == BookFormat.PDF) "${book.totalPdfPages} 页" else "${book.totalChapters} 章",
                        formatFileSize(book.fileSize)
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (book.progressPercent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = if (book.lastReadAt == 0L) "尚未开始阅读"
                    else String.format(Locale.US, "阅读进度 %.1f%%", book.progressPercent),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (multiSelectMode) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Outlined.CheckCircle,
                    contentDescription = null,
                    tint = if (selected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                )
            }
        }
    }
}

@Composable
fun BookCoverArt(book: BookEntity, modifier: Modifier = Modifier) {
    val coverBitmap = remember(book.coverPath) {
        CoverBitmapCache.getOrLoad(book.coverPath)
    }

    if (coverBitmap != null) {
        Image(
            bitmap = coverBitmap.asImageBitmap(),
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        // 统一素雅暖木色封面（无真实封面时保持整洁书脊感）
        Box(
            modifier = modifier.background(
                Brush.verticalGradient(
                    colors = listOf(Color(0xFF9C7B5C), Color(0xFF846448))
                )
            )
        ) {
            // 左侧深胡桃木书脊压痕
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(9.dp)
                    .background(Color(0xFF6B4F37))
            )
            // 内页精致细线框
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 13.dp, end = 6.dp, top = 7.dp, bottom = 7.dp)
                    .border(0.6.dp, Color(0x38F6EBD8), RoundedCornerShape(3.dp))
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 18.dp, end = 12.dp, top = 16.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = book.title,
                    color = Color(0xFFFCF7EE),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 18.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        color = Color(0xFFE7D8C2),
                        fontSize = 10.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

fun formatFileSize(bytes: Long): String {
    return when {
        bytes < 1024 -> "${bytes}B"
        bytes < 1024 * 1024 -> "${bytes / 1024}KB"
        else -> String.format(Locale.US, "%.1fMB", bytes / (1024.0 * 1024.0))
    }
}
