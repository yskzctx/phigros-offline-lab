package com.phigros.next.ui

import android.content.Context
import android.util.JsonReader
import android.util.JsonToken
import android.util.JsonWriter
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedWriter
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Streaming zero-OOM Phira / RPE -> Phigros 4.1.0 Format-3 chart converter and bundle packager.
 *
 * Key guarantees:
 *  - Official Phigros Format-3 JSON passes through byte-for-byte with zero DOM parsing.
 *  - RPE JSON is parsed via `android.util.JsonReader` into compact primitive arrays (250k notes ~ 6 MB RAM)
 *    and written directly to `ZipOutputStream` via `BufferedWriter` with adaptive chord-error subdivision.
 *  - Supports 1..4 difficulty slots per custom song (`EZ/HD/IN/AT`).
 *  - Never silently replaces a failed/unsupported chart with a 1-note stub.
 */
object PhiraChartBundleBuilder {

    const val BUNDLE_FORMAT_VERSION = 3
    private val BUNDLE_LOCK = Any()
    private const val BEAT_EPS = 1e-6

    /**
     * Per-chart conversion cache. "保存并应用" used to re-convert every custom chart from scratch
     * each time; now a chart whose source file is unchanged is copied from its cached result.
     * Key = source path + size + mtime, so editing or replacing the chart invalidates automatically.
     */
    private fun chartCacheDir(ctx: Context): File =
        File(appliedBundleFile(ctx).parentFile, "chart_cache").apply { mkdirs() }

    /** Bump when conversion output could change for the same input (algorithm fixes). */
    /* hold-fx: v3 - write the true tempo into the judge-line "bpm" so the engine's Hold
     * judgement-effect cadence (30 / bpm seconds) matches official charts again. */
    private const val CONVERTER_REV = 3

    private fun chartCacheKey(slotId: String, srcPath: String, srcSize: Long, srcMtime: Long): String {
        val raw = "$slotId|$srcPath|$srcSize|$srcMtime|v$CONVERTER_REV"
        val d = java.security.MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(64)
        for (b in d) sb.append(String.format(Locale.US, "%02x", b.toInt() and 0xFF))
        return sb.toString()
    }

    private class ResolvedChartSource(val path: String, val size: Long, val mtime: Long)

    /** The single file whose bytes determine the conversion result (standalone chart file, or the .pez). */
    private fun resolveChartSource(slot: ChartDifficultySlot, pkgMeta: PrimaryPkgMeta): ResolvedChartSource? {
        if (slot.chartFilePath.isNotBlank()) {
            val f = File(slot.chartFilePath)
            if (f.isFile && f.length() > 16L) return ResolvedChartSource(f.absolutePath, f.length(), f.lastModified())
        }
        val z = pkgMeta.pkgZip ?: return null
        return if (z.isFile) ResolvedChartSource(z.absolutePath, z.length(), z.lastModified()) else null
    }

    /**
     * Writes the converted chart for [slot] to [out], reusing the on-disk cache when the source is
     * unchanged. Returns the cache key so the caller can keep it alive during pruning.
     * The slot id is part of the key: one .pez may hold several charts (one per difficulty), and
     * they must never share a cache entry.
     */
    private fun writeConvertedChart(ctx: Context, slot: ChartDifficultySlot, pkgMeta: PrimaryPkgMeta,
                                    out: OutputStream, src: ResolvedChartSource): String {
        val key = chartCacheKey(slot.id, src.path, src.size, src.mtime)
        val cached = File(chartCacheDir(ctx), key)
        if (cached.isFile && cached.length() > 16L) {
            FileInputStream(cached).use { it.copyTo(out, 65536) }
            return key
        }
        val tmp = File(cached.parentFile, "$key.tmp")
        try {
            FileOutputStream(tmp).use { fos -> streamConvertDifficultyChart(slot, pkgMeta, fos) }
            if (tmp.length() > 16L && !tmp.renameTo(cached)) tmp.delete()
        } catch (t: Throwable) {
            runCatching { tmp.delete() }
            throw t
        }
        FileInputStream(cached).use { it.copyTo(out, 65536) }
        return key
    }

    /** Drops cache entries that no longer correspond to any current chart. */
    private fun pruneChartCache(ctx: Context, liveKeys: Set<String>) {
        runCatching {
            chartCacheDir(ctx).listFiles()?.forEach { f -> if (f.isFile && f.name !in liveKeys) f.delete() }
        }
    }

    /* ---------------- Pre-decoded audio (PCM cache) ----------------
     *
     * Custom songs used to ship their compressed music (.ogg/.mp3) inside the bundle and let the
     * GAME decode it with MediaCodec on the Unity main thread when entering the chart - which was
     * the multi-second freeze after the loading screen. Now the MODULE decodes once at
     * "保存并应用" time and stores raw 16-bit PCM, so the game side only reads bytes and uploads.
     *
     * File layout (little-endian):
     *   0x00  "PNXP"         4 bytes magic
     *   0x04  sampleRate      int32
     *   0x08  channels        int32
     *   0x0C  totalShorts     int32   (interleaved sample count)
     *   0x10  int16 PCM, interleaved
     */
    private const val PCM_MAGIC = "PNXP"
    private const val PCM_HEADER_BYTES = 16

    /** Safety cap for one song's decoded PCM (~25 min stereo 48 kHz). */
    private const val MAX_AUDIO_SECONDS = 1500.0

    /**
     * Returns the pre-decoded PCM for a custom song as a PNXP byte stream, decoding (and caching on
     * disk) only when the source audio inside the .pez changed since the last time. Null if the
     * device cannot decode this audio, in which case the compressed file is shipped as before.
     */
    private fun predecodedAudioPnxp(ctx: Context, chartId: String, pkgMeta: PrimaryPkgMeta,
                                    liveKeys: MutableSet<String>): ByteArray? {
        return try {
            val cacheDir = chartCacheDir(ctx)
            val musicFile = File(cacheDir, "musicsrc_$chartId.${pkgMeta.musicExt}")
            ZipFile(pkgMeta.pkgZip).use { zf ->
                zf.getInputStream(zf.getEntry(pkgMeta.musicZipEntry)).use { ins ->
                    FileOutputStream(musicFile).use { fos -> ins.copyTo(fos, 65536) }
                }
            }
            val cacheKey = chartCacheKey("audio:$chartId", musicFile.absolutePath, musicFile.length(), musicFile.lastModified())
            val cachedPcm = File(cacheDir, cacheKey)
            val result: ByteArray? = if (cachedPcm.isFile && cachedPcm.length() > PCM_HEADER_BYTES) {
                cachedPcm.readBytes()
            } else {
                val decoded = decodeAudioFileToPnxp(musicFile, MAX_AUDIO_SECONDS)
                if (decoded != null) {
                    val tmp = File(cacheDir, "$cacheKey.tmp")
                    runCatching { FileOutputStream(tmp).use { it.write(decoded) } }
                    runCatching { if (!tmp.renameTo(cachedPcm)) tmp.delete() }
                }
                decoded
            }
            if (result != null) liveKeys += cacheKey
            runCatching { musicFile.delete() }
            result
        } catch (_: Throwable) {
            null
        }
    }

