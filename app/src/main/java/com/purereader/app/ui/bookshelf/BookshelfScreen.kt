package com.purereader.app.ui.bookshelf

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DriveFileMove
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sort
import androidx.compose.material.icons.outlined.ViewList
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookshelfScreen(
    books: List<BookEntity>,
    groups: List<BookGroupEntity>,
    isGrid: Boolean,
    folderViewMode: Boolean,
    sortMode: BookshelfSortMode,
    onToggleGrid: () -> Unit,
    onToggleFolderView: () -> Unit,
    onChangeSortMode: (BookshelfSortMode) -> Unit,
    onOpenBook: (BookEntity) -> Unit,
    onGoImport: () -> Unit,
    onCreateGroup: (String) -> Unit,
    onRenameGroup: (String, String) -> Unit,
    onDeleteGroup: (String) -> Unit,
    onMoveBooksToGroup: (List<String>, String) -> Unit,
    onRenameBook: (BookEntity, String, String) -> Unit,
    onDeleteBooks: (List<String>) -> Unit
) {
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedGroupId by remember { mutableStateOf("__ALL__") } // __ALL__, __UNGROUPED__, or groupId
    var sortMenuOpen by remember { mutableStateOf(false) }

    var multiSelectMode by remember { mutableStateOf(false) }
    var selectedBookIds by remember { mutableStateOf(setOf<String>()) }

    var showCreateGroupDialog by remember { mutableStateOf(false) }
    var newGroupName by remember { mutableStateOf("") }
    var renameGroupTarget by remember { mutableStateOf<BookGroupEntity?>(null) }

    var showMoveGroupDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf<BookEntity?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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

    val filteredBooks = remember(books, selectedGroupId, searchQuery, sortMode) {
        val byGroup = when (selectedGroupId) {
            "__ALL__" -> books
            "__UNGROUPED__" -> books.filter { it.groupId.isBlank() }
            else -> books.filter { it.groupId == selectedGroupId }
        }
        val byQuery = if (searchQuery.isBlank()) byGroup else {
            val q = searchQuery.trim().lowercase()
            byGroup.filter {
                it.title.lowercase().contains(q) || it.author.lowercase().contains(q)
            }
        }
        sortBooks(byQuery)
    }

    val folderEntries = remember(books, groups, sortMode) {
        groups.mapNotNull { g ->
            val memberBooks = sortBooks(books.filter { it.groupId == g.id })
            if (memberBooks.isEmpty()) null else g to memberBooks
        }
    }
    val ungroupedBooks = remember(books, sortMode) {
        sortBooks(books.filter { it.groupId.isBlank() })
    }
    val showFolderDeck = folderViewMode &&
        selectedGroupId == "__ALL__" &&
        searchQuery.isBlank() &&
        !multiSelectMode &&
        folderEntries.isNotEmpty()

    val currentActiveGroup = remember(groups, selectedGroupId) {
        groups.firstOrNull { it.id == selectedGroupId }
    }

    BackHandler(enabled = multiSelectMode || selectedGroupId != "__ALL__") {
        when {
            multiSelectMode -> {
                multiSelectMode = false
                selectedBookIds = emptySet()
            }
            selectedGroupId != "__ALL__" -> {
                selectedGroupId = "__ALL__"
            }
        }
    }

    Scaffold(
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
                            selectedBookIds = if (selectedBookIds.size == filteredBooks.size) {
                                emptySet()
                            } else {
                                filteredBooks.map { it.id }.toSet()
                            }
                        }) {
                            Text(if (selectedBookIds.size == filteredBooks.size) "全不选" else "全选")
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
                            Icon(Icons.Outlined.DriveFileMove, contentDescription = "移动分组")
                        }
                        IconButton(
                            enabled = selectedBookIds.isNotEmpty(),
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
                                "共 ${books.size} 本本地书籍 · 纯净离线",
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
                                if (isGrid) Icons.Outlined.ViewList else Icons.Outlined.GridView,
                                contentDescription = "切换视图"
                            )
                        }
                        Box {
                            IconButton(onClick = { sortMenuOpen = true }) {
                                Icon(Icons.Outlined.Sort, contentDescription = "排序方式")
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

            // 分组芯片栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = selectedGroupId == "__ALL__",
                    onClick = { selectedGroupId = "__ALL__" },
                    label = { Text("全部 (${books.size})") }
                )
                val ungroupedCount = books.count { it.groupId.isBlank() }
                FilterChip(
                    selected = selectedGroupId == "__UNGROUPED__",
                    onClick = { selectedGroupId = "__UNGROUPED__" },
                    label = { Text("未分组 ($ungroupedCount)") }
                )
                groups.forEach { g ->
                    val cnt = books.count { it.groupId == g.id }
                    FilterChip(
                        selected = selectedGroupId == g.id,
                        onClick = { selectedGroupId = g.id },
                        label = { Text("${g.name} ($cnt)") }
                    )
                }
                IconButton(
                    onClick = { showCreateGroupDialog = true },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        Icons.Outlined.CreateNewFolder,
                        contentDescription = "新建分组",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (currentActiveGroup != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = { selectedGroupId = "__ALL__" },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "返回全部书架", modifier = Modifier.size(18.dp))
                        }
                        Icon(
                            Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${currentActiveGroup.name} · ${filteredBooks.size} 本",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { renameGroupTarget = currentActiveGroup },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Outlined.Edit, contentDescription = "重命名文件夹", modifier = Modifier.size(18.dp))
                        }
                        IconButton(
                            onClick = {
                                onDeleteGroup(currentActiveGroup.id)
                                selectedGroupId = "__ALL__"
                            },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(Icons.Outlined.Delete, contentDescription = "解散文件夹", modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (filteredBooks.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.padding(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.MenuBook,
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            if (books.isEmpty()) "书架还没有书籍" else "当前筛选下没有书籍",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            "支持从手机选择文件或一键扫描 TXT / EPUB / PDF / MD / HTML / FB2",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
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
                    columns = GridCells.Adaptive(minSize = 104.dp),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showFolderDeck) {
                        items(folderEntries, key = { "folder_${it.first.id}" }) { (group, memberBooks) ->
                            FolderGridCard(
                                group = group,
                                books = memberBooks,
                                onClick = { selectedGroupId = group.id },
                                onLongClick = { renameGroupTarget = group }
                            )
                        }
                        items(ungroupedBooks, key = { it.id }) { book ->
                            val selected = book.id in selectedBookIds
                            BookGridCard(
                                book = book,
                                multiSelectMode = multiSelectMode,
                                selected = selected,
                                onClick = {
                                    if (multiSelectMode) {
                                        selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                    } else {
                                        onOpenBook(book)
                                    }
                                },
                                onLongClick = {
                                    multiSelectMode = true
                                    selectedBookIds = selectedBookIds + book.id
                                }
                            )
                        }
                    } else {
                        items(filteredBooks, key = { it.id }) { book ->
                            val selected = book.id in selectedBookIds
                            BookGridCard(
                                book = book,
                                multiSelectMode = multiSelectMode,
                                selected = selected,
                                onClick = {
                                    if (multiSelectMode) {
                                        selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                    } else {
                                        onOpenBook(book)
                                    }
                                },
                                onLongClick = {
                                    multiSelectMode = true
                                    selectedBookIds = selectedBookIds + book.id
                                }
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    if (showFolderDeck) {
                        items(folderEntries, key = { "folder_list_${it.first.id}" }) { (group, memberBooks) ->
                            FolderListCard(
                                group = group,
                                books = memberBooks,
                                onClick = { selectedGroupId = group.id },
                                onLongClick = { renameGroupTarget = group }
                            )
                        }
                        items(ungroupedBooks, key = { it.id }) { book ->
                            val selected = book.id in selectedBookIds
                            BookListCard(
                                book = book,
                                multiSelectMode = multiSelectMode,
                                selected = selected,
                                onClick = {
                                    if (multiSelectMode) {
                                        selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                    } else {
                                        onOpenBook(book)
                                    }
                                },
                                onLongClick = {
                                    multiSelectMode = true
                                    selectedBookIds = selectedBookIds + book.id
                                }
                            )
                        }
                    } else {
                        items(filteredBooks, key = { it.id }) { book ->
                            val selected = book.id in selectedBookIds
                            BookListCard(
                                book = book,
                                multiSelectMode = multiSelectMode,
                                selected = selected,
                                onClick = {
                                    if (multiSelectMode) {
                                        selectedBookIds = if (selected) selectedBookIds - book.id else selectedBookIds + book.id
                                    } else {
                                        onOpenBook(book)
                                    }
                                },
                                onLongClick = {
                                    multiSelectMode = true
                                    selectedBookIds = selectedBookIds + book.id
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateGroupDialog) {
        AlertDialog(
            onDismissRequest = { showCreateGroupDialog = false },
            title = { Text("新建书架分组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newGroupName,
                        onValueChange = { newGroupName = it },
                        label = { Text("分组名称") },
                        singleLine = true
                    )
                    if (groups.isNotEmpty()) {
                        Text("已有分组（点击可删除）：", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            groups.forEach { g ->
                                OutlinedButton(
                                    onClick = {
                                        onDeleteGroup(g.id)
                                        if (selectedGroupId == g.id) selectedGroupId = "__ALL__"
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Text("${g.name} ×", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = newGroupName.isNotBlank(),
                    onClick = {
                        onCreateGroup(newGroupName.trim())
                        newGroupName = ""
                        showCreateGroupDialog = false
                    }
                ) { Text("创建") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateGroupDialog = false }) { Text("取消") }
            }
        )
    }

    if (showMoveGroupDialog) {
        AlertDialog(
            onDismissRequest = { showMoveGroupDialog = false },
            title = { Text("移动到分组") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(
                        onClick = {
                            onMoveBooksToGroup(selectedBookIds.toList(), "")
                            showMoveGroupDialog = false
                            multiSelectMode = false
                            selectedBookIds = emptySet()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("未分组", modifier = Modifier.fillMaxWidth())
                    }
                    groups.forEach { g ->
                        TextButton(
                            onClick = {
                                onMoveBooksToGroup(selectedBookIds.toList(), g.id)
                                showMoveGroupDialog = false
                                multiSelectMode = false
                                selectedBookIds = emptySet()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(g.name, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showMoveGroupDialog = false }) { Text("关闭") }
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
            title = { Text("移除书籍") },
            text = { Text("确定从书架移除选中的 ${selectedBookIds.size} 本书籍吗？（不会删除你手机原目录中的源文件）") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteBooks(selectedBookIds.toList())
                    showDeleteConfirm = false
                    multiSelectMode = false
                    selectedBookIds = emptySet()
                }) {
                    Text("移除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("取消") }
            }
        )
    }

    renameGroupTarget?.let { targetGroup ->
        var groupNameInput by remember(targetGroup.id) { mutableStateOf(targetGroup.name) }
        AlertDialog(
            onDismissRequest = { renameGroupTarget = null },
            title = { Text("管理书架文件夹") },
            text = {
                OutlinedTextField(
                    value = groupNameInput,
                    onValueChange = { groupNameInput = it },
                    label = { Text("文件夹名称") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    enabled = groupNameInput.isNotBlank(),
                    onClick = {
                        onRenameGroup(targetGroup.id, groupNameInput.trim())
                        renameGroupTarget = null
                    }
                ) { Text("保存名称") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        onDeleteGroup(targetGroup.id)
                        if (selectedGroupId == targetGroup.id) selectedGroupId = "__ALL__"
                        renameGroupTarget = null
                    }) {
                        Text("解散分类", color = MaterialTheme.colorScheme.error)
                    }
                    TextButton(onClick = { renameGroupTarget = null }) { Text("取消") }
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderGridCard(
    group: BookGroupEntity,
    books: List<BookEntity>,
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
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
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
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        if (b != null) Color(b.coverColor)
                                        else MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                                    )
                            ) {
                                if (b != null) {
                                    Text(
                                        text = b.title,
                                        color = Color(0xFFF7F4EC),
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
            text = "文件夹 · 共 ${books.size} 部",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderListCard(
    group: BookGroupEntity,
    books: List<BookEntity>,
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
                val sampleNames = books.take(3).joinToString("、") { it.title }
                Text(
                    text = "共 ${books.size} 本 · $sampleNames",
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

            // 格式角标
            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(4.dp),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
            ) {
                Text(
                    text = book.format.label,
                    color = Color.White,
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
        if (book.coverPath.isNotBlank() && File(book.coverPath).exists()) {
            runCatching { BitmapFactory.decodeFile(book.coverPath) }.getOrNull()
        } else null
    }

    if (coverBitmap != null) {
        Image(
            bitmap = coverBitmap.asImageBitmap(),
            contentDescription = book.title,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        val baseColor = Color(book.coverColor)
        Box(
            modifier = modifier.background(
                Brush.linearGradient(
                    colors = listOf(baseColor, baseColor.copy(alpha = 0.82f))
                )
            )
        ) {
            // 左侧书脊压痕
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .width(9.dp)
                    .background(Color.Black.copy(alpha = 0.16f))
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 15.dp, end = 10.dp, top = 14.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = book.title,
                    color = Color(0xFFF7F4EC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 17.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        color = Color(0xFFE5DFD2),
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
