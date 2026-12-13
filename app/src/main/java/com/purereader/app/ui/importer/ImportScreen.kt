package com.purereader.app.ui.importer

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreateNewFolder
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purereader.app.data.model.BookFormat
import com.purereader.app.engine.parser.NaturalSortComparator
import com.purereader.app.engine.parser.ScannedBookCandidate
import com.purereader.app.engine.parser.SmartFileScanner
import com.purereader.app.ui.bookshelf.formatFileSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportScreen(
    existingHashes: Set<String>,
    isImporting: Boolean,
    importProgressRatio: Float,
    importProgressText: String,
    statusBanner: String?,
    onClearStatusBanner: () -> Unit,
    onImportUris: (List<Uri>) -> Unit,
    onImportFolderTree: (Uri, Boolean) -> Unit,
    onImportLocalFiles: (List<File>, Boolean) -> Unit,
    onDoneNavigateBookshelf: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var preserveHierarchy by remember { mutableStateOf(true) }

    var isScanning by remember { mutableStateOf(false) }
    var scanProgressText by remember { mutableStateOf("") }
    var deepScan by remember { mutableStateOf(false) }
    var filterSmallFiles by remember { mutableStateOf(true) }
    var autoGroupScannedByFolder by remember { mutableStateOf(true) }
    var selectedFormats by remember { mutableStateOf(BookFormat.entries.toSet()) }
    var candidates by remember { mutableStateOf<List<ScannedBookCandidate>>(emptyList()) }
    var selectedPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    val safLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            onImportUris(uris)
        }
    }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { treeUri ->
        if (treeUri != null) {
            onImportFolderTree(treeUri, preserveHierarchy)
        }
    }

    val hasAllFilesPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        Environment.isExternalStorageManager()
    } else true

    val groupedCandidates = remember(candidates) {
        candidates
            .groupBy { it.parentLabel }
            .toSortedMap(NaturalSortComparator)
            .mapValues { (_, list) ->
                list.sortedWith { a, b -> NaturalSortComparator.compare(a.file.name, b.file.name) }
            }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("智能导入", fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                        Text(
                            "支持嵌套文件夹树导入 · TXT / EPUB / PDF / MD / HTML / FB2",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                statusBanner?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = msg,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(onClick = {
                                onClearStatusBanner()
                                onDoneNavigateBookshelf()
                            }) {
                                Text("去书架")
                            }
                        }
                    }
                }
            }

            // 方式一：按文件夹整夹导入（默认保留多级嵌套文件夹树）
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.CreateNewFolder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "按文件夹整夹导入（保留嵌套结构）",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "支持文件夹套文件夹套小说！选中任意目录后，自动按数字顺序导入，并在书架原样还原多级嵌套文件夹。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("保留多级嵌套文件夹结构", style = MaterialTheme.typography.bodySmall)
                                Text(
                                    if (preserveHierarchy) "开启：完整保留 文件夹 → 子文件夹 → 小说 嵌套层级"
                                    else "关闭：扁平合并至所选单个文件夹",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = preserveHierarchy,
                                onCheckedChange = { preserveHierarchy = it }
                            )
                        }

                        if (isImporting && importProgressText.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            if (importProgressRatio > 0f) {
                                LinearProgressIndicator(
                                    progress = { importProgressRatio.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            } else {
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                importProgressText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Button(
                            enabled = !isImporting,
                            onClick = { folderPickerLauncher.launch(null) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (isImporting) "正在导入中（切换页面不中断）…" else "选择手机文件夹并按层级导入")
                        }
                    }
                }
            }

            // 方式二：系统文件选择器
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "从系统文件选择单本/多本导入",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "自由多选任意文件夹或微信/网盘中的单个电子书文件，自动探测 GBK/UTF-8 编码并智能分章。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedButton(
                            enabled = !isImporting,
                            onClick = { safLauncher.launch(arrayOf("*/*")) },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("打开文件管理器选择书籍")
                        }
                    }
                }
            }

            // 方式三：智能扫描手机目录
            item {
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Outlined.DocumentScanner,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                "一键智能扫描手机书籍",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "自动检索 Download、Documents、Books、微信/QQ 下载目录、夸克与百度网盘目录中的电子书文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        Spacer(Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            BookFormat.entries.forEach { fmt ->
                                val active = fmt in selectedFormats
                                FilterChip(
                                    selected = active,
                                    onClick = {
                                        selectedFormats = if (active && selectedFormats.size > 1) {
                                            selectedFormats - fmt
                                        } else {
                                            selectedFormats + fmt
                                        }
                                    },
                                    label = { Text(fmt.label) }
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("过滤小于 2KB 的碎片文件", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = filterSmallFiles, onCheckedChange = { filterSmallFiles = it })
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("全盘深度扫描（耗时稍长）", style = MaterialTheme.typography.bodySmall)
                            Switch(checked = deepScan, onCheckedChange = { deepScan = it })
                        }

                        Spacer(Modifier.height(10.dp))
                        if (!hasAllFilesPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            OutlinedButton(
                                onClick = {
                                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Outlined.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("先授予“所有文件访问权限”以开启扫描")
                            }
                        } else {
                            Button(
                                enabled = !isScanning && !isImporting,
                                onClick = {
                                    scope.launch {
                                        isScanning = true
                                        candidates = emptyList()
                                        selectedPaths = emptySet()
                                        val found = withContext(Dispatchers.IO) {
                                            SmartFileScanner.scanBooks(
                                                deepScan = deepScan,
                                                allowedFormats = selectedFormats,
                                                minSizeBytes = if (filterSmallFiles) 2048L else 1L,
                                                existingHashes = existingHashes,
                                                onProgress = { cnt, dir ->
                                                    scanProgressText = "已检索 $cnt 个文件 · $dir"
                                                }
                                            )
                                        }
                                        candidates = found
                                        selectedPaths = found.filter { !it.alreadyImported }
                                            .map { it.file.absolutePath }
                                            .toSet()
                                        isScanning = false
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(if (isScanning) "正在扫描…" else "开始智能扫描")
                            }
                        }

                        if (isScanning) {
                            Spacer(Modifier.height(8.dp))
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Spacer(Modifier.height(4.dp))
                            Text(
                                scanProgressText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (candidates.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "扫描结果（已选 ${selectedPaths.size} 本）",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row {
                                TextButton(onClick = {
                                    selectedPaths = if (selectedPaths.size == candidates.count { !it.alreadyImported }) {
                                        emptySet()
                                    } else {
                                        candidates.filter { !it.alreadyImported }.map { it.file.absolutePath }.toSet()
                                    }
                                }) {
                                    Text("全选未导入")
                                }
                                Button(
                                    enabled = selectedPaths.isNotEmpty() && !isImporting,
                                    onClick = {
                                        val files = candidates
                                            .filter { it.file.absolutePath in selectedPaths }
                                            .map { it.file }
                                        onImportLocalFiles(files, autoGroupScannedByFolder)
                                        candidates = candidates.map {
                                            if (it.file.absolutePath in selectedPaths) it.copy(alreadyImported = true) else it
                                        }
                                        selectedPaths = emptySet()
                                    }
                                ) {
                                    Text("批量导入")
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("导入时按嵌套文件夹结构自动建书架分类", style = MaterialTheme.typography.bodySmall)
                            Switch(
                                checked = autoGroupScannedByFolder,
                                onCheckedChange = { autoGroupScannedByFolder = it }
                            )
                        }
                    }
                }

                groupedCandidates.forEach { (folderLabel, folderItems) ->
                    item(key = "hdr_$folderLabel") {
                        val importablePaths = folderItems.filter { !it.alreadyImported }.map { it.file.absolutePath }
                        val allInFolderSelected = importablePaths.isNotEmpty() && importablePaths.all { it in selectedPaths }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                Icon(
                                    Icons.Outlined.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "$folderLabel (${folderItems.size})",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (importablePaths.isNotEmpty()) {
                                TextButton(
                                    onClick = {
                                        selectedPaths = if (allInFolderSelected) {
                                            selectedPaths - importablePaths.toSet()
                                        } else {
                                            selectedPaths + importablePaths.toSet()
                                        }
                                    },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Text(if (allInFolderSelected) "取消此夹" else "全选此夹", fontSize = 12.sp)
                                }
                            }
                        }
                    }

                    items(folderItems, key = { it.file.absolutePath }) { item ->
                        val checked = item.file.absolutePath in selectedPaths
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            tonalElevation = 1.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !item.alreadyImported) {
                                    selectedPaths = if (checked) {
                                        selectedPaths - item.file.absolutePath
                                    } else {
                                        selectedPaths + item.file.absolutePath
                                    }
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.alreadyImported || checked,
                                    enabled = !item.alreadyImported,
                                    onCheckedChange = { isChecked ->
                                        selectedPaths = if (isChecked) {
                                            selectedPaths + item.file.absolutePath
                                        } else {
                                            selectedPaths - item.file.absolutePath
                                        }
                                    }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.file.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${item.format.label} · ${formatFileSize(item.sizeBytes)}" +
                                            if (item.alreadyImported) " · 已在书架" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