    /** Decodes any compressed audio Android understands into a PNXP byte stream. Returns null on failure. */
    fun decodeAudioToPnxp(input: InputStream, maxSeconds: Double): ByteArray? {
        val tmp = File.createTempFile("pnxp_src", ".audio")
        try {
            tmp.outputStream().use { input.copyTo(it, 65536) }
            return decodeAudioFileToPnxp(tmp, maxSeconds)
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun decodeAudioFileToPnxp(file: File, maxSeconds: Double): ByteArray? {
        val extractor = android.media.MediaExtractor()
        var codec: android.media.MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIdx = -1
            var format: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) { trackIdx = i; format = f; break }
            }
            if (trackIdx < 0 || format == null) return null
            extractor.selectTrack(trackIdx)
            var sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: return null
            codec = android.media.MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val capShorts = (maxSeconds * sampleRate * channels).toLong().coerceAtMost(400_000_000L)
            val chunks = ArrayList<ShortArray>(256)
            var total = 0L
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone && total < capShorts) {
                var progressed = false
                while (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(0L)
                    if (inIdx < 0) break
                    progressed = true
                    val inBuf = codec.getInputBuffer(inIdx) ?: break
                    val n = extractor.readSampleData(inBuf, 0)
                    if (n < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0L, android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(inIdx, 0, n, extractor.sampleTime, 0)
                        extractor.advance()
                    }
                }
                var outIdx = codec.dequeueOutputBuffer(info, if (progressed) 0L else 2000L)
                while (true) {
                    if (outIdx == android.media.MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val of = codec.outputFormat
                        if (of.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                        if (of.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                        outIdx = codec.dequeueOutputBuffer(info, 0L)
                        continue
                    }
                    if (outIdx >= 0) {
                        if (info.size > 0) {
                            val ob = codec.getOutputBuffer(outIdx) ?: break
                            ob.position(info.offset)
                            ob.limit(info.offset + info.size)
                            val cnt = info.size / 2
                            if (cnt > 0) {
                                val arr = ShortArray(cnt)
                                ob.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(arr)
                                chunks.add(arr)
                                total += cnt
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) { outputDone = true; break }
                        if (total >= capShorts) break
                        outIdx = codec.dequeueOutputBuffer(info, 0L)
                        continue
                    }
                    break
                }
            }
            if (total <= 0L || total > Int.MAX_VALUE) return null
            val out = ByteArray(PCM_HEADER_BYTES + (total * 2).toInt())
            val bb = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN)
            bb.put(PCM_MAGIC.toByteArray(StandardCharsets.US_ASCII))
            bb.putInt(sampleRate)
            bb.putInt(channels)
            bb.putInt(total.toInt())
            for (c in chunks) {
                if (bb.remaining() < c.size * 2) break
                bb.asShortBuffer().put(c)
                bb.position(bb.position() + c.size * 2)
            }
            return out
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    fun appliedBundleFile(ctx: Context): File {
        val dir = File(ctx.filesDir, "phigros_chapters").apply { mkdirs() }
        return File(dir, "applied_bundle.zip")
    }

    private fun bundleVerFile(ctx: Context): File =
        File(appliedBundleFile(ctx).parentFile, "bundle_ver.txt")

    @JvmStatic
    fun isAppliedBundleUpToDateFast(ctx: Context): Boolean {
        return try {
            val zipFile = appliedBundleFile(ctx)
            val vf = bundleVerFile(ctx)
            zipFile.isFile && zipFile.length() > 32L && vf.isFile &&
                vf.readText(StandardCharsets.UTF_8).trim().toIntOrNull() == BUNDLE_FORMAT_VERSION
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Packages the entire merged chapter library + user edits + multi-difficulty Phira charts
     * into `applied_bundle.zip`, bumps `chaptersRev`, and returns
     * `(customChapterCount, customChartCount, editedBuiltInCount)`.
     */
    fun buildAndCommitAppliedBundle(ctx: Context): Triple<Int, Int, Int> {
        val counts = synchronized(BUNDLE_LOCK) {
            writeAppliedBundleZip(ctx)
        }
        val nextRev = com.phigros.next.Store.bumpChaptersRev(ctx)
        ctx.getSharedPreferences("phigros_content_ui", Context.MODE_PRIVATE)
            .edit()
            .putInt("applied_chapters_rev", nextRev)
            .putInt("pending_chapters_edit_rev", nextRev)
            .commit()
        return counts
    }

    /**
     * Transparently rebuilds `applied_bundle.zip` in place if it was built by `< BUNDLE_FORMAT_VERSION`
     * without bumping `chaptersRev`.
     */
    @JvmStatic
    fun rebuildAppliedBundleInPlaceIfOutdated(ctx: Context): Boolean {
        return synchronized(BUNDLE_LOCK) {
            val zipFile = appliedBundleFile(ctx)
            if (!zipFile.isFile || zipFile.length() <= 32L) return@synchronized false
            val currentVer = try {
                ZipFile(zipFile).use { zf ->
                    val entry = zf.getEntry("manifest.json") ?: return@use 0
                    val text = zf.getInputStream(entry).use { it.readBytes().toString(StandardCharsets.UTF_8) }
                    JSONObject(text).optInt("version", 1)
                }
            } catch (_: Throwable) {
                0
            }
            if (currentVer >= BUNDLE_FORMAT_VERSION) {
                runCatching { bundleVerFile(ctx).writeText(currentVer.toString(), StandardCharsets.UTF_8) }
                return@synchronized false
            }
            writeAppliedBundleZip(ctx)
            true
        }
    }
    private fun writeAppliedBundleZip(ctx: Context): Triple<Int, Int, Int> {
        val merged = ChapterLibraryStore.loadMerged(ctx, forceRefreshGame = false)
        val edits = ChapterLibraryStore.exportEditsSnapshot(ctx)

        val manifest = JSONObject()
        manifest.put("version", BUNDLE_FORMAT_VERSION)
        manifest.put("builtAt", System.currentTimeMillis())

        val chaptersJson = JSONArray()
        val songsJson = JSONArray()
        val addedZipEntries = HashSet<String>()
        val liveChartCacheKeys = HashSet<String>()

        var customChapterCount = 0
        var customChartCount = 0
        var editedBuiltInCount = 0

        val tmpZip = File(appliedBundleFile(ctx).parentFile, "applied_bundle.tmp.zip")
        try {
            ZipOutputStream(FileOutputStream(tmpZip)).use { zos ->
                fun putEntry(name: String, bytes: ByteArray) {
                    if (!addedZipEntries.add(name)) return
                    zos.putNextEntry(ZipEntry(name))
                    zos.write(bytes)
                    zos.closeEntry()
                }

                fun putFileIfExists(entryName: String, file: File?): Boolean {
                    if (file == null || !file.isFile || file.length() <= 16L) return false
                    putEntry(entryName, file.readBytes())
                    return true
                }

                for (ch in merged) {
                    val chCode = if (ch.builtIn) ch.id.removePrefix("game_") else "PNX_CH_${ch.id}"
                    val isEditedBuiltIn = ch.builtIn && edits.editedBuiltInIds.contains(ch.id)
                    if (!ch.builtIn) customChapterCount++
                    else if (isEditedBuiltIn) editedBuiltInCount++

                    val co = JSONObject()
                    co.put("id", ch.id)
                    co.put("code", chCode)
                    co.put("builtIn", ch.builtIn)
                    co.put("edited", isEditedBuiltIn || !ch.builtIn)
                    co.put("hidden", false)
                    co.put("title", ch.name)
                    co.put("subTitle", ch.subtitle)

                    if ((!ch.builtIn || isEditedBuiltIn) && ch.coverPath.isNotBlank()) {
                        val coverEntry = "cover_ch_${ch.id}.png"
                        if (putFileIfExists(coverEntry, File(ch.coverPath))) {
                            co.put("coverEntry", coverEntry)
                        }
                    }

                    val songIdsArr = JSONArray()
                    for (chart in ch.charts) {
                        if (chart.hidden) continue
                        if (chart.builtIn) {
                            val realSid = chart.fileName.ifBlank { chart.id.removePrefix("builtin_") }
                            if (realSid.isNotBlank()) songIdsArr.put(realSid)
                        } else {
                            val songId = "PNX_SONG_${chart.id}"
                            songIdsArr.put(songId)
                            customChartCount++

                            val pkgMeta = inspectPrimaryPackageMeta(ctx, chart.id)
                            var musicEntry = ""
                            if (pkgMeta.musicExt.isNotEmpty() && pkgMeta.pkgZip != null && pkgMeta.musicZipEntry != null) {
                                val compressedEntry = "music_${chart.id}.${pkgMeta.musicExt}"
                                val pcmEntry = "music_${chart.id}.pnxp"
                                if (!addedZipEntries.contains(compressedEntry) && !addedZipEntries.contains(pcmEntry)) {
                                    /*
                                     * Pre-decode to raw PCM at apply time (cached on disk by source fingerprint), so the
                                     * game only reads bytes and uploads them instead of running MediaCodec on the Unity
                                     * main thread when the chart starts. Falls back to shipping the compressed file
                                     * if this device's codecs cannot decode it.
                                     */
                                    val pnxp: ByteArray? = predecodedAudioPnxp(ctx, chart.id, pkgMeta, liveChartCacheKeys)
                                    val entryName = if (pnxp != null) pcmEntry else compressedEntry
                                    addedZipEntries.add(entryName)
                                    musicEntry = entryName
                                    zos.putNextEntry(ZipEntry(entryName))
                                    if (pnxp != null) {
                                        zos.write(pnxp)
                                    } else {
                                        ZipFile(pkgMeta.pkgZip).use { zf ->
                                            zf.getInputStream(zf.getEntry(pkgMeta.musicZipEntry)).use { ins ->
                                                ins.copyTo(zos, 65536)
                                            }
                                        }
                                    }
                                    zos.closeEntry()
                                } else {
                                    musicEntry = if (addedZipEntries.contains(pcmEntry)) pcmEntry else compressedEntry
                                }
                            }

                            var coverEntry = ""
                            if (pkgMeta.pkgZip != null && pkgMeta.illusZipEntry != null) {
                                coverEntry = "cover_song_${chart.id}.png"
                                val ce = ZipFile(pkgMeta.pkgZip).use { zf ->
                                    zf.getInputStream(zf.getEntry(pkgMeta.illusZipEntry)).use { it.readBytes() }
                                }
                                if (ce.size > 64) {
                                    putEntry(coverEntry, ce)
                                } else {
                                    coverEntry = ""
                                }
                            }
                            if (coverEntry.isEmpty() && chart.coverPath.isNotBlank()) {
                                val ce = "cover_song_${chart.id}.png"
                                if (putFileIfExists(ce, File(chart.coverPath))) coverEntry = ce
                            }

                            val diffSlots = ChapterLibraryStore.effectiveDifficulties(chart)
                            val diffsJson = JSONArray()
                            var firstChartEntry = ""
                            diffSlots.forEachIndexed { dIdx, slot ->
                                val chartEntry = "chart_${chart.id}_d${dIdx}.json"
                                if (firstChartEntry.isEmpty()) firstChartEntry = chartEntry
                                if (addedZipEntries.add(chartEntry)) {
                                    zos.putNextEntry(ZipEntry(chartEntry))
                                    try {
                                        val src = resolveChartSource(slot, pkgMeta)
                                        if (src != null) {
                                            liveChartCacheKeys += writeConvertedChart(ctx, slot, pkgMeta, zos, src)
                                        } else {
                                            streamConvertDifficultyChart(slot, pkgMeta, zos)
                                        }
                                    } catch (t: Throwable) {
                                        throw IllegalStateException("谱面「${chart.title} (${slot.label})」转换失败：${t.message}", t)
                                    }
                                    zos.closeEntry()
                                }
                                val dObj = JSONObject()
                                dObj.put("label", slot.label)
                                dObj.put("difficulty", slot.difficulty.toDouble())
                                dObj.put("charter", slot.charter.ifBlank { chart.charter.ifBlank { "Phira Charter" } })
                                dObj.put("chartEntry", chartEntry)
                                diffsJson.put(dObj)
                            }

                            val firstDiff = diffSlots.firstOrNull()
                            val so = JSONObject()
                            so.put("id", chart.id)
                            so.put("songsId", songId)
                            so.put("title", chart.title.ifBlank { "Custom Chart" })
                            so.put("composer", chart.composer.ifBlank { "Unknown" })
                            so.put("charter", firstDiff?.charter?.ifBlank { chart.charter } ?: chart.charter.ifBlank { "Phira Charter" })
                            so.put("illustrator", pkgMeta.illustrator.ifBlank { "Phira Illustrator" })
                            so.put("levelLabel", chart.level.ifBlank { "IN Lv.15" })
                            so.put("difficulty", (firstDiff?.difficulty ?: 15.0f).toDouble())
                            so.put("chartEntry", firstChartEntry)
                            so.put("musicEntry", musicEntry)
                            so.put("coverEntry", coverEntry)
                            so.put("difficulties", diffsJson)
                            songsJson.put(so)
                        }
                    }
                    co.put("songIds", songIdsArr)
                    chaptersJson.put(co)
                }

                manifest.put("chapters", chaptersJson)
                manifest.put("songs", songsJson)
                putEntry("manifest.json", manifest.toString(2).toByteArray(StandardCharsets.UTF_8))
            }

            val finalZip = appliedBundleFile(ctx)
            if (finalZip.exists()) finalZip.delete()
            if (!tmpZip.renameTo(finalZip)) {
                tmpZip.copyTo(finalZip, overwrite = true)
                tmpZip.delete()
            }
            runCatching { bundleVerFile(ctx).writeText(BUNDLE_FORMAT_VERSION.toString(), StandardCharsets.UTF_8) }
            pruneChartCache(ctx, liveChartCacheKeys)
            return Triple(customChapterCount, customChartCount, editedBuiltInCount)
        } catch (t: Throwable) {
            runCatching { tmpZip.delete() }
            throw t
        }
    }

    private data class PrimaryPkgMeta(
        val pkgZip: File?,
        val chartZipEntry: String?,
        val musicZipEntry: String?,
        val musicExt: String,
        val illusZipEntry: String?,
        val illustrator: String
    )

    private fun inspectPrimaryPackageMeta(ctx: Context, chartId: String): PrimaryPkgMeta {
        val chartDir = File(File(ctx.filesDir, "phigros_chapters/charts"), chartId)
        val pkgZip = File(chartDir, "chart.pez").let {
            when {
                it.isFile -> it
                File(chartDir, "package.zip").isFile -> File(chartDir, "package.zip")
                else -> null
            }
        } ?: return PrimaryPkgMeta(null, null, null, "", null, "")

        var chartEntry: String? = null
        var musicEntry: String? = null
        var musicExt = ""
        var illusEntry: String? = null
        var illustrator = ""

        ZipFile(pkgZip).use { zf ->
            var infoChartFile: String? = null
            var infoSongFile: String? = null
            var infoIllusFile: String? = null
            val entries = zf.entries().toList().filter { !it.isDirectory }
            val infoEntry = entries.firstOrNull {
                val l = it.name.substringAfterLast('/').lowercase(Locale.US)
                l == "info.txt" || l == "info.yml" || l == "info.yaml"
            }
            if (infoEntry != null) {
                val txt = zf.getInputStream(infoEntry).use { it.readBytes().toString(StandardCharsets.UTF_8) }
                for (rawLine in txt.lineSequence()) {
                    val line = rawLine.trim()
                    val idx = line.indexOf(':')
                    if (idx <= 0) continue
                    val k = line.substring(0, idx).trim().lowercase(Locale.US)
                    val v = line.substring(idx + 1).trim().trim('"', '\'')
                    when (k) {
                        "chart" -> infoChartFile = v
                        "song", "music" -> infoSongFile = v
                        "picture", "illustration" -> infoIllusFile = v
                        "illustrator" -> illustrator = v
                    }
                }
            }

            fun findEntry(preferred: String?, exts: List<String>): ZipEntry? {
                if (!preferred.isNullOrBlank()) {
                    val prefLeaf = preferred.substringAfterLast('/').lowercase(Locale.US)
                    entries.firstOrNull { it.name.substringAfterLast('/').lowercase(Locale.US) == prefLeaf }?.let { return it }
                }
                return entries.firstOrNull { e ->
                    val leaf = e.name.substringAfterLast('/').lowercase(Locale.US)
                    exts.any { leaf.endsWith(".$it") } && !leaf.startsWith("info.")
                }
            }

            findEntry(infoChartFile, listOf("json", "pec"))?.let { chartEntry = it.name }
            findEntry(infoSongFile, listOf("ogg", "mp3", "wav", "m4a"))?.let {
                musicEntry = it.name
                musicExt = it.name.substringAfterLast('.').lowercase(Locale.US)
            }
            findEntry(infoIllusFile, listOf("png", "jpg", "jpeg", "webp"))?.let { illusEntry = it.name }
        }
        return PrimaryPkgMeta(pkgZip, chartEntry, musicEntry, musicExt, illusEntry, illustrator)
    }

    private fun isZipFileMagic(file: File): Boolean {
        if (!file.isFile || file.length() < 4) return false
        FileInputStream(file).use { fis ->
            val hdr = ByteArray(4)
            if (fis.read(hdr) != 4) return false
            return hdr[0] == 0x50.toByte() && hdr[1] == 0x4B.toByte() && hdr[2] == 0x03.toByte() && hdr[3] == 0x04.toByte()
        }
    }

    private fun streamConvertDifficultyChart(slot: ChartDifficultySlot, pkgMeta: PrimaryPkgMeta, out: OutputStream) {
        if (slot.chartFilePath.isNotBlank()) {
            val f = File(slot.chartFilePath)
            if (f.isFile && f.length() > 16L) {
                if (isZipFileMagic(f)) {
                    ZipFile(f).use { zf ->
                        var infoChartFile: String? = null
                        val entries = zf.entries().toList().filter { !it.isDirectory }
                        val infoEntry = entries.firstOrNull {
                            val l = it.name.substringAfterLast('/').lowercase(Locale.US)
                            l == "info.txt" || l == "info.yml" || l == "info.yaml"
                        }
                        if (infoEntry != null) {
                            val txt = zf.getInputStream(infoEntry).use { it.readBytes().toString(StandardCharsets.UTF_8) }
                            for (line in txt.lineSequence()) {
                                val idx = line.indexOf(':')
                                if (idx > 0 && line.substring(0, idx).trim().equals("chart", true)) {
                                    infoChartFile = line.substring(idx + 1).trim().trim('"', '\'')
                                    break
                                }
                            }
                        }
                        val ce = (infoChartFile?.let { pref ->
                            val leaf = pref.substringAfterLast('/').lowercase(Locale.US)
                            entries.firstOrNull { it.name.substringAfterLast('/').lowercase(Locale.US) == leaf }
                        }) ?: entries.firstOrNull { e ->
                            val leaf = e.name.substringAfterLast('/').lowercase(Locale.US)
                            (leaf.endsWith(".json") || leaf.endsWith(".pec")) && !leaf.startsWith("info.")
                        } ?: throw IllegalStateException("谱面压缩包内未找到 .json/.pec 谱面文件")
                        zf.getInputStream(ce).use { ins -> convertChartStreamToFormat3(ins, out) }
                    }
                    return
                }
                FileInputStream(f).use { ins -> convertChartStreamToFormat3(ins, out) }
                return
            }
        }
        val pkgZip = pkgMeta.pkgZip ?: throw IllegalStateException("主谱面压缩包已不存在")
        val chartEntry = pkgMeta.chartZipEntry ?: throw IllegalStateException("主谱面压缩包内未找到谱面文件")
        ZipFile(pkgZip).use { zf ->
            zf.getInputStream(zf.getEntry(chartEntry)).use { ins -> convertChartStreamToFormat3(ins, out) }
        }
    }

    /** Convenience string helper (delegates directly to streaming path). */
    fun convertToOfficialFormat3(rawText: String?): String {
        if (rawText.isNullOrBlank()) throw IllegalStateException("谱面内容为空")
        val bos = ByteArrayOutputStream()
        convertChartStreamToFormat3(ByteArrayInputStream(rawText.toByteArray(StandardCharsets.UTF_8)), bos)
        return bos.toString(StandardCharsets.UTF_8.name())
    }

    private val FMT_VER_3_REGEX = Regex(""""formatVersion"\s*:\s*3\b""")
    private val FMT_VER_1_REGEX = Regex(""""formatVersion"\s*:\s*1\b""")

    /**
     * Streams any supported Phigros/Phira chart (`Format-3`, `Format-1`, or `RPE JSON`) to official Phigros 4.1.0 Format-3.
     */
    fun convertChartStreamToFormat3(rawStream: InputStream, out: OutputStream) {
        val bis = BufferedInputStream(rawStream, 65536)
        bis.mark(4096)
        val probe = ByteArray(4096)
        var totalRead = 0
        while (totalRead < probe.size) {
            val n = bis.read(probe, totalRead, probe.size - totalRead)
            if (n <= 0) break
            totalRead += n
        }
        if (totalRead <= 0) throw IllegalStateException("谱面文件为空")
        bis.reset()

        val hasBom = totalRead >= 3 && probe[0] == 0xEF.toByte() && probe[1] == 0xBB.toByte() && probe[2] == 0xBF.toByte()
        if (hasBom) bis.skip(3)
        val hdrOffset = if (hasBom) 3 else 0
        val header = String(probe, hdrOffset, totalRead - hdrOffset, StandardCharsets.UTF_8).trimStart()

        if (!header.startsWith("{")) {
            throw IllegalStateException("不支持非 JSON 谱面格式（仅支持 Phigros Format-1/3 与 Phira/RPE JSON）")
        }

        // Fast-path 1: Official Format-3 JSON -> zero-copy passthrough
        if (FMT_VER_3_REGEX.containsMatchIn(header)) {
            bis.copyTo(out, 65536)
            out.flush()
            return
        }

        // Fast-path 2: Official Format-1 JSON -> streaming upgrade
        if (FMT_VER_1_REGEX.containsMatchIn(header)) {
            val reader = JsonReader(InputStreamReader(bis, StandardCharsets.UTF_8)).apply { isLenient = true }
            val writer = BufferedWriter(OutputStreamWriter(out, StandardCharsets.UTF_8), 65536)
            convertFormat1StreamToFormat3(reader, JsonWriter(writer))
            writer.flush()
            return
        }

        // Fast-path 3: Streaming RPE JSON -> Phigros Format-3
        val reader = JsonReader(InputStreamReader(bis, StandardCharsets.UTF_8)).apply { isLenient = true }
        val writer = BufferedWriter(OutputStreamWriter(out, StandardCharsets.UTF_8), 65536)
        convertRpeStreamToFormat3(reader, writer)
        writer.flush()
    }

    private fun convertFormat1StreamToFormat3(reader: JsonReader, writer: JsonWriter) {
        writer.beginObject()
        reader.beginObject()
        while (reader.hasNext()) {
            when (val k = reader.nextName()) {
                "formatVersion" -> {
                    reader.skipValue()
                    writer.name("formatVersion").value(3)
                }
                "judgeLineList" -> {
                    writer.name("judgeLineList")
                    writer.beginArray()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        convertFormat1Line(reader, writer)
                    }
                    reader.endArray()
                    writer.endArray()
                }
                else -> {
                    writer.name(k)
                    copyJsonValue(reader, writer)
                }
            }
        }
        reader.endObject()
        writer.endObject()
    }

    private fun convertFormat1Line(reader: JsonReader, writer: JsonWriter) {
        writer.beginObject()
        reader.beginObject()
        while (reader.hasNext()) {
            when (val k = reader.nextName()) {
                "judgeLineMoveEvents" -> {
                    writer.name("judgeLineMoveEvents")
                    writer.beginArray()
                    reader.beginArray()
                    while (reader.hasNext()) {
                        var st = 0.0
                        var et = 0.0
                        var sRaw = 500500.0
                        var eRaw = 500500.0
                        var hasStart2 = false
                        var s2 = 0.0
                        var e2 = 0.0
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "startTime" -> st = nextDoubleSafe(reader, 0.0)
                                "endTime" -> et = nextDoubleSafe(reader, 0.0)
                                "start" -> sRaw = nextDoubleSafe(reader, 500500.0)
                                "end" -> eRaw = nextDoubleSafe(reader, 500500.0)
                                "start2" -> { hasStart2 = true; s2 = nextDoubleSafe(reader, 0.0) }
                                "end2" -> e2 = nextDoubleSafe(reader, 0.0)
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                        writer.beginObject()
                        writer.name("startTime").value(st)
                        writer.name("endTime").value(et)
                        if (hasStart2) {
                            writer.name("start").value(sRaw)
                            writer.name("end").value(eRaw)
                            writer.name("start2").value(s2)
                            writer.name("end2").value(e2)
                        } else {
                            val si = sRaw.toInt()
                            val ei = eRaw.toInt()
                            writer.name("start").value((si / 1000) / 880.0)
                            writer.name("start2").value((si % 1000) / 520.0)
                            writer.name("end").value((ei / 1000) / 880.0)
                            writer.name("end2").value((ei % 1000) / 520.0)
                        }
                        writer.endObject()
                    }
                    reader.endArray()
                    writer.endArray()
                }
                else -> {
                    writer.name(k)
                    copyJsonValue(reader, writer)
                }
            }
        }
        reader.endObject()
        writer.endObject()
    }

    private fun copyJsonValue(reader: JsonReader, writer: JsonWriter) {
        when (reader.peek()) {
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject(); writer.beginObject()
                while (reader.hasNext()) {
                    writer.name(reader.nextName())
                    copyJsonValue(reader, writer)
                }
                reader.endObject(); writer.endObject()
            }
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray(); writer.beginArray()
                while (reader.hasNext()) copyJsonValue(reader, writer)
                reader.endArray(); writer.endArray()
            }
            JsonToken.STRING -> writer.value(reader.nextString())
            JsonToken.NUMBER -> writer.value(reader.nextDouble())
            JsonToken.BOOLEAN -> writer.value(reader.nextBoolean())
            JsonToken.NULL -> { reader.nextNull(); writer.nullValue() }
            else -> reader.skipValue()
        }
    }

    /* ---------------- Streaming RPE Parser + Primitive Note Storage ---------------- */

    private fun nextDoubleSafe(reader: JsonReader, fallback: Double): Double {
        return try {
            when (reader.peek()) {
                JsonToken.NUMBER -> reader.nextDouble().let { if (it.isFinite()) it else fallback }
                JsonToken.STRING -> reader.nextString().toDoubleOrNull()?.let { if (it.isFinite()) it else fallback } ?: fallback
                JsonToken.BOOLEAN -> if (reader.nextBoolean()) 1.0 else 0.0
                else -> { reader.skipValue(); fallback }
            }
        } catch (_: Throwable) {
            runCatching { reader.skipValue() }
            fallback
        }
    }

    private fun nextIntSafe(reader: JsonReader, fallback: Int): Int {
        return try {
            when (reader.peek()) {
                JsonToken.NUMBER -> reader.nextDouble().roundToInt()
                JsonToken.STRING -> reader.nextString().toDoubleOrNull()?.roundToInt() ?: fallback
                JsonToken.BOOLEAN -> if (reader.nextBoolean()) 1 else 0
                else -> { reader.skipValue(); fallback }
            }
        } catch (_: Throwable) {
            runCatching { reader.skipValue() }
            fallback
        }
    }

    private fun nextBoolIntSafe(reader: JsonReader, fallback: Int): Int {
        return try {
            when (reader.peek()) {
                JsonToken.BOOLEAN -> if (reader.nextBoolean()) 1 else 0
                JsonToken.NUMBER -> if (reader.nextDouble() != 0.0) 1 else 0
                JsonToken.STRING -> if (reader.nextString().equals("true", true) || reader.nextString().toDoubleOrNull() == 1.0) 1 else 0
                else -> { reader.skipValue(); fallback }
            }
        } catch (_: Throwable) {
            runCatching { reader.skipValue() }
            fallback
        }
    }

    private fun readRpeBeat(reader: JsonReader): Double {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return 0.0
        }
        var whole = 0.0
        var num = 0.0
        var den = 1.0
        var idx = 0
        reader.beginArray()
        while (reader.hasNext()) {
            val v = nextDoubleSafe(reader, if (idx == 2) 1.0 else 0.0)
            when (idx) {
                0 -> whole = v
                1 -> num = v
                2 -> den = v
            }
            idx++
        }
        reader.endArray()
        return whole + if (abs(den) > 1e-9) (num / den) else 0.0
    }

