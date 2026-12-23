package com.phigros.next.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.LruCache
import com.phigros.next.ModuleAssets
import com.phigros.next.RksEngine
import com.phigros.next.Store
import com.phigros.next.TargetGame
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipFile

data class ExtractedSong(
    val songsId: String,
    val name: String,
    val composer: String,
    val illustrator: String,
    val charters: List<String>,
    val difficulties: List<Float>
) {
    fun formatDiffSummary(): String {
        val labels = arrayOf("EZ", "HD", "IN", "AT")
        val parts = mutableListOf<String>()
        for (i in 0 until minOf(labels.size, difficulties.size)) {
            val d = difficulties[i]
            if (d > 0.05f) {
                parts.add(String.format(Locale.US, "%s %.1f", labels[i], d))
            }
        }
        return if (parts.isEmpty()) "未知定数" else parts.joinToString(" / ")
    }

    fun mainCharter(): String {
        val distinct = charters.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        return when {
            distinct.isEmpty() -> "Pigeon Games"
            distinct.size == 1 -> distinct[0]
            else -> distinct.take(2).joinToString(" / ")
        }
    }
}

data class ExtractedChapter(
    val code: String,
    val titleKey: String,
    val subtitleKey: String,
    val banner: String,
    val displayTitle: String,
    val displaySubtitle: String,
    val songIds: List<String>
)

data class ExtractedGameCatalog(
    val apkVersionName: String,
    val apkVersionCode: Long,
    val apkLastUpdateTime: Long,
    val extractedAt: Long,
    val chapters: List<ExtractedChapter>,
    val songsById: Map<String, ExtractedSong>
)

data class DecodedBitmapMeta(
    val bitmap: Bitmap?,
    val sampleSize: Int,
    val rawWidth: Int,
    val rawHeight: Int
)

data class CacheStats(
    val hasCatalog: Boolean,
    val versionLabel: String,
    val chapterCount: Int,
    val songCount: Int,
    val gameNoteCount: Int,
    val extractedAt: Long,
    val bitmapEntries: Int,
    val bitmapMemoryKb: Int,
    val diskCacheKb: Long
)

/**
 * Live runtime extractor reading Phigros's own installed APK (`assets/bin/Data/level0`)
 * with zero external libraries (~15ms), producing ALL real built-in chapters and ALL real songs.
 */
object PhigrosApkExtractor {
    private const val PHIGROS_PKG = "com.PigeonGames.Phigros"

    private val ANCHOR_BYTES: ByteArray = byteArrayOf(
        0x06, 0x00, 0x00, 0x00,
        'S'.code.toByte(), 'i'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(),
        'l'.code.toByte(), 'e'.code.toByte(), 0x00, 0x00,
        0x13, 0x00, 0x00, 0x00,
        '\\'.code.toByte(), 'C'.code.toByte(), 'h'.code.toByte(), 'a'.code.toByte(),
        'p'.code.toByte(), 't'.code.toByte(), 'e'.code.toByte(), 'r'.code.toByte(),
        'S'.code.toByte(), 'i'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(),
        'l'.code.toByte(), 'e'.code.toByte(), 'T'.code.toByte(), 'i'.code.toByte(),
        't'.code.toByte(), 'l'.code.toByte(), 'e'.code.toByte(), 0x00
    )

    private val TITLE_MAP = mapOf(
        "\\ChapterSingleTitle" to "单曲精选集",
        "\\ChapterLegacyTitle" to "过去的章节 (Legacy)",
        "\\ChapterMainStory5Title" to "第五章 · 霓虹灯牌",
        "\\ChapterMainStory6Title" to "第六章 · 方舟蜃景",
        "\\ChapterMainStory7Title" to "第七章 · 时钟链接",
        "\\ChapterMainStory8Title" to "第八章 · 凌日潮汐",
        "\\ChapterMainStory9Title" to "第九章",
        "\\ChapterSideStory1Title" to "支线章节一 · 忘忧宫",
        "\\ChapterSideStory2Title" to "支线章节二 · 弭刻日",
        "\\ChapterSideStory3Title" to "支线章节三 · 盗乐行",
        "\\ChapterSideStory4Title" to "支线章节四 · 无相乡",
        "\\ChapterVividStasisTitle" to "vivid/stasis 精选集",
        "\\ChapterCytus2Title" to "Cytus II 精选集",
        "\\ChapterLiminalityTitle" to "Liminality 精选集",
        "\\ChapterMaimaiTitle" to "舞萌 DX (maimai) 精选集",
        "\\ChapterOngekiTitle" to "音击 (オンゲキ) 精选集",
        "\\ChapterImmaculeeSekaiTitle" to "Immaculée Sekai 精选集",
        "\\ChapterEGTSTitle" to "EGTS 精选集",
        "\\ChapterRhythmMasterTitle" to "节奏大师精选集",
        "\\ChapterTAKUMI3Title" to "TAKUMI³ 精选集",
        "\\ChapterSHINOBISLASHTitle" to "SHINOBI SLASH 精选集",
        "\\ChapterParadigmRebootTitle" to "Paradigm: Reboot 精选集",
        "\\ChapterCHUNITHMTitle" to "中二节奏 (CHUNITHM) 精选集",
        "\\ChapterRotaenoTitle" to "旋转音律 (Rotaeno) 精选集",
        "\\ChapterCamelliaTitle" to "かめりあ (Camellia) 精选集",
        "\\ChapterOverRapidTitle" to "OverRapid 精选集",
        "\\ChapterTEA12Title" to "茶鸣拾贰律精选集",
        "\\ChapterJMTTitle" to "姜米條精选集",
        "\\ChapterLanotaTitle" to "Lanota 精选集",
        "\\ChapterKALPATitle" to "KALPA 精选集",
        "\\ChapterMuseDashTitle" to "Muse Dash 精选集",
        "\\ChapterWaveatTitle" to "WAVEAT 精选集",
        "\\ChapterGoodTitle" to "GOOD 精选集",
        "\\ChapterHyunTitle" to "HyuN 精选集",
        "\\ChapterRSTTitle" to "Rising Sun Traxx 精选集",
        "\\ChapterRizlineTitle" to "Rizline 精选集"
    )

    private val SUBTITLE_MAP = mapOf(
        "\\ChapterExtraSubTitle" to "游戏内置 · 联动 / 精选集",
        "\\ChapterCamelliaSubTitle" to "游戏内置 · 个人精选集",
        "\\ChapterMainStory5SubTitle" to "主线章节 · Neon Sign",
        "\\ChapterMainStory6SubTitle" to "主线章节 · Mirage",
        "\\ChapterMainStory7SubTitle" to "主线章节 · Clock Paradox",
        "\\ChapterMainStory8SubTitle" to "主线章节 · Transit Tide",
        "\\ChapterMainStory9SubTitle" to "主线章节 · 4.1.0",
        "\\ChapterSideStory1SubTitle" to "支线章节 · Side Story 1",
        "\\ChapterSideStory2SubTitle" to "支线章节 · Side Story 2",
        "\\ChapterSideStory3SubTitle" to "支线章节 · Side Story 3",
        "\\ChapterSideStory4SubTitle" to "支线章节 · Side Story 4"
    )

    data class InstalledApkStamp(
        val sourceDir: String,
        val versionName: String,
        val versionCode: Long,
        val lastUpdateTime: Long
    )

