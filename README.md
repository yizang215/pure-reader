# 清阅 PureReader

一款专为 Android 打造的**零广告、零埋点、零联网权限**全功能本地电子书阅读器（基于 Kotlin + Jetpack Compose + 自研 `Canvas`/`StaticLayout` 翻页引擎）。

## 核心特性

1. **真正纯净离线**
   - `AndroidManifest.xml` 不声明 `android.permission.INTERNET` 权限，无任何广告 SDK、无开屏弹窗、无后台遥测。
2. **多格式支持与多级嵌套文件夹导入**
   - **文件夹套文件夹原样还原**：支持直接选取手机大文件夹整夹导入（默认开启「保留多级嵌套文件夹结构」），原样建立多级 `parent_id` 嵌套书架文件夹树（如 `大书库 › 玄幻 › 凡人修仙传 › 第1部`），同哈希已存在书籍自动归位至新层级；书架提供面包屑导航、逐级返回、递归封面拼贴、批量极速移除与整棵子树移除。
   - **TXT**：自动探测 UTF-8 / UTF-8 BOM / GB18030 / GBK / Big5 / UTF-16 编码（告别中文乱码），智能识别中英文章节、序章/楔子/番外、卷+章复合结构，过滤伪目录；无章节标题长文自动按自然段切分。支持阅读内更换正则规则实时预览并重新分章。
   - **EPUB**：兼容 EPUB 2（`toc.ncx`）与 EPUB 3（`nav.xhtml`），提取封面、作者、目录与内嵌插图。
   - **PDF**：基于原生 `PdfRenderer` 高清渲染，支持双指/双击缩放、页码拖动、夜间反色护眼滤镜。
   - **Markdown / HTML / FB2**：按标题或 `<section>` 结构自动提取正文与章节目录。
3. **完备阅读体验与高度自定义**
   - **5 种翻页模式**：仿真卷页、覆盖滑页、平移翻页、无动画、上下滚动（含可调速自动滚屏）。
   - **点击与物理键**：支持标准 / 左手单手 / 全屏下一页点击区域映射，以及音量键上下翻页。
   - **精细排版控制**：字号、系统/自定义导入 `.ttf`/`.otf`/`.ttc` 字体、字重加粗、行间距、段间距、字间距、左右/上下页边距、首行缩进、两端对齐。
   - **护眼主题与自定义配色**：内置 6 套护眼浅/深色主题（纸白、暖羊皮、护眼绿、浅灰纸、夜色灰、AMOLED 纯黑），支持背景与文字色 RGB 精细自定义，独立亮度调节。
   - **导航与进度**：全书/本章双模式进度条拖动（拖动时气泡实时预览目标章节与百分比）、跳转撤销、全书关键词检索、书签管理。
   - **辅助与数据掌控**：系统 TTS 听书朗读（朗读句实时高亮、语速/音调调节、定时停止）、阅读时长与近 7 天统计、书架分组与长按批量管理、本地 JSON 备份与恢复。

## 工程结构

- `app/src/main/java/com/purereader/app/data/`：模型定义、SQLite 持久化（`ReaderDatabase`）与偏好配置（`ReaderPreferences`）。
- `app/src/main/java/com/purereader/app/engine/`：编码识别、章节切分、EPUB/PDF/MD/HTML/FB2 解析、智能扫描、像素级分页器（`TextPaginator`）、TTS 与备份管理。
- `app/src/main/java/com/purereader/app/ui/`：书架、智能导入、自研 `ReaderPageView` 翻页视图、文本与 PDF 阅读器、设置与统计页面。

## 本地构建

1. 配置 `local.properties` 指向本地 Android SDK（或使用仓库内 `build.ps1` 指定 D 盘便携工具链）。
2. 生成本地签名密钥至 `keystore/purereader.jks`（`.gitignore` 已忽略），或修改 `app/build.gradle.kts` 中的 `signingConfigs`。
3. 运行单元测试与打包：
   ```powershell
   .\build.ps1 testDebugUnitTest
   .\build.ps1 assembleRelease
   ```
