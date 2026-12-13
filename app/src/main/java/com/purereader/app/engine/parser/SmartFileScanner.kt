package com.purereader.app.engine.parser

import android.os.Environment
import com.purereader.app.data.model.BookFormat
import java.io.File

data class ScannedBookCandidate(
    val file: File,
    val format: BookFormat,
    val sizeBytes: Long,
    val lastModified: Long,
    val parentLabel: String,
    val alreadyImported: Boolean = false
)

object SmartFileScanner {

    private val COMMON_RELATIVE_DIRS = listOf(
        "Download",
        "Downloads",
        "Documents",
        "Books",
        "Book",
        "Novel",
        "Novels",
        "Download/WeiXin",
        "Download/QQ",
        "Download/Quark",
        "Quark/Download",
        "BaiduNetdisk",
        "UCDownloads",
        "Android/data/com.tencent.mm/MicroMsg/Download",
        "Android/data/com.tencent.mobileqq/Tencent/QQfile_recv"
    )

    private val SKIP_DIR_NAMES = setOf(
        ".git", ".gradle", ".cache", "cache", "thumbnails", ".thumbnails",
        "temp", "tmp", "obb", "logs", "log"
    )

    fun scanBooks(
        deepScan: Boolean,
        allowedFormats: Set<BookFormat>,
        minSizeBytes: Long,
        existingHashes: Set<String>,
        onProgress: (scannedFiles: Int, currentDir: String) -> Unit = { _, _ -> }
    ): List<ScannedBookCandidate> {
        val root = Environment.getExternalStorageDirectory()
        if (!root.exists() || !root.canRead()) return emptyList()

        val visitedPaths = HashSet<String>()
        val results = mutableListOf<ScannedBookCandidate>()
        var scannedCount = 0

        fun walkDir(dir: File, depth: Int, maxDepth: Int) {
            if (!dir.exists() || !dir.isDirectory || !dir.canRead() || depth > maxDepth) return
            val nameLower = dir.name.lowercase()
            if (nameLower.startsWith(".") || nameLower in SKIP_DIR_NAMES) return
            val canonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (!visitedPaths.add(canonical)) return

            onProgress(scannedCount, dir.name)
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    // 非全盘深度扫描时避免进入庞大的 Android/data 其他目录
                    if (deepScan && child.name.equals("Android", true)) {
                        // 只放行微信和 QQ 接收目录
                        COMMON_RELATIVE_DIRS.filter { it.startsWith("Android/") }.forEach { rel ->
                            walkDir(File(root, rel), depth + 1, maxDepth)
                        }
                        continue
                    }
                    walkDir(child, depth + 1, maxDepth)
                } else if (child.isFile) {
                    scannedCount++
                    val fmt = BookFormat.fromExtension(child.extension) ?: continue
                    if (fmt !in allowedFormats) continue
                    val size = child.length()
                    if (size < minSizeBytes) continue

                    val hash = runCatching { BookImporter.sha256Of(child) }.getOrDefault("")
                    val imported = hash.isNotEmpty() && hash in existingHashes
                    val parentLabel = child.parentFile?.relativeToOrSelf(root)?.path ?: ""
                    results.add(
                        ScannedBookCandidate(
                            file = child,
                            format = fmt,
                            sizeBytes = size,
                            lastModified = child.lastModified(),
                            parentLabel = parentLabel.ifBlank { "根目录" },
                            alreadyImported = imported
                        )
                    )
                }
            }
        }

        if (deepScan) {
            walkDir(root, 0, 8)
        } else {
            for (rel in COMMON_RELATIVE_DIRS) {
                val target = File(root, rel)
                if (target.exists() && target.isDirectory) {
                    walkDir(target, 0, 4)
                }
            }
        }

        return results.sortedWith(
            compareBy<ScannedBookCandidate> { it.alreadyImported }
                .thenByDescending { it.lastModified }
        )
    }
}
