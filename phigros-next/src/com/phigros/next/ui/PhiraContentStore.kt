package com.phigros.next.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

/* ============================================================================
 * 1. Phira Respack (.zip) Store — real info.yml (hitFx/holdAtlas/colorPerfect)
 *    + LruCache sprite decoding + Validate-Before-Mutate
 * ============================================================================ */

data class PhiraRespackItem(
    val id: String,
    val name: String,
    val author: String,
    val description: String,
    val fileName: String,
    val detectedAssets: List<String>,
    val dirPath: String,
    val importedAt: Long,
    val hitFxCols: Int = 5,
    val hitFxRows: Int = 6,
    val holdAtlasTail: Int = 50,
    val holdAtlasHead: Int = 50,
    val holdAtlasTailMh: Int = 50,
    val holdAtlasHeadMh: Int = 50,
    val hitFxScale: Float = 1.0f,
    val perfectColorArgb: Int = 0xFFFFE484.toInt()
)

object PhiraRespackStore {
    const val DEFAULT_ID = "default"

    private fun rootDir(ctx: Context): File = File(ctx.filesDir, "phira_respacks").apply { mkdirs() }
    private fun indexFile(ctx: Context): File = File(rootDir(ctx), "index.json")

    fun getActiveId(ctx: Context): String {
        val id = ctx.getSharedPreferences("phigros_content_ui", Context.MODE_PRIVATE)
            .getString("active_respack_id", DEFAULT_ID) ?: DEFAULT_ID
        if (id == DEFAULT_ID) return DEFAULT_ID
        val valid = loadAll(ctx).any { it.id == id && File(it.dirPath).isDirectory }
        if (!valid) {
            setActiveId(ctx, DEFAULT_ID)
            return DEFAULT_ID
        }
        return id
    }

    fun getAppliedGameId(ctx: Context): String {
        val id = com.phigros.next.Store.loadModule(ctx).activeSkinId
        return if (id.isNullOrBlank()) DEFAULT_ID else id
    }

    fun setActiveId(ctx: Context, id: String): String? {
        if (id != DEFAULT_ID) {
            val target = loadAll(ctx).firstOrNull { it.id == id }
                ?: return "该音符包已不存在，请刷新列表"
            if (!File(target.dirPath).isDirectory) {
                return "音符包本地缓存目录已缺失，请重新导入"
            }
        }
        ctx.getSharedPreferences("phigros_content_ui", Context.MODE_PRIVATE)
            .edit().putString("active_respack_id", id).commit()
        com.phigros.next.Store.saveActiveSkinId(ctx, id)
        return null
    }