    private class CompactNoteList {
        var size = 0
            private set
        private var cap = 64
        var type = ByteArray(cap)
        var above = ByteArray(cap)
        var startBeat = DoubleArray(cap)
        var endBeat = DoubleArray(cap)
        var posX = FloatArray(cap)
        var speed = FloatArray(cap)

        fun add(t: Int, ab: Int, sb: Double, eb: Double, x: Float, spd: Float) {
            if (size == cap) {
                val nCap = cap + maxOf(64, cap ushr 1)
                type = type.copyOf(nCap)
                above = above.copyOf(nCap)
                startBeat = startBeat.copyOf(nCap)
                endBeat = endBeat.copyOf(nCap)
                posX = posX.copyOf(nCap)
                speed = speed.copyOf(nCap)
                cap = nCap
            }
            val i = size++
            type[i] = t.toByte()
            above[i] = ab.toByte()
            startBeat[i] = sb
            endBeat[i] = eb
            posX[i] = x
            speed[i] = spd
        }
    }

    private data class BpmSeg(val startBeat: Double, val bpm: Double, val startSec: Double)

    private data class RpeEv(
        val sb: Double,
        val eb: Double,
        val sv: Double,
        val ev: Double,
        val easingType: Int,
        val easingLeft: Double,
        val easingRight: Double,
        val bezier: Int,
        val p1x: Double,
        val p1y: Double,
        val p2x: Double,
        val p2y: Double
    )