    fun inspectInstalledApk(context: Context): InstalledApkStamp? {
        return try {
            val targetPkg = if (Store.EMBEDDED_OFFLINE_MODE) context.packageName else PHIGROS_PKG
            val pi = context.packageManager.getPackageInfo(targetPkg, 0)
            val ai = pi.applicationInfo ?: return null
            val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
            InstalledApkStamp(
                sourceDir = ai.sourceDir,
                versionName = pi.versionName ?: "?",
                versionCode = code,
                lastUpdateTime = pi.lastUpdateTime
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun extractLive(context: Context): ExtractedGameCatalog? {
        val stamp = inspectInstalledApk(context) ?: return null
        val level0Bytes = try {
            ZipFile(stamp.sourceDir).use { zip ->
                val entry = zip.getEntry("assets/bin/Data/level0") ?: return null
                zip.getInputStream(entry).use { it.readBytes() }
            }
        } catch (_: Throwable) {
            return null
        }
        return parseLevel0Bytes(level0Bytes, stamp)
    }

    private fun parseLevel0Bytes(raw: ByteArray, stamp: InstalledApkStamp): ExtractedGameCatalog? {
        val anchorIdx = indexOfBytes(raw, ANCHOR_BYTES)
        if (anchorIdx < 4) return null

        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        var pos = anchorIdx - 4
        // 4.2.0 (163) appended one u32 to each song's levelMods/flags tail (24 -> 28).
        val songTail = if (stamp.versionCode >= 163) 28 else 24

        fun readU32(): Int {
            val v = buf.getInt(pos)
            pos += 4
            return v
        }

        fun readF32(): Float {
            val v = buf.getFloat(pos)
            pos += 4
            return v
        }

        fun readStr(): String {
            val len = readU32()
            if (len < 0 || len > 32768 || pos + len > raw.size) {
                throw IllegalStateException("Invalid string len=$len at $pos")
            }
            val s = if (len == 0) "" else String(raw, pos, len, StandardCharsets.UTF_8)
            pos += (len + 3) and 3.inv()
            return s
        }

        fun readStrArray(): List<String> {
            val cnt = readU32()
            if (cnt < 0 || cnt > 4096) throw IllegalStateException("Invalid array len=$cnt at $pos")
            if (cnt == 0) return emptyList()
            val list = ArrayList<String>(cnt)
            for (i in 0 until cnt) list.add(readStr())
            return list
        }

        return try {
            val chCount = readU32()
            if (chCount <= 0 || chCount > 500) return null
            val chapters = ArrayList<ExtractedChapter>(chCount)
            for (ci in 0 until chCount) {
                val chCode = readStr()
                val titleKey = readStr()
                val subKey = readStr()
                val banner = readStr()
                val sc = readU32()
                if (sc < 0 || sc > 2000) return null
                val sids = ArrayList<String>(sc)
                for (si in 0 until sc) {
                    val sid = readStr()
                    readU32() // unlockType
                    readStrArray() // unlockInfo
                    readU32() // secretType
                    readStrArray() // secretInfo
                    sids.add(sid)
                }
                readU32() // unlockMode
                for (k in 0 until 5) readStr() // unlockFlag, unlockTip, fakeCoverFlag, fakeCoverCode, fakeCoverBlurCode

                val displayTitle = TITLE_MAP[titleKey] ?: banner.ifBlank { chCode }
                val displaySub = SUBTITLE_MAP[subKey] ?: when {
                    chCode == "Single" -> "游戏内置 · 独立单曲合集"
                    chCode == "MainStoryLegacy" -> "游戏内置 · 过去的章节"
                    banner.isNotBlank() -> "游戏内置 · $banner"
                    else -> "游戏内置章节"
                }
                chapters.add(
                    ExtractedChapter(
                        code = chCode,
                        titleKey = titleKey,
                        subtitleKey = subKey,
                        banner = banner,
                        displayTitle = displayTitle,
                        displaySubtitle = displaySub,
                        songIds = sids
                    )
                )
            }

            // Parse the 3 consecutive SongsItem pools (MainStory, Extra/Single/Collab, SideStory)
            val songsById = LinkedHashMap<String, ExtractedSong>(400)
            for (poolIdx in 0 until 4) {
                if (pos + 4 > raw.size) break
                val cntPeek = buf.getInt(pos)
                if (cntPeek <= 0 || cntPeek > 1000) break
                val savedPos = pos
                try {
                    val cnt = readU32()
                    val pool = ArrayList<ExtractedSong>(cnt)
                    for (i in 0 until cnt) {
                        val sid = readStr()
                        readStr() // songsKey
                        val sname = readStr()
                        readStr() // songsTitle
                        val dcnt = readU32()
                        if (dcnt < 0 || dcnt > 16) throw IllegalStateException("bad dcnt")
                        val diffs = ArrayList<Float>(dcnt)
                        for (j in 0 until dcnt) diffs.add(readF32())
                        val illus = readStr()
                        val charters = readStrArray()
                        val composer = readStr()
                        readStrArray() // levels
                        readF32() // previewTime
                        readF32() // previewEndTime
                        val ucnt = readU32()
                        if (ucnt < 0 || ucnt > 32) throw IllegalStateException("bad ucnt")
                        for (j in 0 until ucnt) {
                            readU32()
                            readStrArray()
                        }
                        readStrArray() // judgeLineImages
                        pos += songTail // levelMods/flags tail (24 on 4.1.0, 28 on 4.2.0)
                        if (pos > raw.size) throw IllegalStateException("eof")
                        pool.add(
                            ExtractedSong(
                                songsId = sid,
                                name = sname.ifBlank { sid.substringBefore('.') },
                                composer = composer.ifBlank { "未知曲师" },
                                illustrator = illus,
                                charters = charters,
                                difficulties = diffs
                            )
                        )
                    }
                    pool.forEach { songsById[it.songsId] = it }
                } catch (_: Throwable) {
                    pos = savedPos
                    break
                }
            }

            ExtractedGameCatalog(
                apkVersionName = stamp.versionName,
                apkVersionCode = stamp.versionCode,
                apkLastUpdateTime = stamp.lastUpdateTime,
                extractedAt = System.currentTimeMillis(),
                chapters = chapters,
                songsById = songsById
            )
        } catch (_: Throwable) {
            null
        }
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, fromIndex: Int = 0): Int {
        val limit = haystack.size - needle.size
        if (fromIndex < 0 || fromIndex > limit) return -1
        outer@ for (i in fromIndex..limit) {
            if (haystack[i] != needle[0]) continue
            for (j in 1 until needle.size) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private data class NoteTexSpec(
        val outFile: String,
        val unityNames: List<String>,
        val downsample: Int,
        val cropTopPx: Int = 0
    )

    private val SH10_SPECS = listOf(
        NoteTexSpec("click.png", listOf("Tap2"), downsample = 2),
        NoteTexSpec("hit_fx.png", listOf("未标题-1"), downsample = 2)
    )

    private val SH12_SPECS = listOf(
        NoteTexSpec("click_mh.png", listOf("Tap2HL"), downsample = 2),
        NoteTexSpec("drag.png", listOf("Drag (1)", "Drag"), downsample = 2),
        NoteTexSpec("drag_mh.png", listOf("DragHL"), downsample = 2),
        NoteTexSpec("flick.png", listOf("Flick2", "Flick"), downsample = 2),
        NoteTexSpec("flick_mh.png", listOf("Flick2HL"), downsample = 2),
        NoteTexSpec("hold.png", listOf("Hold2", "Hold"), downsample = 4),
        NoteTexSpec("hold_mh.png", listOf("Hold2HL"), downsample = 4, cropTopPx = 48)
    )

    /**
     * Dynamically extracts Phigros's REAL in-game RGBA32 note textures directly from the
     * installed Phigros APK (`sharedassets10.assets` & `sharedassets12.assets`) into [outDir]
     * as cached PNGs. Zero hardcoded offsets, zero root, zero bundled game assets.
     */
    fun extractDefaultNoteSpritesToDir(context: Context, outDir: File): Map<String, String> {
        val stamp = inspectInstalledApk(context) ?: return emptyMap()
        val result = LinkedHashMap<String, String>()
        outDir.mkdirs()
        try {
            ZipFile(stamp.sourceDir).use { zf ->
                extractSpecsFromAsset(zf, "assets/bin/Data/sharedassets10.assets", SH10_SPECS, outDir, result)
                extractSpecsFromAsset(zf, "assets/bin/Data/sharedassets12.assets", SH12_SPECS, outDir, result)
            }
            if (result.isNotEmpty()) {
                val stampJson = JSONObject().apply {
                    put("fmtVer", 2)
                    put("verCode", stamp.versionCode)
                    put("updTime", stamp.lastUpdateTime)
                    put("count", result.size)
                }
                File(outDir, "stamp.json").writeText(stampJson.toString(), StandardCharsets.UTF_8)
            }
        } catch (_: Throwable) {}
        return result
    }

    private fun loadSplitAsset(zf: ZipFile, prefix: String): ByteArray? {
        val bos = ByteArrayOutputStream()
        var idx = 0
        while (true) {
            val e = zf.getEntry("$prefix.split$idx") ?: break
            zf.getInputStream(e).use { it.copyTo(bos) }
            idx++
        }
        if (idx == 0) {
            val single = zf.getEntry(prefix) ?: return null
            zf.getInputStream(single).use { it.copyTo(bos) }
        }
        return bos.toByteArray()
    }

    private fun extractSpecsFromAsset(
        zf: ZipFile,
        prefix: String,
        specs: List<NoteTexSpec>,
        outDir: File,
        result: MutableMap<String, String>
    ) {
        val data = loadSplitAsset(zf, prefix) ?: return
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        for (spec in specs) {
            for (texName in spec.unityNames) {
                val nameBytes = texName.toByteArray(StandardCharsets.UTF_8)
                val needle = ByteArray(4 + nameBytes.size)
                ByteBuffer.wrap(needle).order(ByteOrder.LITTLE_ENDIAN).putInt(nameBytes.size)
                System.arraycopy(nameBytes, 0, needle, 4, nameBytes.size)

                var searchFrom = 0
                var extracted = false
                while (true) {
                    val pos = indexOfBytes(data, needle, searchFrom)
                    if (pos < 0) break
                    searchFrom = pos + 1
                    val aligned = (pos + 4 + nameBytes.size + 3) and 3.inv()
                    if (aligned + 128 > data.size) continue

                    val forced = buf.getInt(aligned)
                    val downscale = data[aligned + 4].toInt() and 0xFF
                    val alphaOpt = data[aligned + 5].toInt() and 0xFF
                    if ((forced != 0 && forced != 4) || downscale > 1 || alphaOpt > 1) continue

                    val w = buf.getInt(aligned + 8)
                    val h = buf.getInt(aligned + 12)
                    val imgSize = buf.getInt(aligned + 16)
                    val mipsStripped = buf.getInt(aligned + 20)
                    val texFmt = buf.getInt(aligned + 24)
                    if (w !in 16..4096 || h !in 16..4096 || mipsStripped != 0) continue

                    val expectedSize = when (texFmt) {
                        4 -> w * h * 4 // RGBA32
                        47 -> ((w + 3) / 4) * ((h + 3) / 4) * 16 // ETC2_RGBA8
                        else -> -1
                    }
                    if (expectedSize <= 0 || imgSize != expectedSize) continue

                    // Locate the embedded image data length field right before the pixel bytes
                    val szNeedle = ByteArray(4)
                    ByteBuffer.wrap(szNeedle).order(ByteOrder.LITTLE_ENDIAN).putInt(imgSize)
                    val szPos = indexOfBytes(data, szNeedle, aligned + 32)
                    if (szPos < 0 || szPos > aligned + 128) continue
                    val pixOff = szPos + 4
                    if (pixOff + imgSize > data.size) continue

                    val outFile = File(outDir, spec.outFile)
                    val ok = when (texFmt) {
                        4 -> writeRgba32FlippedPng(data, pixOff, w, h, spec.downsample, spec.cropTopPx, outFile)
                        47 -> writeEtc2Rgba8FlippedPng(data, pixOff, w, h, spec.downsample, outFile)
                        else -> false
                    }
                    if (ok) {
                        result[spec.outFile] = outFile.absolutePath
                        extracted = true
                        break
                    }
                }
                if (extracted) break
            }
        }
    }

    private fun writeRgba32FlippedPng(
        raw: ByteArray,
        pixOff: Int,
        srcW: Int,
        srcH: Int,
        step: Int,
        cropTopPx: Int,
        dstFile: File
    ): Boolean {
        val s = step.coerceAtLeast(1)
        val effectiveH = (srcH - cropTopPx).coerceAtLeast(s)
        val outW = (srcW / s).coerceAtLeast(1)
        val outH = (effectiveH / s).coerceAtLeast(1)
        val pixels = IntArray(outW * outH)
        var dstIdx = 0
        for (oy in 0 until outH) {
            // Unity RGBA32 is bottom-up; oy=0 is top of final image (after optional top crop)
            val srcYFromTop = cropTopPx + oy * s
            val unityRow = (srcH - 1 - srcYFromTop).coerceIn(0, srcH - 1)
            val rowBase = pixOff + unityRow * srcW * 4
            for (ox in 0 until outW) {
                val p = rowBase + (ox * s) * 4
                val r = raw[p].toInt() and 0xFF
                val g = raw[p + 1].toInt() and 0xFF
                val b = raw[p + 2].toInt() and 0xFF
                val a = raw[p + 3].toInt() and 0xFF
                pixels[dstIdx++] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
        return try {
            FileOutputStream(dstFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            bmp.recycle()
        }
    }

    // Standard Khronos ETC2_RGBA8 (EAC 8-bit alpha + ETC2 RGB Individual/Diff/T/H/Planar) decoder
    private val ETC2_MOD_TABLE = arrayOf(
        intArrayOf(2, 8, -2, -8),
        intArrayOf(5, 17, -5, -17),
        intArrayOf(9, 29, -9, -29),
        intArrayOf(13, 42, -13, -42),
        intArrayOf(18, 60, -18, -60),
        intArrayOf(24, 80, -24, -80),
        intArrayOf(33, 106, -33, -106),
        intArrayOf(47, 183, -47, -183)
    )
    private val ETC2_DIST_TABLE = intArrayOf(3, 6, 11, 16, 23, 32, 41, 64)
    private val EAC_ALPHA_TABLE = arrayOf(
        intArrayOf(-3, -6, -9, -15, 2, 5, 8, 14),
        intArrayOf(-3, -7, -10, -13, 2, 6, 9, 12),
        intArrayOf(-2, -5, -8, -13, 1, 4, 7, 12),
        intArrayOf(-2, -4, -6, -13, 1, 3, 5, 12),
        intArrayOf(-3, -6, -8, -12, 2, 5, 7, 11),
        intArrayOf(-3, -7, -9, -11, 2, 6, 8, 10),
        intArrayOf(-4, -7, -8, -11, 3, 6, 7, 10),
        intArrayOf(-3, -5, -8, -11, 2, 4, 7, 10),
        intArrayOf(-2, -6, -8, -10, 1, 5, 7, 9),
        intArrayOf(-2, -5, -8, -10, 1, 4, 7, 9),
        intArrayOf(-2, -4, -8, -10, 1, 3, 7, 9),
        intArrayOf(-2, -5, -7, -10, 1, 4, 6, 9),
        intArrayOf(-3, -4, -7, -10, 2, 3, 6, 9),
        intArrayOf(-1, -2, -3, -10, 0, 1, 2, 9),
        intArrayOf(-4, -6, -8, -9, 3, 5, 7, 8),
        intArrayOf(-3, -5, -7, -9, 2, 4, 6, 8)
    )

    private fun clamp255(v: Int): Int = if (v < 0) 0 else if (v > 255) 255 else v
    private fun ext4to8(v: Int): Int = (v shl 4) or v
    private fun ext5to8(v: Int): Int = (v shl 3) or (v ushr 2)
    private fun ext6to8(v: Int): Int = (v shl 2) or (v ushr 4)
    private fun ext7to8(v: Int): Int = (v shl 1) or (v ushr 6)
    private fun signExt3(v: Int): Int = if (v >= 4) v - 8 else v

    private fun readBe64(raw: ByteArray, off: Int): Long {
        return ((raw[off].toLong() and 0xFFL) shl 56) or
            ((raw[off + 1].toLong() and 0xFFL) shl 48) or
            ((raw[off + 2].toLong() and 0xFFL) shl 40) or
            ((raw[off + 3].toLong() and 0xFFL) shl 32) or
            ((raw[off + 4].toLong() and 0xFFL) shl 24) or
            ((raw[off + 5].toLong() and 0xFFL) shl 16) or
            ((raw[off + 6].toLong() and 0xFFL) shl 8) or
            (raw[off + 7].toLong() and 0xFFL)
    }

    private fun writeEtc2Rgba8FlippedPng(
        raw: ByteArray,
        pixOff: Int,
        srcW: Int,
        srcH: Int,
        step: Int,
        dstFile: File
    ): Boolean {
        val s = step.coerceAtLeast(1)
        val outW = (srcW / s).coerceAtLeast(1)
        val outH = (srcH / s).coerceAtLeast(1)
        val pixels = IntArray(outW * outH)
        val blocksX = (srcW + 3) / 4
        val blocksY = (srcH + 3) / 4
        val blkRgb = IntArray(16)
        val blkA = IntArray(16)

        for (by in 0 until blocksY) {
            for (bx in 0 until blocksX) {
                val boff = pixOff + (by * blocksX + bx) * 16
                val alphaBits = readBe64(raw, boff)
                val colorBits = readBe64(raw, boff + 8)

                val baseA = ((alphaBits ushr 56) and 0xFFL).toInt()
                val mulA = ((alphaBits ushr 52) and 0xFL).toInt()
                val tblA = EAC_ALPHA_TABLE[((alphaBits ushr 48) and 0xFL).toInt()]
                for (i in 0 until 16) {
                    val idx = ((alphaBits ushr (45 - i * 3)) and 0x7L).toInt()
                    blkA[i] = clamp255(baseA + tblA[idx] * mulA)
                }

                decodeEtc2RgbBlock(colorBits, blkRgb)

                for (py in 0 until 4) {
                    val unityY = by * 4 + py
                    if (unityY >= srcH) continue
                    val topY = srcH - 1 - unityY
                    if (topY % s != 0) continue
                    val oy = topY / s
                    if (oy !in 0 until outH) continue
                    for (px in 0 until 4) {
                        val ux = bx * 4 + px
                        if (ux >= srcW || ux % s != 0) continue
                        val ox = ux / s
                        if (ox !in 0 until outW) continue
                        val ci = px * 4 + py
                        pixels[oy * outW + ox] = (blkA[ci] shl 24) or (blkRgb[ci] and 0x00FFFFFF)
                    }
                }
            }
        }

        val bmp = Bitmap.createBitmap(pixels, outW, outH, Bitmap.Config.ARGB_8888)
        return try {
            FileOutputStream(dstFile).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            true
        } catch (_: Throwable) {
            false
        } finally {
            bmp.recycle()
        }
    }

    private fun decodeEtc2RgbBlock(bits: Long, outRgb: IntArray) {
        val diff = ((bits ushr 33) and 1L) != 0L
        val flip = ((bits ushr 32) and 1L) != 0L
        val r0 = ((bits ushr 59) and 0x1FL).toInt()
        val dr = signExt3(((bits ushr 56) and 0x7L).toInt())
        val g0 = ((bits ushr 51) and 0x1FL).toInt()
        val dg = signExt3(((bits ushr 48) and 0x7L).toInt())
        val b0 = ((bits ushr 43) and 0x1FL).toInt()
        val db = signExt3(((bits ushr 40) and 0x7L).toInt())

        if (diff && (r0 + dr !in 0..31)) {
            val r1 = ext4to8((((bits ushr 59) and 0x3L) shl 2 or ((bits ushr 56) and 0x3L)).toInt())
            val g1 = ext4to8(((bits ushr 52) and 0xFL).toInt())
            val b1 = ext4to8(((bits ushr 48) and 0xFL).toInt())
            val r2 = ext4to8(((bits ushr 44) and 0xFL).toInt())
            val g2 = ext4to8(((bits ushr 40) and 0xFL).toInt())
            val b2 = ext4to8(((bits ushr 36) and 0xFL).toInt())
            val da = (((bits ushr 34) and 0x3L) shl 1 or ((bits ushr 32) and 0x1L)).toInt()
            val d = ETC2_DIST_TABLE[da]
            val pal = intArrayOf(
                (r1 shl 16) or (g1 shl 8) or b1,
                (clamp255(r2 + d) shl 16) or (clamp255(g2 + d) shl 8) or clamp255(b2 + d),
                (r2 shl 16) or (g2 shl 8) or b2,
                (clamp255(r2 - d) shl 16) or (clamp255(g2 - d) shl 8) or clamp255(b2 - d)
            )
            for (i in 0 until 16) {
                val msb = ((bits ushr (16 + i)) and 1L).toInt()
                val lsb = ((bits ushr i) and 1L).toInt()
                outRgb[i] = pal[(msb shl 1) or lsb]
            }
            return
        }
        if (diff && (g0 + dg !in 0..31)) {
            val r1 = ext4to8(((bits ushr 59) and 0xFL).toInt())
            val g1 = ext4to8((((bits ushr 56) and 0x7L) shl 1 or ((bits ushr 52) and 0x1L)).toInt())
            val b1 = ext4to8((((bits ushr 51) and 0x1L) shl 3 or ((bits ushr 47) and 0x7L)).toInt())
            val r2 = ext4to8(((bits ushr 43) and 0xFL).toInt())
            val g2 = ext4to8(((bits ushr 39) and 0xFL).toInt())
            val b2 = ext4to8(((bits ushr 35) and 0xFL).toInt())
            val c1 = (r1 shl 16) or (g1 shl 8) or b1
            val c2 = (r2 shl 16) or (g2 shl 8) or b2
            val da = ((((bits ushr 34) and 0x1L) shl 2) or (((bits ushr 32) and 0x1L) shl 1) or (if (c1 >= c2) 1L else 0L)).toInt()
            val d = ETC2_DIST_TABLE[da]
            val pal = intArrayOf(
                (clamp255(r1 + d) shl 16) or (clamp255(g1 + d) shl 8) or clamp255(b1 + d),
                (clamp255(r1 - d) shl 16) or (clamp255(g1 - d) shl 8) or clamp255(b1 - d),
                (clamp255(r2 + d) shl 16) or (clamp255(g2 + d) shl 8) or clamp255(b2 + d),
                (clamp255(r2 - d) shl 16) or (clamp255(g2 - d) shl 8) or clamp255(b2 - d)
            )
            for (i in 0 until 16) {
                val msb = ((bits ushr (16 + i)) and 1L).toInt()
                val lsb = ((bits ushr i) and 1L).toInt()
                outRgb[i] = pal[(msb shl 1) or lsb]
            }
            return
        }
        if (diff && (b0 + db !in 0..31)) {
            val ro = ext6to8(((bits ushr 57) and 0x3FL).toInt())
            val go = ext7to8((((bits ushr 56) and 0x1L) shl 6 or ((bits ushr 49) and 0x3FL)).toInt())
            val bo = ext6to8((((bits ushr 48) and 0x1L) shl 5 or (((bits ushr 43) and 0x3L) shl 3) or ((bits ushr 39) and 0x7L)).toInt())
            val rh = ext6to8((((bits ushr 34) and 0x1FL) shl 1 or ((bits ushr 32) and 0x1L)).toInt())
            val gh = ext7to8(((bits ushr 25) and 0x7FL).toInt())
            val bh = ext6to8(((bits ushr 19) and 0x3FL).toInt())
            val rv = ext6to8(((bits ushr 13) and 0x3FL).toInt())
            val gv = ext7to8(((bits ushr 6) and 0x7FL).toInt())
            val bv = ext6to8((bits and 0x3FL).toInt())
            for (px in 0 until 4) {
                for (py in 0 until 4) {
                    val r = clamp255((px * (rh - ro) + py * (rv - ro) + 4 * ro + 2) shr 2)
                    val g = clamp255((px * (gh - go) + py * (gv - go) + 4 * go + 2) shr 2)
                    val b = clamp255((px * (bh - bo) + py * (bv - bo) + 4 * bo + 2) shr 2)
                    outRgb[px * 4 + py] = (r shl 16) or (g shl 8) or b
                }
            }
            return
        }

        val rA: Int; val gA: Int; val bA: Int
        val rB: Int; val gB: Int; val bB: Int
        if (diff) {
            rA = ext5to8(r0); gA = ext5to8(g0); bA = ext5to8(b0)
            rB = ext5to8(r0 + dr); gB = ext5to8(g0 + dg); bB = ext5to8(b0 + db)
        } else {
            rA = ext4to8(((bits ushr 60) and 0xFL).toInt())
            rB = ext4to8(((bits ushr 56) and 0xFL).toInt())
            gA = ext4to8(((bits ushr 52) and 0xFL).toInt())
            gB = ext4to8(((bits ushr 48) and 0xFL).toInt())
            bA = ext4to8(((bits ushr 44) and 0xFL).toInt())
            bB = ext4to8(((bits ushr 40) and 0xFL).toInt())
        }
        val tA = ETC2_MOD_TABLE[((bits ushr 37) and 0x7L).toInt()]
        val tB = ETC2_MOD_TABLE[((bits ushr 34) and 0x7L).toInt()]
        for (px in 0 until 4) {
            for (py in 0 until 4) {
                val i = px * 4 + py
                val msb = ((bits ushr (16 + i)) and 1L).toInt()
                val lsb = ((bits ushr i) and 1L).toInt()
                val modIdx = (msb shl 1) or lsb
                val useB = if (flip) py >= 2 else px >= 2
                val delta = if (useB) tB[modIdx] else tA[modIdx]
                val r = clamp255((if (useB) rB else rA) + delta)
                val g = clamp255((if (useB) gB else gA) + delta)
                val b = clamp255((if (useB) bB else bA) + delta)
                outRgb[i] = (r shl 16) or (g shl 8) or b
            }
        }
    }

    private val HIT_SOUND_SPECS = listOf(
        "HitSong0" to "click.ogg",
        "HitSong1" to "drag.ogg",
        "HitSong2" to "flick.ogg"
    )

    /**
     * Dynamically extracts Phigros's REAL in-game hit sounds (`HitSong0/1/2` from
     * `sharedassets0.assets` + `sharedassets0.resource`) and losslessly wraps their
     * FSB5-Vorbis packets into standard `.ogg` files for Android `SoundPool`.
     */
    fun extractDefaultHitSoundsToDir(context: Context, outDir: File): Map<String, String> {
        val stamp = inspectInstalledApk(context) ?: return emptyMap()
        val setupPkt = try {
            ModuleAssets.open(context, "vorbis-setup-6d39bf3e.bin").use { it.readBytes() }
        } catch (_: Throwable) {
            return emptyMap()
        }
        val result = LinkedHashMap<String, String>()
        outDir.mkdirs()
        try {
            ZipFile(stamp.sourceDir).use { zf ->
                val sh0 = loadSplitAsset(zf, "assets/bin/Data/sharedassets0.assets") ?: return emptyMap()
                val resEntry = zf.getEntry("assets/bin/Data/sharedassets0.resource") ?: return emptyMap()
                val resBytes = zf.getInputStream(resEntry).use { it.readBytes() }
                val buf = ByteBuffer.wrap(sh0).order(ByteOrder.LITTLE_ENDIAN)
                val resNameBytes = "sharedassets0.resource".toByteArray(StandardCharsets.US_ASCII)

                for ((clipName, outName) in HIT_SOUND_SPECS) {
                    val nameBytes = clipName.toByteArray(StandardCharsets.US_ASCII)
                    val needle = ByteArray(4 + nameBytes.size)
                    ByteBuffer.wrap(needle).order(ByteOrder.LITTLE_ENDIAN).putInt(nameBytes.size)
                    System.arraycopy(nameBytes, 0, needle, 4, nameBytes.size)

                    var searchFrom = 0
                    while (true) {
                        val pos = indexOfBytes(sh0, needle, searchFrom)
                        if (pos < 0) break
                        searchFrom = pos + 1
                        val aligned = (pos + 4 + nameBytes.size + 3) and 3.inv()
                        if (aligned + 120 > sh0.size) continue
                        val ch = buf.getInt(aligned + 4)
                        val freq = buf.getInt(aligned + 8)
                        if (ch !in 1..2 || freq !in 8000..96000) continue
                        val resPos = indexOfBytes(sh0, resNameBytes, aligned)
                        if (resPos < aligned + 20 || resPos > aligned + 100) continue
                        val resLen = buf.getInt(resPos - 4)
                        if (resLen != resNameBytes.size) continue
                        val after = (resPos + resLen + 3) and 3.inv()
                        if (after + 16 > sh0.size) continue
                        val off = buf.getLong(after).toInt()
                        val sz = buf.getLong(after + 8).toInt()
                        if (off < 0 || sz <= 64 || off + sz > resBytes.size) continue
                        val ogg = remuxFsb5VorbisToOgg(resBytes, off, sz, ch, freq, setupPkt) ?: continue
                        val dst = File(outDir, outName)
                        dst.writeBytes(ogg)
                        result[outName] = dst.absolutePath
                        break
                    }
                }
            }
            if (result.isNotEmpty()) {
                val stampJson = JSONObject().apply {
                    put("fmtVer", 2)
                    put("verCode", stamp.versionCode)
                    put("updTime", stamp.lastUpdateTime)
                    put("audioCount", result.size)
                }
                File(outDir, "audio_stamp.json").writeText(stampJson.toString(), StandardCharsets.UTF_8)
            }
        } catch (_: Throwable) {}
        return result
    }

    private fun remuxFsb5VorbisToOgg(
        src: ByteArray,
        base: Int,
        size: Int,
        channels: Int,
        sampleRate: Int,
        setupPkt: ByteArray
    ): ByteArray? {
        if (size < 68) return null
        if (src[base] != 'F'.code.toByte() || src[base + 1] != 'S'.code.toByte() ||
            src[base + 2] != 'B'.code.toByte() || src[base + 3] != '5'.code.toByte()
        ) return null
        val b = ByteBuffer.wrap(src, base, size).order(ByteOrder.LITTLE_ENDIAN)
        val ver = b.getInt(base + 4)
        val shSz = b.getInt(base + 12)
        val ntSz = b.getInt(base + 16)
        val dataSz = b.getInt(base + 20)
        val mode = b.getInt(base + 24)
        if (mode != 15) return null // FSB5 Vorbis
        val hdrLen = if (ver == 1) 60 else 64
        if (hdrLen + 8 > size) return null
        val s0 = b.getLong(base + hdrLen)
        val dataOff = (((s0 ushr 7) and 0x7FFFFFFL).toInt()) * 16
        val numFrames = (s0 ushr 34) and 0x3FFFFFFFL
        val dStart = base + hdrLen + shSz + ntSz + dataOff
        val dEnd = (dStart + dataSz).coerceAtMost(base + size)
        if (dStart < base || dStart >= dEnd) return null

        val packets = ArrayList<ByteArray>()
        var p = dStart
        while (p + 2 <= dEnd) {
            val plen = (src[p].toInt() and 0xFF) or ((src[p + 1].toInt() and 0xFF) shl 8)
            p += 2
            if (plen <= 0 || p + plen > dEnd) break
            packets.add(src.copyOfRange(p, p + plen))
            p += plen
        }
        if (packets.isEmpty()) return null

        // Standard 30-byte Vorbis identification header (\x01vorbis)
        val ident = ByteBuffer.allocate(30).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(1.toByte())
            put("vorbis".toByteArray(StandardCharsets.US_ASCII))
            putInt(0) // version
            put(channels.toByte())
            putInt(sampleRate)
            putInt(0) // bitrate max
            putInt(320000) // bitrate nominal (q9)
            putInt(0) // bitrate min
            put(((11 shl 4) or 8).toByte()) // blocksize_0=256 (low nibble 8), blocksize_1=2048 (high nibble 11) -> 0xB8
            put(1.toByte()) // framing flag
        }.array()
        // Minimal Vorbis comment header (\x03vorbis)
        val vendor = "PhigrosNext".toByteArray(StandardCharsets.US_ASCII)
        val comment = ByteBuffer.allocate(7 + 4 + vendor.size + 4 + 1).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(3.toByte())
            put("vorbis".toByteArray(StandardCharsets.US_ASCII))
            putInt(vendor.size)
            put(vendor)
            putInt(0)
            put(1.toByte())
        }.array()

        val out = ByteArrayOutputStream(size + setupPkt.size + 512)
        val serial = 0x50484947
        out.write(buildOggPage(listOf(ident), 0L, serial, 0, 0x02))
        out.write(buildOggPage(listOf(comment, setupPkt), 0L, serial, 1, 0x00))

        var seq = 2
        val batch = ArrayList<ByteArray>()
        var segCnt = 0
        for (idx in packets.indices) {
            val pkt = packets[idx]
            val need = (pkt.size / 255) + 1
            if (batch.isNotEmpty() && segCnt + need > 200) {
                val estG = (numFrames * idx) / packets.size
                out.write(buildOggPage(batch, estG, serial, seq++, 0x00))
                batch.clear()
                segCnt = 0
            }
            batch.add(pkt)
            segCnt += need
        }
        if (batch.isNotEmpty()) {
            out.write(buildOggPage(batch, numFrames, serial, seq, 0x04))
        }
        return out.toByteArray()
    }

    private fun buildOggPage(
        packets: List<ByteArray>,
        granule: Long,
        serial: Int,
        seq: Int,
        headerType: Int
    ): ByteArray {
        val segs = ByteArrayOutputStream()
        val body = ByteArrayOutputStream()
        for (pkt in packets) {
            var rem = pkt.size
            while (rem >= 255) {
                segs.write(255)
                rem -= 255
            }
            segs.write(rem)
            body.write(pkt)
        }
        val segBytes = segs.toByteArray()
        val bodyBytes = body.toByteArray()
        val page = ByteArray(27 + segBytes.size + bodyBytes.size)
        val bb = ByteBuffer.wrap(page).order(ByteOrder.LITTLE_ENDIAN)
        page[0] = 'O'.code.toByte(); page[1] = 'g'.code.toByte(); page[2] = 'g'.code.toByte(); page[3] = 'S'.code.toByte()
        page[4] = 0
        page[5] = headerType.toByte()
        bb.putLong(6, granule)
        bb.putInt(14, serial)
        bb.putInt(18, seq)
        bb.putInt(22, 0)
        page[26] = segBytes.size.toByte()
        System.arraycopy(segBytes, 0, page, 27, segBytes.size)
        System.arraycopy(bodyBytes, 0, page, 27 + segBytes.size, bodyBytes.size)
        bb.putInt(22, oggCrc32(page))
        return page
    }

    private fun oggCrc32(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 24)
            for (k in 0 until 8) {
                crc = if ((crc and Int.MIN_VALUE) != 0) (crc shl 1) xor 0x04C11DB7 else (crc shl 1)
            }
        }
        return crc
    }
}

/**
 * Centralized high-performance cache manager for the entire Phigros Next module:
 *  - Live-extracted Phigros APK chapter/song catalog (RAM singleton + JSON disk cache validated against APK version & timestamp)
 *  - LruCache for decoded Phira note sprites and cover thumbnails (zero repeated disk decoding)
 *  - Cached RksEngine chart catalog (parsed once per process)
 */
object ModuleCacheHub {
    private val lock = Any()
    @Volatile private var memCatalog: ExtractedGameCatalog? = null
    @Volatile private var memRksCharts: List<RksEngine.Chart>? = null
    @Volatile private var memMaxRks: Float = 17.32f
    @Volatile private var memGameNotes: Map<String, String>? = null
    @Volatile private var memGameAudio: Map<String, String>? = null
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    private fun bumpRevision() {
        _revision.value = _revision.value + 1
    }

    // 48 MB in-memory bitmap LRU cache for full-res note sprites, HitFX sheets & cover thumbnails
    private val bitmapCache = object : LruCache<String, Bitmap>(48 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

    private fun cacheDir(ctx: Context): File = File(ctx.filesDir, "module_cache").apply { mkdirs() }
    private fun catalogCacheFile(ctx: Context): File = File(cacheDir(ctx), "game_catalog_v2.json")
    private fun gameNotesDir(ctx: Context): File = File(cacheDir(ctx), "game_notes").apply { mkdirs() }

    private fun readValidCachedGameNotes(ctx: Context): Map<String, String>? {
        val dir = gameNotesDir(ctx)
        val stampFile = File(dir, "stamp.json")
        if (!stampFile.isFile) return null
        val installed = PhigrosApkExtractor.inspectInstalledApk(ctx)
        return try {
            val o = JSONObject(stampFile.readText(StandardCharsets.UTF_8))
            val fmtVer = o.optInt("fmtVer", 0)
            val verCode = o.optLong("verCode", -1L)
            val updTime = o.optLong("updTime", -1L)
            if (fmtVer < 2) return null
            if (installed != null && (verCode != installed.versionCode || updTime != installed.lastUpdateTime)) {
                return null
            }
            val map = LinkedHashMap<String, String>()
            val expected = listOf(
                "click.png", "click_mh.png", "drag.png", "drag_mh.png",
                "flick.png", "flick_mh.png", "hold.png", "hold_mh.png", "hit_fx.png"
            )
            for (fn in expected) {
                val f = File(dir, fn)
                if (f.isFile && f.length() > 64L) map[fn] = f.absolutePath
            }
            if (map.size >= 8 && map.containsKey("hit_fx.png")) map else null
        } catch (_: Throwable) {
            null
        }
    }

    fun getOrExtractGameNotes(context: Context, forceRefresh: Boolean = false): Map<String, String> {
        synchronized(lock) {
            if (!forceRefresh) {
                val mem = memGameNotes
                if (!mem.isNullOrEmpty() && mem.values.all { File(it).isFile }) {
                    val installed = PhigrosApkExtractor.inspectInstalledApk(context)
                    if (installed == null || !isCatalogStale(context)) return mem
                }
                val disk = readValidCachedGameNotes(context)
                if (!disk.isNullOrEmpty()) {
                    memGameNotes = disk
                    return disk
                }
            }
            val dir = gameNotesDir(context)
            val fresh = PhigrosApkExtractor.extractDefaultNoteSpritesToDir(context, dir)
            if (fresh.isNotEmpty()) {
                memGameNotes = fresh
                evictBitmapPrefix(dir.absolutePath)
                bumpRevision()
                return fresh
            }
            return memGameNotes ?: readValidCachedGameNotes(context) ?: emptyMap()
        }
    }

    private fun readValidCachedGameAudio(ctx: Context): Map<String, String>? {
        val dir = gameNotesDir(ctx)
        val stampFile = File(dir, "audio_stamp.json")
        if (!stampFile.isFile) return null
        val installed = PhigrosApkExtractor.inspectInstalledApk(ctx)
        return try {
            val o = JSONObject(stampFile.readText(StandardCharsets.UTF_8))
            val fmtVer = o.optInt("fmtVer", 0)
            val verCode = o.optLong("verCode", -1L)
            val updTime = o.optLong("updTime", -1L)
            if (fmtVer < 2) return null
            if (installed != null && (verCode != installed.versionCode || updTime != installed.lastUpdateTime)) {
                return null
            }
            val map = LinkedHashMap<String, String>()
            for (fn in listOf("click.ogg", "drag.ogg", "flick.ogg")) {
                val f = File(dir, fn)
                if (f.isFile && f.length() > 512L) map[fn] = f.absolutePath
            }
            if (map.size >= 3) map else null
        } catch (_: Throwable) {
            null
        }
    }

    fun getOrExtractGameAudio(context: Context, forceRefresh: Boolean = false): Map<String, String> {
        synchronized(lock) {
            if (!forceRefresh) {
                val mem = memGameAudio
                if (!mem.isNullOrEmpty() && mem.values.all { File(it).isFile }) {
                    val installed = PhigrosApkExtractor.inspectInstalledApk(context)
                    if (installed == null || !isCatalogStale(context)) return mem
                }
                val disk = readValidCachedGameAudio(context)
                if (!disk.isNullOrEmpty()) {
                    memGameAudio = disk
                    return disk
                }
            }
            val dir = gameNotesDir(context)
            val fresh = PhigrosApkExtractor.extractDefaultHitSoundsToDir(context, dir)
            if (fresh.isNotEmpty()) {
                memGameAudio = fresh
                bumpRevision()
                return fresh
            }
            return memGameAudio ?: readValidCachedGameAudio(context) ?: emptyMap()
        }
    }

    fun getMemoryCatalogOrNull(): ExtractedGameCatalog? = memCatalog

    fun isCatalogStale(context: Context): Boolean {
        val stamp = PhigrosApkExtractor.inspectInstalledApk(context) ?: return false
        val cur = memCatalog ?: readCatalogFromDisk(context) ?: return true
        return cur.apkVersionCode != stamp.versionCode || cur.apkLastUpdateTime != stamp.lastUpdateTime
    }

    fun getOrExtractCatalog(context: Context, forceRefresh: Boolean = false): ExtractedGameCatalog? {
        synchronized(lock) {
            val stamp = PhigrosApkExtractor.inspectInstalledApk(context)
            if (!forceRefresh) {
                val mem = memCatalog
                if (mem != null && (stamp == null || (mem.apkVersionCode == stamp.versionCode && mem.apkLastUpdateTime == stamp.lastUpdateTime))) {
                    return mem
                }
                val disk = readCatalogFromDisk(context)
                if (disk != null && (stamp == null || (disk.apkVersionCode == stamp.versionCode && disk.apkLastUpdateTime == stamp.lastUpdateTime))) {
                    memCatalog = disk
                    return disk
                }
            }
            val fresh = PhigrosApkExtractor.extractLive(context)
            if (fresh != null) {
                memCatalog = fresh
                writeCatalogToDisk(context, fresh)
                bumpRevision()
                return fresh
            }
            return memCatalog ?: readCatalogFromDisk(context)
        }
    }

    fun getRksCatalog(context: Context): Pair<List<RksEngine.Chart>, Float> {
        memRksCharts?.let { return it to memMaxRks }
        synchronized(lock) {
            memRksCharts?.let { return it to memMaxRks }
            val charts = ModuleAssets.open(context, TargetGame.chartCatalog(context)).use { RksEngine.parseCatalog(it) }
            val maxR = RksEngine.maximumRks(charts)
            memRksCharts = charts
            memMaxRks = maxR
            return charts to maxR
        }
    }

    fun getOrDecodeBitmap(path: String, sampleSize: Int = 1): Bitmap? {
        return getOrDecodeBitmapBounded(path, maxDim = if (sampleSize >= 2) 512 else 1024).first
    }

    fun getOrDecodeBitmapBounded(path: String, maxDim: Int = 1024): Pair<Bitmap?, Int> {
        val m = getOrDecodeBitmapWithMeta(path, maxDim)
        return m.bitmap to m.sampleSize
    }

    /**
     * Decodes a bitmap safely bounded to [maxDim] while ALSO returning the exact original
     * un-downsampled (rawWidth, rawHeight) so Hold/Tap/Drag/Flick relative widths stay 100% true
     * regardless of per-sprite inSampleSize.
     */
    fun getOrDecodeBitmapWithMeta(path: String, maxDim: Int = 1024): DecodedBitmapMeta {
        if (path.isBlank()) return DecodedBitmapMeta(null, 1, 0, 0)
        val key = "$path@m$maxDim"
        val f = File(path)
        if (!f.isFile) return DecodedBitmapMeta(null, 1, 0, 0)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(f.absolutePath, bounds)
        } catch (_: Throwable) {
            return DecodedBitmapMeta(null, 1, 0, 0)
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return DecodedBitmapMeta(null, 1, 0, 0)
        var s = 1
        while (maxOf(rawW / s, rawH / s) > maxDim && s < 16) {
            s *= 2
        }
        bitmapCache.get(key)?.let { cached ->
            if (!cached.isRecycled) return DecodedBitmapMeta(cached, s, rawW, rawH)
        }
        return try {
            val opts = BitmapFactory.Options().apply {
                inSampleSize = s
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeFile(f.absolutePath, opts)
            if (bmp != null) {
                bitmapCache.put(key, bmp)
            }
            DecodedBitmapMeta(bmp, s, rawW, rawH)
        } catch (_: Throwable) {
            DecodedBitmapMeta(null, s, rawW, rawH)
        }
    }

    fun evictBitmapPrefix(prefix: String) {
        val snap = bitmapCache.snapshot()
        snap.keys.filter { it.startsWith(prefix) }.forEach { bitmapCache.remove(it) }
    }

    fun refreshAllCaches(context: Context): CacheStats {
        synchronized(lock) {
            bitmapCache.evictAll()
            memCatalog = null
            memRksCharts = null
            memGameNotes = null
            memGameAudio = null
            catalogCacheFile(context).delete()
            gameNotesDir(context).deleteRecursively()
        }
        getOrExtractCatalog(context, forceRefresh = true)
        getOrExtractGameNotes(context, forceRefresh = true)
        getOrExtractGameAudio(context, forceRefresh = true)
        bumpRevision()
        return collectStats(context)
    }

    fun collectStats(context: Context): CacheStats {
        val cat = memCatalog ?: readCatalogFromDisk(context)
        val notes = memGameNotes ?: readValidCachedGameNotes(context) ?: emptyMap()
        val catalogBytes = catalogCacheFile(context).takeIf { it.isFile }?.length() ?: 0L
        val notesBytes = gameNotesDir(context).listFiles()?.sumOf { if (it.isFile) it.length() else 0L } ?: 0L
        val diskBytes = catalogBytes + notesBytes
        return CacheStats(
            hasCatalog = cat != null,
            versionLabel = if (cat != null) "v${cat.apkVersionName} (${cat.apkVersionCode})" else "未提取",
            chapterCount = cat?.chapters?.size ?: 0,
            songCount = cat?.songsById?.size ?: 0,
            gameNoteCount = notes.size,
            extractedAt = cat?.extractedAt ?: 0L,
            bitmapEntries = bitmapCache.snapshot().size,
            bitmapMemoryKb = bitmapCache.size(),
            diskCacheKb = (diskBytes / 1024L).coerceAtLeast(if (diskBytes > 0) 1L else 0L)
        )
    }

    private fun writeCatalogToDisk(ctx: Context, cat: ExtractedGameCatalog) {
        try {
            val root = JSONObject()
            root.put("verName", cat.apkVersionName)
            root.put("verCode", cat.apkVersionCode)
            root.put("updTime", cat.apkLastUpdateTime)
            root.put("extAt", cat.extractedAt)

            val chArr = JSONArray()
            cat.chapters.forEach { ch ->
                val o = JSONObject()
                o.put("code", ch.code)
                o.put("tKey", ch.titleKey)
                o.put("sKey", ch.subtitleKey)
                o.put("banner", ch.banner)
                o.put("title", ch.displayTitle)
                o.put("sub", ch.displaySubtitle)
                val sa = JSONArray()
                ch.songIds.forEach { sa.put(it) }
                o.put("sids", sa)
                chArr.put(o)
            }
            root.put("chapters", chArr)

            val songArr = JSONArray()
            cat.songsById.values.forEach { s ->
                val o = JSONObject()
                o.put("id", s.songsId)
                o.put("name", s.name)
                o.put("comp", s.composer)
                o.put("illus", s.illustrator)
                val ca = JSONArray()
                s.charters.forEach { ca.put(it) }
                o.put("ch", ca)
                val da = JSONArray()
                s.difficulties.forEach { da.put(it.toDouble()) }
                o.put("df", da)
                songArr.put(o)
            }
            root.put("songs", songArr)

            val tmp = File(cacheDir(ctx), "game_catalog_v2.json.tmp")
            tmp.writeText(root.toString(), StandardCharsets.UTF_8)
            val dst = catalogCacheFile(ctx)
            if (dst.exists()) dst.delete()
            tmp.renameTo(dst)
        } catch (_: Throwable) {}
    }

    private fun readCatalogFromDisk(ctx: Context): ExtractedGameCatalog? {
        val f = catalogCacheFile(ctx)
        if (!f.isFile) return null
        return try {
            val root = JSONObject(f.readText(StandardCharsets.UTF_8))
            val chArr = root.getJSONArray("chapters")
            val chapters = ArrayList<ExtractedChapter>(chArr.length())
            for (i in 0 until chArr.length()) {
                val o = chArr.getJSONObject(i)
                val sa = o.getJSONArray("sids")
                val sids = ArrayList<String>(sa.length())
                for (j in 0 until sa.length()) sids.add(sa.getString(j))
                chapters.add(
                    ExtractedChapter(
                        code = o.getString("code"),
                        titleKey = o.optString("tKey"),
                        subtitleKey = o.optString("sKey"),
                        banner = o.optString("banner"),
                        displayTitle = o.getString("title"),
                        displaySubtitle = o.optString("sub"),
                        songIds = sids
                    )
                )
            }
            val songArr = root.getJSONArray("songs")
            val songs = LinkedHashMap<String, ExtractedSong>(songArr.length())
            for (i in 0 until songArr.length()) {
                val o = songArr.getJSONObject(i)
                val ca = o.getJSONArray("ch")
                val charters = ArrayList<String>(ca.length())
                for (j in 0 until ca.length()) charters.add(ca.getString(j))
                val da = o.getJSONArray("df")
                val diffs = ArrayList<Float>(da.length())
                for (j in 0 until da.length()) diffs.add(da.getDouble(j).toFloat())
                val item = ExtractedSong(
                    songsId = o.getString("id"),
                    name = o.getString("name"),
                    composer = o.optString("comp"),
                    illustrator = o.optString("illus"),
                    charters = charters,
                    difficulties = diffs
                )
                songs[item.songsId] = item
            }
            ExtractedGameCatalog(
                apkVersionName = root.optString("verName", "?"),
                apkVersionCode = root.optLong("verCode", 0L),
                apkLastUpdateTime = root.optLong("updTime", 0L),
                extractedAt = root.optLong("extAt", 0L),
                chapters = chapters,
                songsById = songs
            )
        } catch (_: Throwable) {
            null
        }
    }
}
