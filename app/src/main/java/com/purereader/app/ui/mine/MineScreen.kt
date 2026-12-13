package com.purereader.app.ui.mine

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FontDownload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Rule
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.purereader.app.BuildConfig
import com.purereader.app.data.db.ReaderDatabase
import com.purereader.app.data.model.ChapterRuleEntity
import com.purereader.app.data.model.CustomFontEntity
import com.purereader.app.data.model.DailyReadingStat
import com.purereader.app.data.prefs.ReaderPreferences
import com.purereader.app.engine.backup.BackupManager
import com.purereader.app.ui.reader.importFontFromUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MineScreen(
    db: ReaderDatabase,
    prefs: ReaderPreferences,
    onDataRestored: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var todaySeconds by remember { mutableLongStateOf(0L) }
    var totalSeconds by remember { mutableLongStateOf(0L) }
    var weekStats by remember { mutableStateOf<List<DailyReadingStat>>(emptyList()) }
    var rules by remember { mutableStateOf<List<ChapterRuleEntity>>(emptyList()) }
    var fonts by remember { mutableStateOf<List<CustomFontEntity>>(emptyList()) }
    var statusMessage by remember { mutableStateOf<String?>(null) }

    var showAddRuleDialog by remember { mutableStateOf(false) }

    fun reloadAll() {
        scope.launch(Dispatchers.IO) {
            todaySeconds = db.getTodayReadingSeconds()
            totalSeconds = db.getTotalReadingSeconds()
            weekStats = db.getLast7DaysStats()
            rules = db.getChapterRules()
            fonts = db.getCustomFonts()
        }
    }

    LaunchedEffect(Unit) { reloadAll() }

    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val res = importFontFromUri(context, db, uri)
                fonts = db.getCustomFonts()
                statusMessage = if (res != null) "已导入字体：${res.name}" else "仅支持有效的 .ttf / .otf / .ttc 字体文件"
            }
        }
    }

    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = BackupManager.exportToUri(context, uri, db, prefs)
                statusMessage = if (ok) "书架、书签、规则与排版设置已备份导出" else "导出备份失败"
            }
        }
    }

    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val summary = BackupManager.restoreFromUri(context, uri, db, prefs)
                if (summary != null) {
                    reloadAll()
                    withContext(Dispatchers.Main) { onDataRestored() }
                    statusMessage = "恢复成功：${summary.groupsRestored}个分组、${summary.rulesRestored}条规则、匹配${summary.progressMatchedBooks}本进度与${summary.bookmarksRestored}条书签"
                } else {
                    statusMessage = "备份文件格式无效，恢复失败"
                }
            }
        }
    }

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("设置与统计", fontWeight = FontWeight.SemiBold, fontSize = 20.sp)
                        Text(
                            "离线无广告 · 本地掌控全部阅读数据",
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
                statusMessage?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            msg,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // 阅读统计
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("阅读时长统计", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(10.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(formatMinutes(todaySeconds), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("今日阅读", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(formatMinutes(totalSeconds), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                Text("累计阅读", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Spacer(Modifier.height(14.dp))
                        Text("近 7 天阅读分布", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.height(8.dp))
                        val maxSec = (weekStats.maxOfOrNull { it.totalSeconds } ?: 60L).coerceAtLeast(60L)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(82.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            weekStats.forEach { st ->
                                val ratio = (st.totalSeconds.toFloat() / maxSec.toFloat()).coerceIn(0.06f, 1f)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(16.dp)
                                            .height((52f * ratio).dp)
                                            .clip(RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp))
                                            .background(
                                                if (st.totalSeconds > 0) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.surfaceVariant
                                            )
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(st.dateStr.takeLast(5), fontSize = 10.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }

            // 分章正则规则管理
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.Rule, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("TXT 智能分章规则", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(onClick = { showAddRuleDialog = true }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("新增规则")
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        rules.forEachIndexed { idx, r ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(r.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    if (r.example.isNotBlank()) {
                                        Text(
                                            "示例：${r.example}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                if (!r.isBuiltin) {
                                    IconButton(onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            db.deleteChapterRule(r.id)
                                            rules = db.getChapterRules()
                                        }
                                    }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "删除规则", modifier = Modifier.size(18.dp))
                                    }
                                }
                                Switch(
                                    checked = r.enabled,
                                    onCheckedChange = { en ->
                                        scope.launch(Dispatchers.IO) {
                                            db.upsertChapterRule(r.copy(enabled = en))
                                            rules = db.getChapterRules()
                                        }
                                    }
                                )
                            }
                            if (idx < rules.lastIndex) HorizontalDivider(thickness = 0.5.dp)
                        }
                    }
                }
            }

            // 自定义字体管理
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Outlined.FontDownload, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("自定义字体库", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            }
                            TextButton(onClick = {
                                fontPicker.launch(arrayOf("font/*", "application/x-font-ttf", "application/octet-stream", "*/*"))
                            }) {
                                Icon(Icons.Outlined.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("导入 TTF/OTF")
                            }
                        }
                        if (fonts.isEmpty()) {
                            Text(
                                "尚未导入外部字体。你可以从电脑或网盘下载仿宋、楷体、思源宋体等 .ttf/.otf 文件导入。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            fonts.forEach { f ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(f.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                    IconButton(onClick = {
                                        scope.launch(Dispatchers.IO) {
                                            File(f.filePath).delete()
                                            db.deleteCustomFont(f.id)
                                            fonts = db.getCustomFonts()
                                        }
                                    }) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "删除字体", modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 数据备份与恢复
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("数据备份与恢复", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "导出或恢复书架分组、阅读进度、书签、自定义分章规则、排版配置与统计记录（JSON 格式）。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                    backupExporter.launch("PureReader_Backup_$stamp.json")
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("导出备份")
                            }
                            OutlinedButton(
                                onClick = { backupImporter.launch(arrayOf("application/json", "*/*")) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Outlined.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("从备份恢复")
                            }
                        }
                    }
                }
            }

            // 关于清阅
            item {
                Card(shape = RoundedCornerShape(14.dp)) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Outlined.VerifiedUser, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(8.dp))
                            Text("关于「清阅 PureReader」 v${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        }
                        Text(
                            "• 零广告、零开屏推送、零埋点统计\n" +
                                "• 绝对未申请 INTERNET 联网权限，真正纯本地离线\n" +
                                "• 支持 TXT / EPUB / PDF / Markdown / HTML / FB2\n" +
                                "• 支持智能编码探测、章节切分、自定义字体与排版、听书朗读",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 20.sp
                        )
                    }
                }
            }
        }
    }

    if (showAddRuleDialog) {
        var name by remember { mutableStateOf("") }
        var regex by remember { mutableStateOf("") }
        var testLine by remember { mutableStateOf("第12章 风雨欲来") }
        val testMatch = remember(regex, testLine) {
            if (regex.isBlank()) null
            else runCatching { Regex(regex).matches(testLine.trim()) }.getOrNull()
        }

        AlertDialog(
            onDismissRequest = { showAddRuleDialog = false },
            title = { Text("新增分章正则表达式") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("规则名称") },
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = regex,
                        onValueChange = { regex = it },
                        label = { Text("正则表达式（整行匹配）") },
                        placeholder = { Text("^\\s*第[0-9]+节.*$") }
                    )
                    OutlinedTextField(
                        value = testLine,
                        onValueChange = { testLine = it },
                        label = { Text("示例行测试") },
                        singleLine = true
                    )
                    Text(
                        text = when (testMatch) {
                            null -> if (regex.isBlank()) "请输入正则表达式" else "正则表达式语法无效"
                            true -> "✓ 测试行匹配成功"
                            false -> "× 测试行未匹配"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = if (testMatch == true) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = name.isNotBlank() && testMatch != null,
                    onClick = {
                        scope.launch(Dispatchers.IO) {
                            db.upsertChapterRule(
                                ChapterRuleEntity(
                                    name = name.trim(),
                                    regexPattern = regex.trim(),
                                    enabled = true,
                                    isBuiltin = false,
                                    example = testLine.trim()
                                )
                            )
                            rules = db.getChapterRules()
                            showAddRuleDialog = false
                        }
                    }
                ) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = { showAddRuleDialog = false }) { Text("取消") }
            }
        )
    }
}

private fun formatMinutes(seconds: Long): String {
    val mins = seconds / 60L
    return when {
        mins >= 60 -> "${mins / 60}小时${mins % 60}分"
        mins > 0 -> "${mins}分钟"
        seconds > 0 -> "${seconds}秒"
        else -> "0分钟"
    }
}