    fun loadAll(ctx: Context): List<PhiraRespackItem> {
        val f = indexFile(ctx)
        if (!f.isFile) return emptyList()
        return try {
            val arr = JSONArray(f.readText(StandardCharsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val dir = o.optString("dir", "")
                    if (dir.isBlank() || !File(dir).isDirectory) continue
                    val assetsArr = o.optJSONArray("assets") ?: JSONArray()
                    val assets = buildList {
                        for (j in 0 until assetsArr.length()) add(assetsArr.optString(j))
                    }
                    val ht = o.optInt("holdTail", 50)
                    val hh = o.optInt("holdHead", 50)
                    add(
                        PhiraRespackItem(
                            id = o.optString("id"),
                            name = o.optString("name", "未命名音符包"),
                            author = o.optString("author", "未知作者"),
                            description = o.optString("desc", ""),
                            fileName = o.optString("file", ""),
                            detectedAssets = assets,
                            dirPath = dir,
                            importedAt = o.optLong("at", 0L),
                            hitFxCols = o.optInt("fxCols", 5),
                            hitFxRows = o.optInt("fxRows", 6),
                            holdAtlasTail = ht,
                            holdAtlasHead = hh,
                            holdAtlasTailMh = o.optInt("holdTailMh", ht),
                            holdAtlasHeadMh = o.optInt("holdHeadMh", hh),
                            hitFxScale = o.optDouble("hitFxScale", 1.0).toFloat().coerceIn(0.2f, 3.0f),
                            perfectColorArgb = o.optInt("perfColor", 0xFFFFE484.toInt())
                        )
                    )
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun saveAll(ctx: Context, items: List<PhiraRespackItem>) {
        val arr = JSONArray()
        items.forEach { it ->
            val o = JSONObject()
            o.put("id", it.id)
            o.put("name", it.name)
            o.put("author", it.author)
            o.put("desc", it.description)
            o.put("file", it.fileName)
            o.put("dir", it.dirPath)
            o.put("at", it.importedAt)
            o.put("fxCols", it.hitFxCols)
            o.put("fxRows", it.hitFxRows)
            o.put("holdTail", it.holdAtlasTail)
            o.put("holdHead", it.holdAtlasHead)
            o.put("holdTailMh", it.holdAtlasTailMh)
            o.put("holdHeadMh", it.holdAtlasHeadMh)
            o.put("hitFxScale", it.hitFxScale.toDouble())
            o.put("perfColor", it.perfectColorArgb)
            val aa = JSONArray()
            it.detectedAssets.forEach { a -> aa.put(a) }
            o.put("assets", aa)
            arr.put(o)
        }
        indexFile(ctx).writeText(arr.toString(2), StandardCharsets.UTF_8)
    }

    fun importZip(ctx: Context, uri: Uri): PhiraRespackItem {
        val fileName = StoragePermissionHelper.queryDisplayName(ctx, uri)
        val id = "rp_${System.currentTimeMillis()}"
        val destDir = File(rootDir(ctx), id).apply { mkdirs() }

        val zipCopy = File(destDir, "pack.zip")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(zipCopy).use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("无法读取所选音符包文件")

        var parsedName = fileName.substringBeforeLast('.')
        var parsedAuthor = "未注明作者"
        var parsedDesc = ""
        var fxCols = 5
        var fxRows = 6
        var holdTail = 50
        var holdHead = 50
        var holdTailMh: Int? = null
        var holdHeadMh: Int? = null
        var hitFxScale = 1.0f
        var perfectArgb = 0xFFFFE484.toInt()
        val detected = mutableListOf<String>()
        val previewKeys = setOf(
            "click.png", "click_mh.png",
            "drag.png", "drag_mh.png",
            "flick.png", "flick_mh.png",
            "hold.png", "hold_mh.png",
            "hit_fx.png"
        )
        val knownAudio = setOf(
            "click.ogg", "drag.ogg", "flick.ogg", "ending.mp3",
            "click.wav", "drag.wav", "flick.wav",
            "click.mp3", "drag.mp3", "flick.mp3"
        )

        ZipInputStream(zipCopy.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val leaf = entry.name.substringAfterLast('/').lowercase(Locale.US)
                    if (leaf == "info.yml" || leaf == "info.yaml") {
                        val txt = readEntryText(zis)
                        val meta = parseKeyValueLines(txt)
                        meta["name"]?.takeIf { it.isNotBlank() }?.let { parsedName = it }
                        meta["author"]?.takeIf { it.isNotBlank() }?.let { parsedAuthor = it }
                        meta["description"]?.takeIf { it.isNotBlank() }?.let { parsedDesc = it }
                        meta["hitfx"]?.let { rawPair ->
                            parseIntPair(rawPair)?.let { (c, r) -> fxCols = c.coerceIn(1, 16); fxRows = r.coerceIn(1, 16) }
                        }
                        meta["holdatlas"]?.let { rawPair ->
                            parseIntPair(rawPair)?.let { (t, h) -> holdTail = t.coerceAtLeast(0); holdHead = h.coerceAtLeast(0) }
                        }
                        meta["holdatlasmh"]?.let { rawPair ->
                            parseIntPair(rawPair)?.let { (t, h) -> holdTailMh = t.coerceAtLeast(0); holdHeadMh = h.coerceAtLeast(0) }
                        }
                        meta["hitfxscale"]?.toFloatOrNull()?.let { s ->
                            hitFxScale = s.coerceIn(0.2f, 3.0f)
                        }
                        meta["colorperfect"]?.let { hex ->
                            parseHexColor(hex)?.let { perfectArgb = it }
                        }
                        detected.add("info.yml")
                    } else if (leaf in previewKeys) {
                        File(destDir, leaf).writeBytes(readEntryBytes(zis))
                        detected.add(leaf)
                    } else if (leaf in knownAudio) {
                        File(destDir, leaf).writeBytes(readEntryBytes(zis))
                        detected.add(leaf)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val item = PhiraRespackItem(
            id = id,
            name = parsedName,
            author = parsedAuthor,
            description = parsedDesc,
            fileName = fileName,
            detectedAssets = detected.distinct().sorted(),
            dirPath = destDir.absolutePath,
            importedAt = System.currentTimeMillis(),
            hitFxCols = fxCols,
            hitFxRows = fxRows,
            holdAtlasTail = holdTail,
            holdAtlasHead = holdHead,
            holdAtlasTailMh = holdTailMh ?: holdTail,
            holdAtlasHeadMh = holdHeadMh ?: holdHead,
            hitFxScale = hitFxScale,
            perfectColorArgb = perfectArgb
        )
        saveAll(ctx, listOf(item) + loadAll(ctx))
        return item
    }

    fun rename(ctx: Context, id: String, newName: String): String? {
        val clean = newName.trim()
        if (clean.isEmpty()) return "名称不能为空"
        val cur = loadAll(ctx)
        if (cur.none { it.id == id }) return "目标音符包已不存在"
        saveAll(ctx, cur.map { if (it.id == id) it.copy(name = clean) else it })
        return null
    }

    fun delete(ctx: Context, id: String): String? {
        val cur = loadAll(ctx)
        val target = cur.firstOrNull { it.id == id } ?: return "目标音符包已不存在"
        if (target.dirPath.isNotBlank()) {
            ModuleCacheHub.evictBitmapPrefix(target.dirPath)
            File(target.dirPath).deleteRecursively()
        }
        saveAll(ctx, cur.filterNot { it.id == id })
        if (getActiveId(ctx) == id) setActiveId(ctx, DEFAULT_ID)
        return null
    }

    fun decodeSpriteCached(item: PhiraRespackItem, spriteFile: String, maxDim: Int = 1024): Bitmap? {
        val f = File(item.dirPath, spriteFile)
        if (!f.isFile) return null
        return ModuleCacheHub.getOrDecodeBitmapBounded(f.absolutePath, maxDim = maxDim).first
    }

    fun decodeSpriteWithScale(item: PhiraRespackItem, spriteFile: String, maxDim: Int = 1024): Pair<Bitmap?, Int> {
        val f = File(item.dirPath, spriteFile)
        if (!f.isFile) return null to 1
        return ModuleCacheHub.getOrDecodeBitmapBounded(f.absolutePath, maxDim = maxDim)
    }

    fun decodeSpriteWithMeta(item: PhiraRespackItem, spriteFile: String, maxDim: Int = 1024): DecodedBitmapMeta {
        val f = File(item.dirPath, spriteFile)
        if (!f.isFile) return DecodedBitmapMeta(null, 1, 0, 0)
        return ModuleCacheHub.getOrDecodeBitmapWithMeta(f.absolutePath, maxDim = maxDim)
    }

    fun findAudioPath(item: PhiraRespackItem, baseName: String): String? {
        val dir = File(item.dirPath)
        if (!dir.isDirectory) return null
        val exts = listOf("ogg", "wav", "mp3", "m4a")
        for (ext in exts) {
            val f = File(dir, "$baseName.$ext")
            if (f.isFile && f.length() > 64L) return f.absolutePath
        }
        // Lazy self-heal: if pack was imported before audio extraction was enabled, extract from pack.zip automatically!
        val zipFile = File(dir, "pack.zip")
        if (zipFile.isFile) {
            try {
                ZipInputStream(zipFile.inputStream()).use { zis ->
                    var entry = zis.nextEntry
                    while (entry != null) {
                        if (!entry.isDirectory) {
                            val leaf = entry.name.substringAfterLast('/').lowercase(Locale.US)
                            val dot = leaf.lastIndexOf('.')
                            if (dot > 0) {
                                val stem = leaf.substring(0, dot)
                                val ext = leaf.substring(dot + 1)
                                if (stem in setOf("click", "drag", "flick") && ext in exts) {
                                    val dst = File(dir, leaf)
                                    if (!dst.isFile || dst.length() <= 64L) {
                                        dst.writeBytes(readEntryBytes(zis))
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            } catch (_: Throwable) {}
            for (ext in exts) {
                val f = File(dir, "$baseName.$ext")
                if (f.isFile && f.length() > 64L) return f.absolutePath
            }
        }
        return null
    }
}

/* ============================================================================
 * 2. Chapters & Charts Manager — Live Extracted Phigros Chapters (35 chapters,
 *    329 songs) + Persistent User Edits Overlay + Validate-Before-Mutate
 * ============================================================================ */

data class ChartDifficultySlot(
    val id: String,
    val label: String,
    val difficulty: Float,
    val charter: String,
    val chartFilePath: String = "",
    val fileName: String = ""
)

data class ManagedChart(
    val id: String,
    val title: String,
    val composer: String,
    val charter: String,
    val level: String,
    val fileName: String,
    val coverPath: String,
    val builtIn: Boolean,
    val hidden: Boolean = false,
    val difficulties: List<ChartDifficultySlot> = emptyList()
)

data class ManagedChapter(
    val id: String,
    val name: String,
    val subtitle: String,
    val builtIn: Boolean,
    val coverPath: String = "",
    val charts: List<ManagedChart> = emptyList()
)

private data class BuiltInOverride(
    val customName: String = "",
    val customSubtitle: String = "",
    val customCoverPath: String = "",
    val hiddenSongIds: Set<String> = emptySet(),
    val removedSongIds: Set<String> = emptySet(),
    val addedCharts: List<ManagedChart> = emptyList()
)

private data class UserChapterEdits(
    val customChapters: List<ManagedChapter> = emptyList(),
    val builtInOverrides: Map<String, BuiltInOverride> = emptyMap()
)

data class ChapterEditsSnapshot(
    val editedBuiltInIds: Set<String>
)

object ChapterLibraryStore {
    private fun rootDir(ctx: Context): File = File(ctx.filesDir, "phigros_chapters").apply { mkdirs() }
    private fun chartsDir(ctx: Context): File = File(rootDir(ctx), "charts").apply { mkdirs() }
    private fun coversDir(ctx: Context): File = File(rootDir(ctx), "covers").apply { mkdirs() }
    private fun editsFile(ctx: Context): File = File(rootDir(ctx), "user_edits_v2.json")

    private fun sanitizeDifficulty(v: Float): Float =
        if (v.isFinite()) v.coerceIn(0.0f, 99999.0f) else 15.0f

    fun parseDiffLabelAndValue(level: String): Pair<String, Float> {
        val up = level.uppercase(Locale.US)
        val label = when {
            up.contains("AT") -> "AT"
            up.contains("EZ") -> "EZ"
            up.contains("HD") -> "HD"
            up.contains("IN") -> "IN"
            else -> "IN"
        }
        val m = Regex("(\\d+(?:\\.\\d+)?)").find(level)
        val v = sanitizeDifficulty(m?.groupValues?.getOrNull(1)?.toFloatOrNull() ?: 15.0f)
        return label to v
    }

    fun effectiveDifficulties(chart: ManagedChart): List<ChartDifficultySlot> {
        if (chart.difficulties.isNotEmpty()) return chart.difficulties
        val (lbl, dv) = parseDiffLabelAndValue(chart.level)
        return listOf(
            ChartDifficultySlot(
                id = "diff_default",
                label = lbl,
                difficulty = dv,
                charter = chart.charter.ifBlank { "未知谱师" },
                chartFilePath = "",
                fileName = chart.fileName
            )
        )
    }

    fun formatDiffSummary(chart: ManagedChart): String {
        val diffs = effectiveDifficulties(chart)
        if (diffs.size <= 1) {
            val d = diffs.first()
            return "${d.label} Lv.${formatDiffNumber(d.difficulty)}"
        }
        return diffs.joinToString(" / ") { "${it.label} ${formatDiffNumber(it.difficulty)}" }
    }

    private fun formatDiffNumber(v: Float): String {
        val iv = v.toInt()
        return if (kotlin.math.abs(v - iv) < 0.05f) iv.toString() else String.format(Locale.US, "%.1f", v)
    }

    fun copyDifficultyChartFile(ctx: Context, chartId: String, slotId: String, uri: Uri): Pair<String, String> {
        val display = StoragePermissionHelper.queryDisplayName(ctx, uri)
        val ext = display.substringAfterLast('.', "").lowercase(Locale.US).let { e ->
            if (e in setOf("json", "pez", "zip", "pec")) e else "pez"
        }
        val destDir = File(chartsDir(ctx), chartId).apply { mkdirs() }
        val dest = File(destDir, "diff_${slotId}_${System.currentTimeMillis()}.$ext")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dest).use { out -> input.copyTo(out) }
        } ?: throw IllegalStateException("无法读取所选谱面文件")
        return dest.absolutePath to display
    }

    private fun updateChartInEdits(
        ctx: Context,
        chapterId: String,
        chartId: String,
        transform: (ManagedChart) -> ManagedChart
    ): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (target.charts.none { it.id == chartId }) return "校验失败：该自制谱已不存在"
        val edits = loadUserEdits(ctx)
        fun patch(list: List<ManagedChart>) = list.map { c -> if (c.id == chartId) transform(c) else c }
        if (!target.builtIn) {
            saveUserEdits(ctx, edits.copy(customChapters = edits.customChapters.map { ch ->
                if (ch.id == chapterId) ch.copy(charts = patch(ch.charts)) else ch
            }))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to prev.copy(addedCharts = patch(prev.addedCharts)))))
        }
        return null
    }

    fun addChartDifficulty(
        ctx: Context,
        chapterId: String,
        chartId: String,
        label: String,
        difficulty: Float,
        charter: String,
        chartUri: Uri?
    ): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        val cur = target.charts.firstOrNull { it.id == chartId } ?: return "校验失败：该自制谱已不存在"
        val curDiffs = effectiveDifficulties(cur)
        if (curDiffs.size >= 4) return "最多支持 4 个难度（EZ / HD / IN / AT）"
        val slotId = "diff_${System.currentTimeMillis()}"
        val (filePath, fileName) = if (chartUri != null) {
            try {
                copyDifficultyChartFile(ctx, chartId, slotId, chartUri)
            } catch (t: Throwable) {
                return "导入难度谱面失败：${t.message}"
            }
        } else {
            "" to cur.fileName
        }
        val cleanLabel = label.trim().uppercase(Locale.US).ifEmpty { "AT" }
        val newSlot = ChartDifficultySlot(
            id = slotId,
            label = cleanLabel,
            difficulty = sanitizeDifficulty(difficulty),
            charter = charter.trim().ifEmpty { cur.charter },
            chartFilePath = filePath,
            fileName = fileName
        )
        return updateChartInEdits(ctx, chapterId, chartId) { c ->
            val updatedDiffs = effectiveDifficulties(c) + newSlot
            val updatedChart = c.copy(difficulties = updatedDiffs)
            updatedChart.copy(level = formatDiffSummary(updatedChart))
        }
    }

    fun updateChartDifficulty(
        ctx: Context,
        chapterId: String,
        chartId: String,
        slotId: String,
        label: String,
        difficulty: Float,
        charter: String,
        chartUri: Uri?
    ): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        val cur = target.charts.firstOrNull { it.id == chartId } ?: return "校验失败：该自制谱已不存在"
        val curDiffs = effectiveDifficulties(cur)
        val oldSlot = curDiffs.firstOrNull { it.id == slotId } ?: return "校验失败：该难度已不存在"
        val replacedFile = if (chartUri != null) {
            try {
                copyDifficultyChartFile(ctx, chartId, slotId, chartUri)
            } catch (t: Throwable) {
                return "导入难度谱面失败：${t.message}"
            }
        } else null
        if (replacedFile != null && oldSlot.chartFilePath.isNotBlank() && oldSlot.chartFilePath != replacedFile.first) {
            runCatching { File(oldSlot.chartFilePath).delete() }
        }
        val cleanLabel = label.trim().uppercase(Locale.US).ifEmpty { oldSlot.label }
        return updateChartInEdits(ctx, chapterId, chartId) { c ->
            val updatedDiffs = effectiveDifficulties(c).map { d ->
                if (d.id != slotId) d
                else d.copy(
                    label = cleanLabel,
                    difficulty = sanitizeDifficulty(difficulty),
                    charter = charter.trim().ifEmpty { d.charter },
                    chartFilePath = replacedFile?.first ?: d.chartFilePath,
                    fileName = replacedFile?.second ?: d.fileName
                )
            }
            val updatedChart = c.copy(
                charter = updatedDiffs.firstOrNull()?.charter ?: c.charter,
                difficulties = updatedDiffs
            )
            updatedChart.copy(level = formatDiffSummary(updatedChart))
        }
    }

    fun removeChartDifficulty(ctx: Context, chapterId: String, chartId: String, slotId: String): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        val cur = target.charts.firstOrNull { it.id == chartId } ?: return "校验失败：该自制谱已不存在"
        val curDiffs = effectiveDifficulties(cur)
        if (curDiffs.size <= 1) return "至少需要保留 1 个难度"
        val removing = curDiffs.firstOrNull { it.id == slotId } ?: return "校验失败：该难度已不存在"
        if (removing.chartFilePath.isNotBlank()) {
            runCatching { File(removing.chartFilePath).delete() }
        }
        return updateChartInEdits(ctx, chapterId, chartId) { c ->
            val updatedDiffs = effectiveDifficulties(c).filterNot { it.id == slotId }
            val updatedChart = c.copy(
                charter = updatedDiffs.firstOrNull()?.charter ?: c.charter,
                difficulties = updatedDiffs
            )
            updatedChart.copy(level = formatDiffSummary(updatedChart))
        }
    }

    fun exportEditsSnapshot(ctx: Context): ChapterEditsSnapshot {
        val edits = loadUserEdits(ctx)
        return ChapterEditsSnapshot(editedBuiltInIds = edits.builtInOverrides.keys.toSet())
    }

    fun hasUnappliedChanges(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences("phigros_content_ui", Context.MODE_PRIVATE)
        val editRev = sp.getInt("pending_chapters_edit_rev", 0)
        val appliedRev = sp.getInt("applied_chapters_rev", 0)
        if (editRev > appliedRev) return true
        val edits = loadUserEdits(ctx)
        val hasAnyEdits = edits.customChapters.isNotEmpty() || edits.builtInOverrides.isNotEmpty()
        return hasAnyEdits && !PhiraChartBundleBuilder.appliedBundleFile(ctx).isFile
    }

    private fun markPendingEdit(ctx: Context) {
        val sp = ctx.getSharedPreferences("phigros_content_ui", Context.MODE_PRIVATE)
        val cur = maxOf(sp.getInt("pending_chapters_edit_rev", 0), sp.getInt("applied_chapters_rev", 0))
        sp.edit().putInt("pending_chapters_edit_rev", cur + 1).commit()
    }

    /**
     * Merges live-extracted Phigros APK catalog (from ModuleCacheHub) with persistent user edits.
     * Never loses custom chapters or overrides when Phigros updates or cache refreshes.
     */
    fun loadMerged(ctx: Context, forceRefreshGame: Boolean = false): List<ManagedChapter> {
        val gameCat = ModuleCacheHub.getOrExtractCatalog(ctx, forceRefresh = forceRefreshGame)
        val edits = loadUserEdits(ctx)
        val result = ArrayList<ManagedChapter>(edits.customChapters.size + (gameCat?.chapters?.size ?: 0))

        // 1. User Custom Chapters first
        result.addAll(edits.customChapters)

        // 2. Live Extracted Built-in Phigros Chapters with user overrides overlaid
        if (gameCat != null) {
            for (ec in gameCat.chapters) {
                val chId = "game_${ec.code}"
                val ov = edits.builtInOverrides[chId]
                val charts = ArrayList<ManagedChart>(ec.songIds.size + (ov?.addedCharts?.size ?: 0))
                if (ov != null) {
                    charts.addAll(ov.addedCharts)
                }
                for (sid in ec.songIds) {
                    if (ov != null && sid in ov.removedSongIds) continue
                    val song = gameCat.songsById[sid]
                    charts.add(
                        ManagedChart(
                            id = "builtin_$sid",
                            title = song?.name ?: sid.substringBefore('.'),
                            composer = song?.composer ?: "Phigros",
                            charter = song?.mainCharter() ?: "Pigeon Games",
                            level = song?.formatDiffSummary() ?: "内置谱面",
                            fileName = sid,
                            coverPath = "",
                            builtIn = true,
                            hidden = ov != null && sid in ov.hiddenSongIds
                        )
                    )
                }
                result.add(
                    ManagedChapter(
                        id = chId,
                        name = ov?.customName?.takeIf { it.isNotBlank() } ?: ec.displayTitle,
                        subtitle = ov?.customSubtitle?.takeIf { it.isNotBlank() } ?: ec.displaySubtitle,
                        builtIn = true,
                        coverPath = ov?.customCoverPath ?: "",
                        charts = charts
                    )
                )
            }
        }
        return result
    }

    /**
     * Validate-Before-Mutate guard:
     * 1) Revalidates game catalog cache if installed Phigros APK changed.
     * 2) Confirms target chapter ID still exists before allowing any mutation.
     */
    private fun validateChapterExists(ctx: Context, chapterId: String): Pair<ManagedChapter?, String?> {
        if (ModuleCacheHub.isCatalogStale(ctx)) {
            ModuleCacheHub.getOrExtractCatalog(ctx, forceRefresh = true)
        }
        val current = loadMerged(ctx, forceRefreshGame = false)
        val found = current.firstOrNull { it.id == chapterId }
            ?: return null to "校验失败：章节已不存在或游戏版本已变更，已刷新最新章节列表"
        return found to null
    }

    fun createCustomChapter(ctx: Context, name: String, subtitle: String, coverUri: Uri?): ManagedChapter {
        val id = "custom_ch_${System.currentTimeMillis()}"
        val coverPath = if (coverUri != null) copyCoverImage(ctx, id, coverUri) else ""
        val ch = ManagedChapter(
            id = id,
            name = name.trim().ifEmpty { "未命名自制章节" },
            subtitle = subtitle.trim().ifEmpty { "自制谱章节" },
            builtIn = false,
            coverPath = coverPath,
            charts = emptyList()
        )
        val edits = loadUserEdits(ctx)
        saveUserEdits(ctx, edits.copy(customChapters = listOf(ch) + edits.customChapters))
        return ch
    }

    fun updateChapterMeta(ctx: Context, chapterId: String, newName: String, newSubtitle: String, newCoverUri: Uri? = null): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        val edits = loadUserEdits(ctx)
        val newCover = if (newCoverUri != null) copyCoverImage(ctx, chapterId, newCoverUri) else null
        if (!target.builtIn) {
            val updated = edits.customChapters.map { ch ->
                if (ch.id != chapterId) ch
                else ch.copy(
                    name = newName.trim().ifEmpty { ch.name },
                    subtitle = newSubtitle.trim(),
                    coverPath = newCover ?: ch.coverPath
                )
            }
            saveUserEdits(ctx, edits.copy(customChapters = updated))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            val next = prev.copy(
                customName = newName.trim(),
                customSubtitle = newSubtitle.trim(),
                customCoverPath = newCover ?: prev.customCoverPath
            )
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to next)))
        }
        return null
    }

    fun deleteCustomChapter(ctx: Context, chapterId: String): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (target.builtIn) return "游戏内置章节不可删除，如需清空曲目可逐首移除或隐藏"
        val edits = loadUserEdits(ctx)
        if (target.coverPath.isNotBlank()) {
            ModuleCacheHub.evictBitmapPrefix(target.coverPath)
            File(target.coverPath).delete()
        }
        saveUserEdits(ctx, edits.copy(customChapters = edits.customChapters.filterNot { it.id == chapterId }))
        return null
    }

    fun restoreBuiltInChapter(ctx: Context, chapterId: String): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (!target.builtIn) return "仅游戏内置章节支持还原默认"
        val edits = loadUserEdits(ctx)
        saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides - chapterId))
        return null
    }

    fun importPhiraChart(ctx: Context, uri: Uri, chapterId: String): Pair<ManagedChart?, String?> {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return null to err

        val fileName = StoragePermissionHelper.queryDisplayName(ctx, uri)
        val id = "chart_${System.currentTimeMillis()}"
        val destDir = File(chartsDir(ctx), id).apply { mkdirs() }
        val packFile = File(destDir, "chart.pez")
        ctx.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(packFile).use { out -> input.copyTo(out) }
        } ?: return null to "无法读取所选谱面文件"

        var title = fileName.substringBeforeLast('.')
        var composer = "未知曲师"
        var charter = "未知谱师"
        var level = "IN Lv.?"
        var pictureName = ""
        val imageCandidates = LinkedHashMap<String, ByteArray>()

        ZipInputStream(packFile.inputStream()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val leaf = entry.name.substringAfterLast('/')
                    val low = leaf.lowercase(Locale.US)
                    if (low == "info.txt" || low == "info.yml" || low == "info.yaml") {
                        val meta = parseKeyValueLines(readEntryText(zis))
                        meta["name"]?.takeIf { it.isNotBlank() }?.let { title = it }
                        meta["composer"]?.takeIf { it.isNotBlank() }?.let { composer = it }
                        meta["charter"]?.takeIf { it.isNotBlank() }?.let { charter = it }
                        meta["level"]?.takeIf { it.isNotBlank() }?.let { level = it }
                        (meta["picture"] ?: meta["illustration"])?.takeIf { it.isNotBlank() }?.let { pictureName = it }
                    } else if (low.endsWith(".png") || low.endsWith(".jpg") || low.endsWith(".jpeg") || low.endsWith(".webp")) {
                        val bytes = readEntryBytes(zis)
                        if (bytes.size <= 8 * 1024 * 1024) imageCandidates[leaf] = bytes
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        var coverPath = ""
        val coverBytes = if (pictureName.isNotBlank()) {
            imageCandidates.entries.firstOrNull { it.key.equals(pictureName.substringAfterLast('/'), ignoreCase = true) }?.value
                ?: imageCandidates.values.firstOrNull()
        } else {
            imageCandidates.values.firstOrNull()
        }
        if (coverBytes != null) {
            val cf = File(destDir, "cover.img")
            cf.writeBytes(coverBytes)
            coverPath = cf.absolutePath
        }

        val (initLabel, initDiffVal) = parseDiffLabelAndValue(level)
        val initialDiffs = listOf(
            ChartDifficultySlot(
                id = "diff_main_${System.currentTimeMillis()}",
                label = initLabel,
                difficulty = initDiffVal,
                charter = charter,
                chartFilePath = "",
                fileName = fileName
            )
        )
        val chart = ManagedChart(
            id = id,
            title = title,
            composer = composer,
            charter = charter,
            level = level,
            fileName = fileName,
            coverPath = coverPath,
            builtIn = false,
            hidden = false,
            difficulties = initialDiffs
        )

        val edits = loadUserEdits(ctx)
        if (!target.builtIn) {
            val updated = edits.customChapters.map { ch ->
                if (ch.id == chapterId) ch.copy(charts = listOf(chart) + ch.charts) else ch
            }
            saveUserEdits(ctx, edits.copy(customChapters = updated))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            val next = prev.copy(addedCharts = listOf(chart) + prev.addedCharts)
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to next)))
        }
        return chart to null
    }

    fun addBuiltInSongToChapter(ctx: Context, chapterId: String, song: ExtractedSong): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        val chart = ManagedChart(
            id = "ref_${System.currentTimeMillis()}_${song.songsId.hashCode()}",
            title = song.name,
            composer = song.composer,
            charter = song.mainCharter(),
            level = song.formatDiffSummary(),
            fileName = song.songsId,
            coverPath = "",
            builtIn = true,
            hidden = false
        )
        val edits = loadUserEdits(ctx)
        if (!target.builtIn) {
            val updated = edits.customChapters.map { ch ->
                if (ch.id == chapterId) ch.copy(charts = listOf(chart) + ch.charts) else ch
            }
            saveUserEdits(ctx, edits.copy(customChapters = updated))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            val next = prev.copy(
                removedSongIds = prev.removedSongIds - song.songsId,
                hiddenSongIds = prev.hiddenSongIds - song.songsId,
                addedCharts = if (target.charts.any { it.fileName == song.songsId }) prev.addedCharts else listOf(chart) + prev.addedCharts
            )
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to next)))
        }
        return null
    }

    fun toggleHideChart(ctx: Context, chapterId: String, chart: ManagedChart): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (target.charts.none { it.id == chart.id }) return "校验失败：该曲目已不在当前章节中"
        val edits = loadUserEdits(ctx)
        if (!target.builtIn) {
            val updated = edits.customChapters.map { ch ->
                if (ch.id != chapterId) ch
                else ch.copy(charts = ch.charts.map { c -> if (c.id == chart.id) c.copy(hidden = !c.hidden) else c })
            }
            saveUserEdits(ctx, edits.copy(customChapters = updated))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            val isNativeEntry = chart.id == "builtin_${chart.fileName}"
            val next = if (isNativeEntry) {
                val nextHidden = if (chart.fileName in prev.hiddenSongIds) prev.hiddenSongIds - chart.fileName else prev.hiddenSongIds + chart.fileName
                prev.copy(hiddenSongIds = nextHidden)
            } else {
                prev.copy(addedCharts = prev.addedCharts.map { c -> if (c.id == chart.id) c.copy(hidden = !c.hidden) else c })
            }
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to next)))
        }
        return null
    }

    fun removeChartFromChapter(ctx: Context, chapterId: String, chart: ManagedChart): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (target.charts.none { it.id == chart.id }) return "校验失败：该曲目已不在当前章节中"
        val edits = loadUserEdits(ctx)
        if (!target.builtIn) {
            val updated = edits.customChapters.map { ch ->
                if (ch.id != chapterId) ch
                else ch.copy(charts = ch.charts.filterNot { it.id == chart.id })
            }
            saveUserEdits(ctx, edits.copy(customChapters = updated))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            val isNativeEntry = chart.id == "builtin_${chart.fileName}"
            val next = if (isNativeEntry) {
                prev.copy(removedSongIds = prev.removedSongIds + chart.fileName)
            } else {
                prev.copy(addedCharts = prev.addedCharts.filterNot { it.id == chart.id })
            }
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to next)))
        }
        return null
    }

    fun updateCustomChartMeta(ctx: Context, chapterId: String, chartId: String, title: String, composer: String, charter: String, level: String): String? {
        val (target, err) = validateChapterExists(ctx, chapterId)
        if (target == null) return err
        if (target.charts.none { it.id == chartId }) return "校验失败：该自制谱已不存在"
        val edits = loadUserEdits(ctx)
        fun patch(list: List<ManagedChart>) = list.map { c ->
            if (c.id != chartId) c
            else c.copy(
                title = title.trim().ifEmpty { c.title },
                composer = composer.trim().ifEmpty { c.composer },
                charter = charter.trim().ifEmpty { c.charter },
                level = level.trim().ifEmpty { c.level }
            )
        }
        if (!target.builtIn) {
            saveUserEdits(ctx, edits.copy(customChapters = edits.customChapters.map { ch -> if (ch.id == chapterId) ch.copy(charts = patch(ch.charts)) else ch }))
        } else {
            val prev = edits.builtInOverrides[chapterId] ?: BuiltInOverride()
            saveUserEdits(ctx, edits.copy(builtInOverrides = edits.builtInOverrides + (chapterId to prev.copy(addedCharts = patch(prev.addedCharts)))))
        }
        return null
    }

    fun getAllExtractedSongs(ctx: Context): List<ExtractedSong> {
        return ModuleCacheHub.getOrExtractCatalog(ctx)?.songsById?.values?.toList() ?: emptyList()
    }

    private fun copyCoverImage(ctx: Context, id: String, uri: Uri): String {
        return try {
            val dest = File(coversDir(ctx), "$id.img")
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dest).use { out -> input.copyTo(out) }
            }
            ModuleCacheHub.evictBitmapPrefix(dest.absolutePath)
            dest.absolutePath
        } catch (_: Throwable) {
            ""
        }
    }

    private fun loadUserEdits(ctx: Context): UserChapterEdits {
        val f = editsFile(ctx)
        if (!f.isFile) return UserChapterEdits()
        return try {
            val root = JSONObject(f.readText(StandardCharsets.UTF_8))
            val customArr = root.optJSONArray("custom") ?: JSONArray()
            val customList = buildList {
                for (i in 0 until customArr.length()) {
                    val o = customArr.getJSONObject(i)
                    add(
                        ManagedChapter(
                            id = o.getString("id"),
                            name = o.optString("name"),
                            subtitle = o.optString("subtitle"),
                            builtIn = false,
                            coverPath = o.optString("cover"),
                            charts = decodeChartArray(o.optJSONArray("charts"))
                        )
                    )
                }
            }
            val ovObj = root.optJSONObject("overrides") ?: JSONObject()
            val ovMap = LinkedHashMap<String, BuiltInOverride>()
            val keys = ovObj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val o = ovObj.getJSONObject(k)
                ovMap[k] = BuiltInOverride(
                    customName = o.optString("name"),
                    customSubtitle = o.optString("sub"),
                    customCoverPath = o.optString("cover"),
                    hiddenSongIds = decodeStrSet(o.optJSONArray("hidden")),
                    removedSongIds = decodeStrSet(o.optJSONArray("removed")),
                    addedCharts = decodeChartArray(o.optJSONArray("added"))
                )
            }
            UserChapterEdits(customList, ovMap)
        } catch (_: Throwable) {
            UserChapterEdits()
        }
    }

    private fun saveUserEdits(ctx: Context, edits: UserChapterEdits) {
        val root = JSONObject()
        val customArr = JSONArray()
        edits.customChapters.forEach { ch ->
            val o = JSONObject()
            o.put("id", ch.id)
            o.put("name", ch.name)
            o.put("subtitle", ch.subtitle)
            o.put("cover", ch.coverPath)
            o.put("charts", encodeChartArray(ch.charts))
            customArr.put(o)
        }
        root.put("custom", customArr)

        val ovObj = JSONObject()
        edits.builtInOverrides.forEach { (k, ov) ->
            val o = JSONObject()
            o.put("name", ov.customName)
            o.put("sub", ov.customSubtitle)
            o.put("cover", ov.customCoverPath)
            o.put("hidden", encodeStrSet(ov.hiddenSongIds))
            o.put("removed", encodeStrSet(ov.removedSongIds))
            o.put("added", encodeChartArray(ov.addedCharts))
            ovObj.put(k, o)
        }
        root.put("overrides", ovObj)
        editsFile(ctx).writeText(root.toString(2), StandardCharsets.UTF_8)
        markPendingEdit(ctx)
    }

    private fun decodeChartArray(arr: JSONArray?): List<ManagedChart> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val co = arr.getJSONObject(i)
                val diffsArr = co.optJSONArray("diffs")
                val diffs = if (diffsArr != null) {
                    buildList {
                        for (j in 0 until diffsArr.length()) {
                            val d = diffsArr.optJSONObject(j) ?: continue
                            add(
                                ChartDifficultySlot(
                                    id = d.optString("id", "diff_$j"),
                                    label = d.optString("label", "IN"),
                                    difficulty = d.optDouble("diff", 15.0).toFloat(),
                                    charter = d.optString("charter", ""),
                                    chartFilePath = d.optString("path", ""),
                                    fileName = d.optString("file", "")
                                )
                            )
                        }
                    }
                } else emptyList()
                add(
                    ManagedChart(
                        id = co.optString("id"),
                        title = co.optString("title"),
                        composer = co.optString("composer"),
                        charter = co.optString("charter"),
                        level = co.optString("level"),
                        fileName = co.optString("file"),
                        coverPath = co.optString("cover"),
                        builtIn = co.optBoolean("builtIn", false),
                        hidden = co.optBoolean("hidden", false),
                        difficulties = diffs
                    )
                )
            }
        }
    }

    private fun encodeChartArray(charts: List<ManagedChart>): JSONArray {
        val ca = JSONArray()
        charts.forEach { c ->
            val co = JSONObject()
            co.put("id", c.id)
            co.put("title", c.title)
            co.put("composer", c.composer)
            co.put("charter", c.charter)
            co.put("level", c.level)
            co.put("file", c.fileName)
            co.put("cover", c.coverPath)
            co.put("builtIn", c.builtIn)
            co.put("hidden", c.hidden)
            if (c.difficulties.isNotEmpty()) {
                val da = JSONArray()
                c.difficulties.forEach { d ->
                    val doObj = JSONObject()
                    doObj.put("id", d.id)
                    doObj.put("label", d.label)
                    doObj.put("diff", d.difficulty.toDouble())
                    doObj.put("charter", d.charter)
                    doObj.put("path", d.chartFilePath)
                    doObj.put("file", d.fileName)
                    da.put(doObj)
                }
                co.put("diffs", da)
            }
            ca.put(co)
        }
        return ca
    }

    private fun decodeStrSet(arr: JSONArray?): Set<String> {
        if (arr == null) return emptySet()
        val s = LinkedHashSet<String>()
        for (i in 0 until arr.length()) s.add(arr.getString(i))
        return s
    }

    private fun encodeStrSet(set: Set<String>): JSONArray {
        val a = JSONArray()
        set.forEach { a.put(it) }
        return a
    }
}