    private class MutableLayer {
        val moveX = mutableListOf<RpeEv>()
        val moveY = mutableListOf<RpeEv>()
        val rotate = mutableListOf<RpeEv>()
        val alpha = mutableListOf<RpeEv>()
        val speed = mutableListOf<RpeEv>()
    }

    private data class LayerBundle(
        val moveX: List<RpeEv>,
        val moveY: List<RpeEv>,
        val rotate: List<RpeEv>,
        val alpha: List<RpeEv>,
        val speed: List<RpeEv>
    )

    private data class ParsedRpeLine(
        val bpmFactor: Double,
        val fatherIdx: Int,
        val rotateWithFather: Boolean,
        val layers: List<LayerBundle>,
        val notes: CompactNoteList
    )

    private fun finalizeEventList(raw: MutableList<RpeEv>, bpmFactor: Double): List<RpeEv> {
        if (raw.isEmpty()) return emptyList()
        val mapped = if (abs(bpmFactor - 1.0) > 1e-6) {
            raw.map { e -> e.copy(sb = e.sb / bpmFactor, eb = e.eb / bpmFactor) }
        } else {
            raw.toList()
        }
        return mapped.sortedWith(compareBy<RpeEv> { it.sb }.thenBy { it.eb })
    }

    private fun readRpeEventArray(reader: JsonReader, defaultVal: Double, dest: MutableList<RpeEv>) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) {
            reader.skipValue()
            return
        }
        reader.beginArray()
        while (reader.hasNext()) {
            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                reader.skipValue()
                continue
            }
            var sb = 0.0
            var eb = 0.0
            var sv = defaultVal
            var ev = defaultVal
            var hasEv = false
            var easingType = 1
            var easingLeft = 0.0
            var easingRight = 1.0
            var bezier = 0
            var p1x = 0.0
            var p1y = 0.0
            var p2x = 1.0
            var p2y = 1.0

            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "startTime" -> sb = readRpeBeat(reader)
                    "endTime" -> eb = readRpeBeat(reader)
                    "start" -> sv = nextDoubleSafe(reader, defaultVal)
                    "end" -> { hasEv = true; ev = nextDoubleSafe(reader, defaultVal) }
                    "easingType" -> easingType = nextIntSafe(reader, 1)
                    "easingLeft" -> easingLeft = nextDoubleSafe(reader, 0.0).coerceIn(0.0, 1.0)
                    "easingRight" -> easingRight = nextDoubleSafe(reader, 1.0).coerceIn(0.0, 1.0)
                    "bezier" -> bezier = nextIntSafe(reader, 0)
                    "bezierPoints" -> {
                        if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                            var idx = 0
                            reader.beginArray()
                            while (reader.hasNext()) {
                                val v = nextDoubleSafe(reader, if (idx >= 2) 1.0 else 0.0)
                                when (idx) {
                                    0 -> p1x = v
                                    1 -> p1y = v
                                    2 -> p2x = v
                                    3 -> p2y = v
                                }
                                idx++
                            }
                            reader.endArray()
                        } else {
                            reader.skipValue()
                        }
                    }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()

            val finalEv = if (hasEv) ev else sv
            dest.add(
                RpeEv(
                    sb = sb,
                    eb = max(sb, eb),
                    sv = sv,
                    ev = finalEv,
                    easingType = easingType,
                    easingLeft = easingLeft,
                    easingRight = easingRight,
                    bezier = bezier,
                    p1x = p1x, p1y = p1y, p2x = p2x, p2y = p2y
                )
            )
        }
        reader.endArray()
    }

    private fun readRpeNoteInto(reader: JsonReader, dest: CompactNoteList) {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) {
            reader.skipValue()
            return
        }
        var type = 1
        var above = 1
        var sb = 0.0
        var eb = 0.0
        var posX = 0.0
        var spd = 1.0
        var isFake = 0

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "type" -> type = nextIntSafe(reader, 1)
                "above" -> above = nextIntSafe(reader, 1)
                "startTime" -> sb = readRpeBeat(reader)
                "endTime" -> eb = readRpeBeat(reader)
                "positionX" -> posX = nextDoubleSafe(reader, 0.0)
                "speed" -> spd = nextDoubleSafe(reader, 1.0)
                "isFake" -> isFake = nextIntSafe(reader, 0)
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (isFake == 0) {
            dest.add(type, above, sb, max(sb, eb), posX.toFloat(), spd.toFloat())
        }
    }

    private fun readRpeJudgeLine(reader: JsonReader): ParsedRpeLine {
        var bpmFactor = 1.0
        var father = -1
        var rotateWithFather = true
        val rawLayers = mutableListOf<MutableLayer>()
        val notes = CompactNoteList()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "bpmfactor" -> bpmFactor = nextDoubleSafe(reader, 1.0).let { if (it > 1e-4) it else 1.0 }
                "father" -> father = nextIntSafe(reader, -1)
                "rotateWithFather" -> rotateWithFather = (nextBoolIntSafe(reader, 1) != 0)
                "notes" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            readRpeNoteInto(reader, notes)
                        }
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                "eventLayers" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        var li = 0
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                                reader.skipValue()
                                li++
                                continue
                            }
                            val ml = MutableLayer()
                            val defAlpha = if (li == 0) 255.0 else 0.0
                            val defSpeed = if (li == 0) 10.0 else 0.0
                            reader.beginObject()
                            while (reader.hasNext()) {
                                when (reader.nextName()) {
                                    "moveXEvents" -> readRpeEventArray(reader, 0.0, ml.moveX)
                                    "moveYEvents" -> readRpeEventArray(reader, 0.0, ml.moveY)
                                    "rotateEvents" -> readRpeEventArray(reader, 0.0, ml.rotate)
                                    "alphaEvents" -> readRpeEventArray(reader, defAlpha, ml.alpha)
                                    "speedEvents" -> readRpeEventArray(reader, defSpeed, ml.speed)
                                    else -> reader.skipValue()
                                }
                            }
                            reader.endObject()
                            rawLayers.add(ml)
                            li++
                        }
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val layers = if (rawLayers.isEmpty()) {
            listOf(LayerBundle(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()))
        } else {
            rawLayers.map { ml ->
                LayerBundle(
                    moveX = finalizeEventList(ml.moveX, bpmFactor),
                    moveY = finalizeEventList(ml.moveY, bpmFactor),
                    rotate = finalizeEventList(ml.rotate, bpmFactor),
                    alpha = finalizeEventList(ml.alpha, bpmFactor),
                    speed = finalizeEventList(ml.speed, bpmFactor)
                )
            }
        }
        return ParsedRpeLine(bpmFactor, father, rotateWithFather, layers, notes)
    }

    private fun buildBpmTimelineFromPairs(raw: MutableList<Pair<Double, Double>>): List<BpmSeg> {
        if (raw.isEmpty()) raw.add(0.0 to 120.0)
        raw.sortBy { it.first }
        val res = mutableListOf<BpmSeg>()
        var accSec = 0.0
        for (i in raw.indices) {
            val (b, bpm) = raw[i]
            if (i > 0) {
                val prev = raw[i - 1]
                accSec += (b - prev.first) * (60.0 / prev.second)
            }
            res.add(BpmSeg(b, bpm, accSec))
        }
        return res
    }

    private fun beatToSec(beat: Double, timeline: List<BpmSeg>): Double {
        var seg = timeline[0]
        for (s in timeline) {
            if (s.startBeat <= beat + BEAT_EPS) seg = s else break
        }
        return seg.startSec + (beat - seg.startBeat) * (60.0 / seg.bpm)
    }

    private fun secToOfficialTicks(sec: Double, refBpm: Double): Double = sec * refBpm / 1.875

    private fun evalRpeEasing(type: Int, rawT: Double): Double {
        val t = rawT.coerceIn(0.0, 1.0)
        if (t <= 0.0) return 0.0
        if (t >= 1.0) return 1.0
        val u = 1.0 - t
        return when (type) {
            1 -> t
            2 -> sin(t * PI * 0.5)
            3 -> 1.0 - cos(t * PI * 0.5)
            4 -> 1.0 - u * u
            5 -> t * t
            6 -> 0.5 * (1.0 - cos(PI * t))
            7 -> if (t < 0.5) 2.0 * t * t else 1.0 - 2.0 * u * u
            8 -> 1.0 - u * u * u
            9 -> t * t * t
            10 -> 1.0 - u * u * u * u
            11 -> t * t * t * t
            12 -> if (t < 0.5) 4.0 * t * t * t else 1.0 - 4.0 * u * u * u
            13 -> if (t < 0.5) 8.0 * t * t * t * t else 1.0 - 8.0 * u * u * u * u
            14 -> 1.0 - u.pow(5.0)
            15 -> t.pow(5.0)
            16 -> 1.0 - 2.0.pow(-10.0 * t)
            17 -> 2.0.pow(10.0 * (t - 1.0))
            18 -> sqrt(max(0.0, 1.0 - u * u))
            19 -> 1.0 - sqrt(max(0.0, 1.0 - t * t))
            20 -> {
                val c1 = 1.70158
                1.0 + (c1 + 1.0) * (-u).pow(3.0) + c1 * u * u
            }
            21 -> {
                val c1 = 1.70158
                (c1 + 1.0) * t * t * t - c1 * t * t
            }
            22 -> if (t < 0.5) {
                0.5 * (1.0 - sqrt(max(0.0, 1.0 - 4.0 * t * t)))
            } else {
                0.5 * (sqrt(max(0.0, 1.0 - (-2.0 * t + 2.0).let { it * it })) + 1.0)
            }
            23 -> {
                val c2 = 1.70158 * 1.525
                if (t < 0.5) {
                    val x = 2.0 * t
                    0.5 * (x * x * ((c2 + 1.0) * x - c2))
                } else {
                    val x = 2.0 * t - 2.0
                    0.5 * (x * x * ((c2 + 1.0) * x + c2) + 2.0)
                }
            }
            24 -> {
                val c4 = (2.0 * PI) / 3.0
                2.0.pow(-10.0 * t) * sin((t * 10.0 - 0.75) * c4) + 1.0
            }
            25 -> {
                val c4 = (2.0 * PI) / 3.0
                -(2.0.pow(10.0 * t - 10.0) * sin((t * 10.0 - 10.75) * c4))
            }
            26 -> evalOutBounce(t)
            27 -> 1.0 - evalOutBounce(1.0 - t)
            28 -> if (t < 0.5) 0.5 * (1.0 - evalOutBounce(1.0 - 2.0 * t))
                  else 0.5 * (1.0 + evalOutBounce(2.0 * t - 1.0))
            29 -> {
                val c5 = (2.0 * PI) / 4.5
                if (t < 0.5) -0.5 * (2.0.pow(20.0 * t - 10.0) * sin((20.0 * t - 11.125) * c5))
                else 0.5 * (2.0.pow(-20.0 * t + 10.0) * sin((20.0 * t - 11.125) * c5)) + 1.0
            }
            else -> t
        }
    }

    private fun evalOutBounce(rawX: Double): Double {
        var x = rawX
        val n1 = 7.5625
        val d1 = 2.75
        return when {
            x < 1.0 / d1 -> n1 * x * x
            x < 2.0 / d1 -> { x -= 1.5 / d1; n1 * x * x + 0.75 }
            x < 2.5 / d1 -> { x -= 2.25 / d1; n1 * x * x + 0.9375 }
            else -> { x -= 2.625 / d1; n1 * x * x + 0.984375 }
        }
    }

    private fun evalCubicBezierY(p1x: Double, p1y: Double, p2x: Double, p2y: Double, targetX: Double): Double {
        if (targetX <= 0.0) return 0.0
        if (targetX >= 1.0) return 1.0
        var lo = 0.0
        var hi = 1.0
        for (iter in 0 until 20) {
            val mid = 0.5 * (lo + hi)
            val inv = 1.0 - mid
            val x = 3.0 * inv * inv * mid * p1x + 3.0 * inv * mid * mid * p2x + mid * mid * mid
            if (x < targetX) lo = mid else hi = mid
        }
        val s = 0.5 * (lo + hi)
        val inv = 1.0 - s
        return 3.0 * inv * inv * s * p1y + 3.0 * inv * s * s * p2y + s * s * s
    }

    private fun evalEventFraction(ev: RpeEv, rawT: Double): Double {
        val t = rawT.coerceIn(0.0, 1.0)
        if (ev.bezier == 1) return evalCubicBezierY(ev.p1x, ev.p1y, ev.p2x, ev.p2y, t)
        val l = ev.easingLeft
        val r = ev.easingRight
        if (abs(l) > 1e-6 || abs(r - 1.0) > 1e-6) {
            val fl = evalRpeEasing(ev.easingType, l)
            val fr = evalRpeEasing(ev.easingType, r)
            val fu = evalRpeEasing(ev.easingType, l + (r - l) * t)
            val denom = fr - fl
            return if (abs(denom) > 1e-9) (fu - fl) / denom else evalRpeEasing(ev.easingType, t)
        }
        return evalRpeEasing(ev.easingType, t)
    }

    private fun evalEvValue(ev: RpeEv, beat: Double): Double {
        val dur = ev.eb - ev.sb
        if (dur <= BEAT_EPS) return ev.ev
        return ev.sv + (ev.ev - ev.sv) * evalEventFraction(ev, (beat - ev.sb) / dur)
    }

    private fun evalLayerAt(events: List<RpeEv>, beat: Double, fromRight: Boolean, defaultVal: Double): Double {
        if (events.isEmpty()) return defaultVal
        if (fromRight) {
            if (beat < events[0].sb - BEAT_EPS) return events[0].sv
            for (i in events.indices.reversed()) {
                val e = events[i]
                if (e.sb <= beat + BEAT_EPS && e.eb > beat + BEAT_EPS) return evalEvValue(e, beat)
            }
            for (i in events.indices.reversed()) {
                val e = events[i]
                if (e.eb <= beat + BEAT_EPS) return e.ev
            }
            return events[0].sv
        } else {
            if (beat <= events[0].sb + BEAT_EPS) return events[0].sv
            for (i in events.indices.reversed()) {
                val e = events[i]
                if (e.sb < beat - BEAT_EPS && e.eb >= beat - BEAT_EPS) return evalEvValue(e, beat)
            }
            for (i in events.indices.reversed()) {
                val e = events[i]
                if (e.eb <= beat + BEAT_EPS) return e.ev
            }
            return events[0].sv
        }
    }

    private fun inspectActiveNonLinear(events: List<RpeEv>, b0: Double, b1: Double): Int {
        // Returns: 0 = linear, 1 = non-linear standard easing, 2 = elastic/bounce easing (24..29)
        val mid = 0.5 * (b0 + b1)
        for (i in events.indices.reversed()) {
            val e = events[i]
            if (e.sb <= mid && e.eb >= mid && e.eb - e.sb > BEAT_EPS) {
                if (abs(e.ev - e.sv) <= 1e-6) return 0
                if (e.bezier == 1 || e.easingType != 1 || abs(e.easingLeft) > 1e-6 || abs(e.easingRight - 1.0) > 1e-6) {
                    return if (e.easingType in 24..29) 2 else 1
                }
                return 0
            }
        }
        return 0
    }

    private fun evalSum(
        line: ParsedRpeLine,
        selector: (LayerBundle) -> List<RpeEv>,
        beat: Double,
        fromRight: Boolean,
        layer0Default: Double
    ): Double {
        var total = 0.0
        for (idx in line.layers.indices) {
            val evs = selector(line.layers[idx])
            val def = if (idx == 0) layer0Default else 0.0
            total += evalLayerAt(evs, beat, fromRight, def)
        }
        return total
    }

    private fun evalWorldTransform(
        lineIdx: Int,
        lines: List<ParsedRpeLine>,
        beat: Double,
        fromRight: Boolean,
        depth: Int = 0
    ): Triple<Double, Double, Double> {
        val line = lines[lineIdx]
        val lx = evalSum(line, { it.moveX }, beat, fromRight, 0.0)
        val ly = evalSum(line, { it.moveY }, beat, fromRight, 0.0)
        val lRot = evalSum(line, { it.rotate }, beat, fromRight, 0.0)
        val fi = line.fatherIdx
        if (fi in lines.indices && fi != lineIdx && depth < 8) {
            val (px, py, pRot) = evalWorldTransform(fi, lines, beat, fromRight, depth + 1)
            val rad = -pRot * PI / 180.0
            val c = cos(rad)
            val s = sin(rad)
            val wx = px + lx * c - ly * s
            val wy = py + lx * s + ly * c
            val wRot = if (line.rotateWithFather) pRot + lRot else lRot
            return Triple(wx, wy, wRot)
        }
        return Triple(lx, ly, lRot)
    }

    private fun collectFamilyIndices(lineIdx: Int, lines: List<ParsedRpeLine>): List<Int> {
        val chain = mutableListOf<Int>()
        val seen = HashSet<Int>()
        var cur = lineIdx
        while (cur in lines.indices && seen.add(cur) && chain.size < 8) {
            chain.add(cur)
            cur = lines[cur].fatherIdx
        }
        return chain
    }

    private data class Seg2(val st: Double, val et: Double, val sx: Double, val ex: Double, val sy: Double, val ey: Double)
    private data class Seg1(val st: Double, val et: Double, val s: Double, val e: Double)
    private data class SpeedSeg(val st: Double, val et: Double, val v: Double, var fp: Double = 0.0)

    private fun buildContiguousSpeedSegments(
        line: ParsedRpeLine,
        timeline: List<BpmSeg>,
        refBpm: Double
    ): List<SpeedSeg> {
        val beatsSet = sortedSetOf(0.0)
        for (bs in timeline) {
            if (bs.startBeat > 0.0) beatsSet.add(bs.startBeat)
        }
        for (lb in line.layers) {
            for (e in lb.speed) {
                beatsSet.add(max(0.0, e.sb))
                beatsSet.add(max(0.0, e.eb))
            }
        }

        val beats = beatsSet.toList()
        fun evalSpeedAt(beat: Double, fromRight: Boolean): Double {
            return (evalSum(line, { it.speed }, beat, fromRight, 10.0) / 4.5).coerceIn(-5000.0, 5000.0)
        }

        val segs = mutableListOf<SpeedSeg>()
        var cursor = 0.0
        for (i in 0 until beats.size - 1) {
            val b0 = beats[i]
            val b1 = beats[i + 1]
            if (b1 <= b0 + BEAT_EPS) continue
            val s0 = evalSpeedAt(b0, fromRight = true)
            val s1 = evalSpeedAt(b1, fromRight = false)
            val durSec = max(0.0, beatToSec(b1, timeline) - beatToSec(b0, timeline))
            val steps = if (abs(s1 - s0) > 1e-4) ceil(durSec / 0.06).toInt().coerceIn(2, 12) else 1
            for (s in 0 until steps) {
                val sb = b0 + (b1 - b0) * s / steps
                val eb = b0 + (b1 - b0) * (s + 1) / steps
                val st = cursor
                val et = secToOfficialTicks(beatToSec(eb, timeline), refBpm)
                if (et <= st + 1e-5) continue
                val vMid = 0.5 * (evalSpeedAt(sb, s == 0) + evalSpeedAt(eb, s + 1 < steps))
                cursor = et
                val prev = segs.lastOrNull()
                if (prev != null && abs(prev.v - vMid) < 1e-4) {
                    segs[segs.lastIndex] = prev.copy(et = et)
                } else {
                    segs.add(SpeedSeg(st, et, vMid))
                }
            }
        }

        val tailSpeed = evalSpeedAt(beats.last(), fromRight = false)
        val prevLast = segs.lastOrNull()
        if (prevLast != null && abs(prevLast.v - tailSpeed) < 1e-4) {
            segs[segs.lastIndex] = prevLast.copy(et = 1_000_000_000.0)
        } else {
            segs.add(SpeedSeg(cursor, 1_000_000_000.0, tailSpeed))
        }

        var fp = 0.0
        for (sg in segs) {
            sg.fp = fp
            fp += (sg.et - sg.st) * (1.875 / refBpm) * sg.v
        }
        return segs
    }

    private fun buildContiguousMoveSegments(
        lineIdx: Int,
        lines: List<ParsedRpeLine>,
        timeline: List<BpmSeg>,
        refBpm: Double
    ): List<Seg2> {
        val family = collectFamilyIndices(lineIdx, lines)
        val beatsSet = sortedSetOf(0.0)
        for (bs in timeline) {
            if (bs.startBeat > 0.0) beatsSet.add(bs.startBeat)
        }
        for (idx in family) {
            for (lb in lines[idx].layers) {
                for (e in lb.moveX) { beatsSet.add(max(0.0, e.sb)); beatsSet.add(max(0.0, e.eb)) }
                for (e in lb.moveY) { beatsSet.add(max(0.0, e.sb)); beatsSet.add(max(0.0, e.eb)) }
                if (family.size > 1 && idx != lineIdx) {
                    for (e in lb.rotate) { beatsSet.add(max(0.0, e.sb)); beatsSet.add(max(0.0, e.eb)) }
                }
            }
        }

        val beats = beatsSet.toList()
        fun normX(rx: Double) = (rx + 675.0) / 1350.0
        fun normY(ry: Double) = (ry + 450.0) / 900.0

        val segs = mutableListOf<Seg2>()
        val (initX, initY, _) = evalWorldTransform(lineIdx, lines, 0.0, fromRight = true)
        val firstStartTick = secToOfficialTicks(beatToSec(beats.first(), timeline), refBpm)

        for (i in 0 until beats.size - 1) {
            val b0 = beats[i]
            val b1 = beats[i + 1]
            if (b1 <= b0 + BEAT_EPS) continue
            val durSec = max(0.0, beatToSec(b1, timeline) - beatToSec(b0, timeline))

            var nonLinKind = if (family.size > 1) 1 else 0
            if (nonLinKind == 0) {
                for (lb in lines[lineIdx].layers) {
                    nonLinKind = max(nonLinKind, max(inspectActiveNonLinear(lb.moveX, b0, b1), inspectActiveNonLinear(lb.moveY, b0, b1)))
                }
            }
            if (nonLinKind == 0 && timeline.any { it.startBeat > b0 + BEAT_EPS && it.startBeat < b1 - BEAT_EPS }) {
                nonLinKind = 1
            }

            var steps = 1
            if (nonLinKind > 0) {
                val (xA, yA, _) = evalWorldTransform(lineIdx, lines, b0, fromRight = true)
                val (xB, yB, _) = evalWorldTransform(lineIdx, lines, b1, fromRight = false)
                val (xM, yM, _) = evalWorldTransform(lineIdx, lines, 0.5 * (b0 + b1), fromRight = true)
                val errX = abs(normX(xM) - 0.5 * (normX(xA) + normX(xB)))
                val errY = abs(normY(yM) - 0.5 * (normY(yA) + normY(yB)))
                if (nonLinKind == 2 || max(errX, errY) >= 0.002) {
                    val cap = if (nonLinKind == 2) 16 else 12
                    steps = ceil(durSec / 0.06).toInt().coerceIn(2, cap)
                }
            }

            for (s in 0 until steps) {
                val sb = b0 + (b1 - b0) * s / steps
                val eb = b0 + (b1 - b0) * (s + 1) / steps
                val t0 = secToOfficialTicks(beatToSec(sb, timeline), refBpm)
                val t1 = secToOfficialTicks(beatToSec(eb, timeline), refBpm)
                if (t1 <= t0 + 1e-5) continue
                val (wx0, wy0, _) = evalWorldTransform(lineIdx, lines, sb, fromRight = (s == 0))
                val (wx1, wy1, _) = evalWorldTransform(lineIdx, lines, eb, fromRight = (s + 1 < steps))
                segs.add(Seg2(t0, t1, normX(wx0), normX(wx1), normY(wy0), normY(wy1)))
            }
        }

        val finalSegs = mutableListOf<Seg2>()
        finalSegs.add(Seg2(-999999.0, firstStartTick, normX(initX), normX(initX), normY(initY), normY(initY)))
        var cursor = firstStartTick
        for (sg in segs) {
            val st = cursor
            val et = sg.et
            if (et <= st + 1e-5) continue
            cursor = et
            val prev = finalSegs.last()
            val isConst = abs(sg.sx - sg.ex) < 1e-4 && abs(sg.sy - sg.ey) < 1e-4
            val prevConst = abs(prev.sx - prev.ex) < 1e-4 && abs(prev.sy - prev.ey) < 1e-4
            if (isConst && prevConst && prev.st > -999000.0 && abs(sg.sx - prev.sx) < 1e-4 && abs(sg.sy - prev.sy) < 1e-4) {
                finalSegs[finalSegs.lastIndex] = prev.copy(et = et)
            } else {
                finalSegs.add(sg.copy(st = st, et = et))
            }
        }
        val (endX, endY, _) = evalWorldTransform(lineIdx, lines, beats.last(), fromRight = false)
        val nxEnd = normX(endX)
        val nyEnd = normY(endY)
        finalSegs.add(Seg2(cursor, 1_000_000_000.0, nxEnd, nxEnd, nyEnd, nyEnd))
        return finalSegs
    }

    private fun buildContiguousScalarSegments(
        lineIdx: Int,
        lines: List<ParsedRpeLine>,
        timeline: List<BpmSeg>,
        refBpm: Double,
        isRotate: Boolean
    ): List<Seg1> {
        val family = if (isRotate) collectFamilyIndices(lineIdx, lines) else listOf(lineIdx)
        val beatsSet = sortedSetOf(0.0)
        for (bs in timeline) {
            if (bs.startBeat > 0.0) beatsSet.add(bs.startBeat)
        }
        for (idx in family) {
            for (lb in lines[idx].layers) {
                val arr = if (isRotate) lb.rotate else lb.alpha
                for (e in arr) {
                    beatsSet.add(max(0.0, e.sb))
                    beatsSet.add(max(0.0, e.eb))
                }
            }
        }

        val beats = beatsSet.toList()
        fun evalAt(beat: Double, fromRight: Boolean): Double {
            return if (isRotate) {
                -evalWorldTransform(lineIdx, lines, beat, fromRight).third
            } else {
                (evalSum(lines[lineIdx], { it.alpha }, beat, fromRight, 255.0) / 255.0).coerceIn(0.0, 1.0)
            }
        }

        val segs = mutableListOf<Seg1>()
        val initVal = evalAt(0.0, fromRight = true)
        val firstStartTick = secToOfficialTicks(beatToSec(beats.first(), timeline), refBpm)

        for (i in 0 until beats.size - 1) {
            val b0 = beats[i]
            val b1 = beats[i + 1]
            if (b1 <= b0 + BEAT_EPS) continue
            val durSec = max(0.0, beatToSec(b1, timeline) - beatToSec(b0, timeline))

            var nonLinKind = if (isRotate && family.size > 1) 1 else 0
            if (nonLinKind == 0) {
                for (lb in lines[lineIdx].layers) {
                    val evs = if (isRotate) lb.rotate else lb.alpha
                    nonLinKind = max(nonLinKind, inspectActiveNonLinear(evs, b0, b1))
                }
            }
            if (nonLinKind == 0 && timeline.any { it.startBeat > b0 + BEAT_EPS && it.startBeat < b1 - BEAT_EPS }) {
                nonLinKind = 1
            }

            var steps = 1
            if (nonLinKind > 0) {
                val vA = evalAt(b0, fromRight = true)
                val vB = evalAt(b1, fromRight = false)
                val vM = evalAt(0.5 * (b0 + b1), fromRight = true)
                val scale = if (isRotate) 1.0 / 90.0 else 1.0
                val err = abs(vM - 0.5 * (vA + vB)) * scale
                if (nonLinKind == 2 || err >= 0.002) {
                    val cap = if (nonLinKind == 2) 16 else 12
                    steps = ceil(durSec / 0.06).toInt().coerceIn(2, cap)
                }
            }

            for (s in 0 until steps) {
                val sb = b0 + (b1 - b0) * s / steps
                val eb = b0 + (b1 - b0) * (s + 1) / steps
                val t0 = secToOfficialTicks(beatToSec(sb, timeline), refBpm)
                val t1 = secToOfficialTicks(beatToSec(eb, timeline), refBpm)
                if (t1 <= t0 + 1e-5) continue
                segs.add(Seg1(t0, t1, evalAt(sb, s == 0), evalAt(eb, s + 1 < steps)))
            }
        }

        val finalSegs = mutableListOf<Seg1>()
        finalSegs.add(Seg1(-999999.0, firstStartTick, initVal, initVal))
        var cursor = firstStartTick
        for (sg in segs) {
            val st = cursor
            val et = sg.et
            if (et <= st + 1e-5) continue
            cursor = et
            val prev = finalSegs.last()
            val isConst = abs(sg.s - sg.e) < 1e-4
            val prevConst = abs(prev.s - prev.e) < 1e-4
            if (isConst && prevConst && prev.st > -999000.0 && abs(sg.s - prev.s) < 1e-4) {
                finalSegs[finalSegs.lastIndex] = prev.copy(et = et)
            } else {
                finalSegs.add(sg.copy(st = st, et = et))
            }
        }
        val endVal = evalAt(beats.last(), fromRight = false)
        finalSegs.add(Seg1(cursor, 1_000_000_000.0, endVal, endVal))
        return finalSegs
    }

    private fun evalFloorPosAndSpeed(
        speedSegs: List<SpeedSeg>,
        tick: Double,
        refBpm: Double,
        fpOut: DoubleArray
    ) {
        // Binary search on monotonically increasing et
        var lo = 0
        var hi = speedSegs.lastIndex
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (tick < speedSegs[mid].et) hi = mid else lo = mid + 1
        }
        val sg = speedSegs[lo]
        val dt = max(0.0, tick - sg.st)
        fpOut[0] = sg.fp + dt * (1.875 / refBpm) * sg.v
        fpOut[1] = sg.v
    }

    /**
     * Time-weighted average of the judge-line speed over the tick range [t0, t1].
     *
     * Official-format Hold notes store the absolute speed of the hold's tail, and the engine
     * derives the body length from `holdDuration * speed`. To keep the rendered body at the
     * same length as the source chart, the stored value has to describe the line speed over the
     * whole hold rather than only at its head.
     */
    private fun averageSpeedOver(speedSegs: List<SpeedSeg>, t0: Double, t1: Double): Double {
        if (speedSegs.isEmpty()) return 0.0
        if (t1 <= t0) {
            val fp = DoubleArray(2)
            evalFloorPosAndSpeed(speedSegs, t0, 1.0, fp)
            return fp[1]
        }
        var weighted = 0.0
        var span = 0.0
        for (sg in speedSegs) {
            val a = max(sg.st, t0)
            val b = min(sg.et, t1)
            if (b <= a) continue
            val d = b - a
            weighted += d * sg.v
            span += d
        }
        if (span <= 1e-9) {
            val fp = DoubleArray(2)
            evalFloorPosAndSpeed(speedSegs, t0, 1.0, fp)
            return fp[1]
        }
        return weighted / span
    }

    private fun appendNum4(sb: StringBuilder, raw: Double) {
        if (!raw.isFinite()) {
            sb.append('0')
            return
        }
        val scaled = round(raw * 10000.0)
        if (scaled == 0.0) {
            sb.append('0')
            return
        }
        if (abs(scaled) >= 9e14) {
            sb.append(raw.toLong())
            return
        }
        var n = scaled.toLong()
        if (n < 0L) {
            sb.append('-')
            n = -n
        }
        val whole = n / 10000L
        var frac = (n % 10000L).toInt()
        sb.append(whole)
        if (frac == 0) return
        sb.append('.')
        var div = 1000
        while (frac > 0 && div > 0) {
            val d = frac / div
            sb.append(('0'.code + d).toChar())
            frac %= div
            div /= 10
        }
    }

    private fun convertRpeStreamToFormat3(reader: JsonReader, writer: BufferedWriter) {
        var offsetMs = 0.0
        val bpmRaw = mutableListOf<Pair<Double, Double>>()
        val parsedLines = mutableListOf<ParsedRpeLine>()

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "META" -> {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            when (reader.nextName()) {
                                "offset" -> offsetMs = nextDoubleSafe(reader, 0.0)
                                else -> reader.skipValue()
                            }
                        }
                        reader.endObject()
                    } else {
                        reader.skipValue()
                    }
                }
                "BPMList" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                var beat = 0.0
                                var bpm = 120.0
                                reader.beginObject()
                                while (reader.hasNext()) {
                                    when (reader.nextName()) {
                                        "startTime" -> beat = readRpeBeat(reader)
                                        "bpm" -> bpm = nextDoubleSafe(reader, 120.0).coerceAtLeast(1.0)
                                        else -> reader.skipValue()
                                    }
                                }
                                reader.endObject()
                                bpmRaw.add(beat to bpm)
                            } else {
                                reader.skipValue()
                            }
                        }
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                "judgeLineList" -> {
                    if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                        reader.beginArray()
                        while (reader.hasNext()) {
                            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                                parsedLines.add(readRpeJudgeLine(reader))
                            } else {
                                reader.skipValue()
                            }
                        }
                        reader.endArray()
                    } else {
                        reader.skipValue()
                    }
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        if (parsedLines.isEmpty()) {
            throw IllegalStateException("RPE 谱面不包含任何判定线 (judgeLineList 为空)")
        }

        val timeline = buildBpmTimelineFromPairs(bpmRaw)
        /* hold-fx: "bpm" in the official Format-3 JSON is the chart's TRUE tempo, not a
         * tick-resolution knob. Phigros 4.1.0 derives the Hold judgement-effect (particle
         * trail) cadence from it inside HoldControl.NoteMove (RVA 0x1d85b54):
         *
         *     0x1d860d0  ldr  s0, [x0, #0x10]    ; JudgeLine.bpm (from this JSON field)
         *     0x1d860d8  mov  w8, #0x42700000    ; 60.0f
         *     0x1d860e4  fdiv s0, s1, s0         ; 60 / bpm
         *     0x1d860ec  fmul s0, s0, s1         ; * 0.5  ->  30 / bpm  seconds
         *     0x1d860f4  fcmp s8, s0             ; s8 = HoldControl+0x88 (FX timer)
         *     0x1d860f8  b.lt skip               ; spawn only when timer >= 30/bpm
         *     0x1d8631c  bl   Object.Instantiate ; the effect prefab
         *     0x1d86234  str  wzr, [x19, #0x88]  ; timer = 0
         *
         * The timer accumulates real seconds (0x1d872bc..0x1d872d0: timer += Time.deltaTime),
         * so the native spacing is exactly one effect every 30 / bpm seconds.
         *
         * This used to write clamp(firstBpm * 4, 120, 960). A 4x-too-large bpm made the
         * interval 4x too short, i.e. a Hold trail 4x denser than any official chart -
         * the reported "自制谱长条判定特效间隙过短 / 特效特别密". Official charts write the
         * real tempo (observed 100..210), giving 0.14..0.30 s between effects.
         *
         * Note timing is unaffected: the engine converts ticks with the very same field
         * (seconds = ticks * 1.875 / bpm, LevelControl.SetInformation 0x1d79978..0x1d79988
         * and 0x1d799cc..0x1d799dc for holdTime), so one tick is exactly 1/32 beat - the
         * official grid - at any tempo. The clamp only guards pathological BPMList entries
         * (the reader already forces bpm >= 1); real charts fall through it untouched and
         * keep the same cadence an official chart of the same tempo would produce. */
        val refBpm = timeline.first().bpm.coerceIn(30.0, 240.0)
        val sb = StringBuilder(8192)
        val fpPair = DoubleArray(2)

        fun flushSbIfNeeded() {
            if (sb.length >= 6144) {
                writer.write(sb.toString())
                sb.setLength(0)
            }
        }

        sb.append("{\"formatVersion\":3,\"offset\":")
        appendNum4(sb, offsetMs / 1000.0)
        sb.append(",\"judgeLineList\":[")

        for (i in parsedLines.indices) {
            if (i > 0) sb.append(',')
            val pl = parsedLines[i]
            val speedSegs = buildContiguousSpeedSegments(pl, timeline, refBpm)

            sb.append("{\"bpm\":")
            appendNum4(sb, refBpm)

            // Convert & sort notes for above / below in compact primitive arrays
            val notes = pl.notes
            val nCnt = notes.size
            val timeTickArr = IntArray(nCnt)
            val holdTickArr = IntArray(nCnt)
            val offTypeArr = IntArray(nCnt)
            val speedArr = FloatArray(nCnt)
            val fpArr = DoubleArray(nCnt)
            val aboveIndices = IntArray(nCnt)
            val belowIndices = IntArray(nCnt)
            var aboveCnt = 0
            var belowCnt = 0

            for (ni in 0 until nCnt) {
                val rpeType = notes.type[ni].toInt()
                val offType = when (rpeType) {
                    1 -> 1
                    2 -> 3
                    3 -> 4
                    4 -> 2
                    else -> 1
                }
                val sBeat = notes.startBeat[ni] / pl.bpmFactor
                val eBeat = notes.endBeat[ni] / pl.bpmFactor
                val startSec = beatToSec(sBeat, timeline)
                val endSec = beatToSec(eBeat, timeline)
                val tTick = secToOfficialTicks(startSec, refBpm).roundToInt().coerceAtLeast(0)
                val hTick = if (offType == 3) secToOfficialTicks(max(0.0, endSec - startSec), refBpm).roundToInt().coerceAtLeast(1) else 0
                evalFloorPosAndSpeed(speedSegs, tTick.toDouble(), refBpm, fpPair)
                val rpeNoteSpd = notes.speed[ni].toDouble().coerceIn(0.05, 20.0)
                val finSpd = if (offType == 3) {
                    // Official-format Hold carries the ABSOLUTE speed of its TAIL
                    // (the head's scroll factor is always 1). The engine draws the body as
                    //   tail - head = holdDuration * note.speed
                    // so the speed must describe the whole hold, not just its head.
                    // Using the head's line speed shortens the body whenever the line
                    // speed changes during the hold, leaving a visible gap.
                    // Official charts write the time-weighted average of the line speed
                    // across the hold; for constant line speed (the common case) that is
                    // identical to the head/tail value.
                    val avgSpd = averageSpeedOver(speedSegs, tTick.toDouble(), (tTick + hTick).toDouble())
                    val absSpd = abs(avgSpd)
                    val holdBase = if (absSpd in 0.05..50.0) absSpd else 2.2222
                    (holdBase * rpeNoteSpd).coerceIn(0.05, 50.0).toFloat()
                } else {
                    rpeNoteSpd.toFloat()
                }

                timeTickArr[ni] = tTick
                holdTickArr[ni] = hTick
                offTypeArr[ni] = offType
                speedArr[ni] = finSpd
                fpArr[ni] = fpPair[0]
                if (notes.above[ni].toInt() == 1) {
                    aboveIndices[aboveCnt++] = ni
                } else {
                    belowIndices[belowCnt++] = ni
                }
            }

            fun quicksortByTime(arr: IntArray, lo: Int, hi: Int) {
                if (lo >= hi) return
                var i = lo
                var j = hi
                val pivot = timeTickArr[arr[(lo + hi) ushr 1]]
                while (i <= j) {
                    while (timeTickArr[arr[i]] < pivot) i++
                    while (timeTickArr[arr[j]] > pivot) j--
                    if (i <= j) {
                        val tmp = arr[i]; arr[i] = arr[j]; arr[j] = tmp
                        i++; j--
                    }
                }
                if (lo < j) quicksortByTime(arr, lo, j)
                if (i < hi) quicksortByTime(arr, i, hi)
            }

            fun writeNoteArray(key: String, idxArr: IntArray, count: Int) {
                sb.append(",\"").append(key).append("\":[")
                if (count > 0) {
                    quicksortByTime(idxArr, 0, count - 1)
                    for (k in 0 until count) {
                        val ni = idxArr[k]
                        if (k > 0) sb.append(',')
                        sb.append("{\"type\":").append(offTypeArr[ni])
                        sb.append(",\"time\":").append(timeTickArr[ni])
                        sb.append(",\"positionX\":")
                        appendNum4(sb, notes.posX[ni].toDouble() / 75.9375)
                        sb.append(",\"holdTime\":").append(holdTickArr[ni])
                        sb.append(",\"speed\":")
                        appendNum4(sb, speedArr[ni].toDouble())
                        sb.append(",\"floorPosition\":")
                        appendNum4(sb, fpArr[ni])
                        sb.append('}')
                        flushSbIfNeeded()
                    }
                }
                sb.append(']')
            }

            writeNoteArray("notesAbove", aboveIndices, aboveCnt)
            writeNoteArray("notesBelow", belowIndices, belowCnt)

            sb.append(",\"speedEvents\":[")
            for (si in speedSegs.indices) {
                val sg = speedSegs[si]
                if (si > 0) sb.append(',')
                sb.append("{\"startTime\":"); appendNum4(sb, sg.st)
                sb.append(",\"endTime\":"); appendNum4(sb, sg.et)
                sb.append(",\"value\":"); appendNum4(sb, sg.v)
                sb.append(",\"floorPosition\":"); appendNum4(sb, sg.fp)
                sb.append('}')
                flushSbIfNeeded()
            }
            sb.append(']')

            val moveSegs = buildContiguousMoveSegments(i, parsedLines, timeline, refBpm)
            sb.append(",\"judgeLineMoveEvents\":[")
            for (mi in moveSegs.indices) {
                val sg = moveSegs[mi]
                if (mi > 0) sb.append(',')
                sb.append("{\"startTime\":"); appendNum4(sb, sg.st)
                sb.append(",\"endTime\":"); appendNum4(sb, sg.et)
                sb.append(",\"start\":"); appendNum4(sb, sg.sx)
                sb.append(",\"end\":"); appendNum4(sb, sg.ex)
                sb.append(",\"start2\":"); appendNum4(sb, sg.sy)
                sb.append(",\"end2\":"); appendNum4(sb, sg.ey)
                sb.append('}')
                flushSbIfNeeded()
            }
            sb.append(']')

            val rotSegs = buildContiguousScalarSegments(i, parsedLines, timeline, refBpm, isRotate = true)
            sb.append(",\"judgeLineRotateEvents\":[")
            for (ri in rotSegs.indices) {
                val sg = rotSegs[ri]
                if (ri > 0) sb.append(',')
                sb.append("{\"startTime\":"); appendNum4(sb, sg.st)
                sb.append(",\"endTime\":"); appendNum4(sb, sg.et)
                sb.append(",\"start\":"); appendNum4(sb, sg.s)
                sb.append(",\"end\":"); appendNum4(sb, sg.e)
                sb.append('}')
                flushSbIfNeeded()
            }
            sb.append(']')

            val alphaSegs = buildContiguousScalarSegments(i, parsedLines, timeline, refBpm, isRotate = false)
            sb.append(",\"judgeLineDisappearEvents\":[")
            for (ai in alphaSegs.indices) {
                val sg = alphaSegs[ai]
                if (ai > 0) sb.append(',')
                sb.append("{\"startTime\":"); appendNum4(sb, sg.st)
                sb.append(",\"endTime\":"); appendNum4(sb, sg.et)
                sb.append(",\"start\":"); appendNum4(sb, sg.s)
                sb.append(",\"end\":"); appendNum4(sb, sg.e)
                sb.append('}')
                flushSbIfNeeded()
            }
            sb.append("]}")
            flushSbIfNeeded()
        }

        sb.append("]}")
        if (sb.isNotEmpty()) {
            writer.write(sb.toString())
            sb.setLength(0)
        }
    }
}