private fun readEntryBytes(zis: ZipInputStream): ByteArray {
    val bos = ByteArrayOutputStream()
    val buf = ByteArray(8192)
    var n: Int
    while (zis.read(buf).also { n = it } >= 0) bos.write(buf, 0, n)
    return bos.toByteArray()
}

private fun readEntryText(zis: ZipInputStream): String = String(readEntryBytes(zis), StandardCharsets.UTF_8)

private fun parseKeyValueLines(raw: String): Map<String, String> {
    val map = LinkedHashMap<String, String>()
    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEach
        val idx = trimmed.indexOf(':')
        if (idx > 0) {
            val k = trimmed.substring(0, idx).trim().lowercase(Locale.US)
            val v = trimmed.substring(idx + 1).trim().trim('"', '\'')
            map[k] = v
        }
    }
    return map
}

private fun parseIntPair(raw: String): Pair<Int, Int>? {
    val nums = Regex("\\d+").findAll(raw).mapNotNull { it.value.toIntOrNull() }.toList()
    return if (nums.size >= 2) nums[0] to nums[1] else null
}

private fun parseHexColor(raw: String): Int? {
    val clean = raw.trim().removePrefix("0x").removePrefix("#")
    return try {
        val v = clean.toLong(16)
        if (clean.length <= 6) (0xFF000000L or v).toInt() else v.toInt()
    } catch (_: Throwable) {
        null
    }
}
