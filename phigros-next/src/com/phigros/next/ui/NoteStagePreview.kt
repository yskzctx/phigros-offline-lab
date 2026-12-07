package com.phigros.next.ui

import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private enum class PreviewNoteKind { TAP, DRAG, FLICK, HOLD }

private data class PreviewNoteEvent(
    val lane: Float,
    val hitTimeSec: Float,  // within 1.0s loop
    val kind: PreviewNoteKind,
    val holdDurationSec: Float = 0f
)

// Every 1.0 second, ALL 4 note types (Tap / Drag / Flick / Hold) drop once each and strike the line!
private const val PREVIEW_LOOP_SEC = 1.0f
private const val FALL_DURATION_SEC = 0.70f
private const val HITFX_DURATION_SEC = 0.517f

private val ONE_SEC_FOUR_NOTE_PATTERN = listOf(
    PreviewNoteEvent(lane = 0.25f, hitTimeSec = 0.00f, kind = PreviewNoteKind.TAP),
    PreviewNoteEvent(lane = 0.75f, hitTimeSec = 0.25f, kind = PreviewNoteKind.DRAG),
    PreviewNoteEvent(lane = 0.36f, hitTimeSec = 0.50f, kind = PreviewNoteKind.FLICK),
    PreviewNoteEvent(lane = 0.64f, hitTimeSec = 0.75f, kind = PreviewNoteKind.HOLD, holdDurationSec = 0.34f)
)

private data class LoadedSpriteSlot(
    val bitmap: ImageBitmap?,
    val rawWidth: Int
)

private data class LoadedActiveSkinSprites(
    val sourceLabel: String,
    val isGameDefault: Boolean,
    val click: LoadedSpriteSlot,
    val clickMh: LoadedSpriteSlot,
    val drag: LoadedSpriteSlot,
    val dragMh: LoadedSpriteSlot,
    val flick: LoadedSpriteSlot,
    val flickMh: LoadedSpriteSlot,
    val hold: LoadedSpriteSlot,
    val holdMh: LoadedSpriteSlot,
    val hitFx: ImageBitmap?,
    val fxCols: Int,
    val fxRows: Int,
    val holdTailPx: Int,
    val holdHeadPx: Int,
    val holdTailMhPx: Int,
    val holdHeadMhPx: Int,
    val hitFxScale: Float,
    val fxTint: Color,
    val clickAudioPath: String?,
    val dragAudioPath: String?,
    val flickAudioPath: String?
) {
    val hasAnyTexture: Boolean
        get() = click.bitmap != null || drag.bitmap != null || flick.bitmap != null || hold.bitmap != null

    val hasAnyAudio: Boolean
        get() = clickAudioPath != null || dragAudioPath != null || flickAudioPath != null
}

private class PreviewSoundEngine {
    val pool: SoundPool = SoundPool.Builder()
        .setMaxStreams(8)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_GAME)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
        )
        .build()

    @Volatile var clickId: Int = 0
    @Volatile var dragId: Int = 0
    @Volatile var flickId: Int = 0
    private val readyIds = HashSet<Int>()

    init {
        pool.setOnLoadCompleteListener { _, sampleId, status ->
            if (status == 0) {
                synchronized(readyIds) { readyIds.add(sampleId) }
            }
        }
    }

    fun reload(clickPath: String?, dragPath: String?, flickPath: String?) {
        synchronized(readyIds) {
            if (clickId != 0) pool.unload(clickId)
            if (dragId != 0) pool.unload(dragId)
            if (flickId != 0) pool.unload(flickId)
            readyIds.clear()
            clickId = if (!clickPath.isNullOrBlank()) runCatching { pool.load(clickPath, 1) }.getOrDefault(0) else 0
            dragId = if (!dragPath.isNullOrBlank()) runCatching { pool.load(dragPath, 1) }.getOrDefault(0) else 0
            flickId = if (!flickPath.isNullOrBlank()) runCatching { pool.load(flickPath, 1) }.getOrDefault(0) else 0
        }
    }

    fun play(kind: PreviewNoteKind) {
        val sid = when (kind) {
            PreviewNoteKind.TAP, PreviewNoteKind.HOLD -> clickId
            PreviewNoteKind.DRAG -> dragId
            PreviewNoteKind.FLICK -> flickId
        }
        if (sid == 0) return
        val ready = synchronized(readyIds) { sid in readyIds }
        if (ready) {
            pool.play(sid, 0.92f, 0.92f, 1, 0, 1.0f)
        }
    }

    fun release() {
        runCatching { pool.release() }
    }
}

/**
 * 1:1 True Real-Game-Size Note & HitSound Preview Stage:
 *  - Renders notes at EXACT 1:1 physical in-game screen size (never shrunk to fit the card).
 *  - Every 1.0s, drops 1 Tap + 1 Drag + 1 Flick + 1 Hold onto the golden AP judgment line.
 *  - Plays REAL extracted Phigros hit sounds (`HitSong0/1/2`) or active Phira pack sounds via `SoundPool`.
 *  - Renders REAL extracted Phigros textures or active Phira pack textures (zero hand-drawn fake notes).
 */
@Composable
fun PhiraNotePreviewStage(
    activePack: PhiraRespackItem?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val cacheRev by ModuleCacheHub.revision.collectAsState()
    var sprites by remember { mutableStateOf<LoadedActiveSkinSprites?>(null) }
    var loading by remember { mutableStateOf(true) }
    var previewMultiHighlight by remember { mutableStateOf(false) }
    var soundEnabled by remember { mutableStateOf(true) }
    // Phigros in-game 5-step note scale (0.8x / 0.9x / 1.0x / 1.1x / 1.2x)
    val scaleSteps = remember { listOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f) }
    var noteScaleIdx by remember { mutableStateOf(2) } // default 1.0x
    val noteScale = scaleSteps[noteScaleIdx]

    val soundEngine = remember { PreviewSoundEngine() }
    DisposableEffect(Unit) {
        onDispose { soundEngine.release() }
    }

    // Only observe catalog cacheRev when showing game default skin; never re-trigger on respack bitmap cache updates!
    val defaultRevKey = if (activePack == null) cacheRev else 0
    LaunchedEffect(activePack?.id, activePack?.dirPath, defaultRevKey) {
        loading = true
        val loaded = withContext(Dispatchers.IO) {
            val defaultAudio = ModuleCacheHub.getOrExtractGameAudio(context)
            if (activePack == null) {
                val paths = ModuleCacheHub.getOrExtractGameNotes(context)
                fun slot(key: String, rawMul: Int = 2): LoadedSpriteSlot {
                    val m = paths[key]?.let { ModuleCacheHub.getOrDecodeBitmapWithMeta(it, maxDim = 1024) }
                    return LoadedSpriteSlot(m?.bitmap?.asImageBitmap(), (m?.rawWidth ?: 0) * rawMul)
                }
                val fx = paths["hit_fx.png"]?.let { ModuleCacheHub.getOrDecodeBitmapWithMeta(it, maxDim = 1024).bitmap?.asImageBitmap() }
                LoadedActiveSkinSprites(
                    sourceLabel = if (paths.isNotEmpty()) "1:1 真实大小 · Phigros 原版" else "未检测到本机 Phigros 安装包",
                    isGameDefault = true,
                    click = slot("click.png", 2),
                    clickMh = slot("click_mh.png", 2),
                    drag = slot("drag.png", 2),
                    dragMh = slot("drag_mh.png", 2),
                    flick = slot("flick.png", 2),
                    flickMh = slot("flick_mh.png", 2),
                    hold = slot("hold.png", 4),
                    holdMh = slot("hold_mh.png", 4),
                    hitFx = fx,
                    fxCols = 6,
                    fxRows = 5,
                    holdTailPx = 12,
                    holdHeadPx = 13,
                    holdTailMhPx = 12,
                    holdHeadMhPx = 24,
                    hitFxScale = 1.0f,
                    fxTint = Color(0xFFFFECA0),
                    clickAudioPath = defaultAudio["click.ogg"],
                    dragAudioPath = defaultAudio["drag.ogg"],
                    flickAudioPath = defaultAudio["flick.ogg"]
                )
            } else {
                fun slot(fn: String, maxDim: Int = 1024): Pair<LoadedSpriteSlot, Int> {
                    val m = PhiraRespackStore.decodeSpriteWithMeta(activePack, fn, maxDim = maxDim)
                    return LoadedSpriteSlot(m.bitmap?.asImageBitmap(), m.rawWidth) to m.sampleSize
                }
                val (clickS, _) = slot("click.png", 1600)
                val (clickMhS, _) = slot("click_mh.png", 1600)
                val (dragS, _) = slot("drag.png", 1600)
                val (dragMhS, _) = slot("drag_mh.png", 1600)
                val (flickS, _) = slot("flick.png", 1600)
                val (flickMhS, _) = slot("flick_mh.png", 1600)
                val (holdS, holdScale) = slot("hold.png", 1600)
                val (holdMhS, holdMhScale) = slot("hold_mh.png", 1600)
                val fxBmp = PhiraRespackStore.decodeSpriteWithMeta(activePack, "hit_fx.png", maxDim = 2048).bitmap?.asImageBitmap()
                LoadedActiveSkinSprites(
                    sourceLabel = "1:1 真实大小 · ${activePack.name}",
                    isGameDefault = false,
                    click = clickS,
                    clickMh = clickMhS,
                    drag = dragS,
                    dragMh = dragMhS,
                    flick = flickS,
                    flickMh = flickMhS,
                    hold = holdS,
                    holdMh = holdMhS,
                    hitFx = fxBmp,
                    fxCols = activePack.hitFxCols.coerceIn(1, 16),
                    fxRows = activePack.hitFxRows.coerceIn(1, 16),
                    holdTailPx = (activePack.holdAtlasTail / holdScale.coerceAtLeast(1)),
                    holdHeadPx = (activePack.holdAtlasHead / holdScale.coerceAtLeast(1)),
                    holdTailMhPx = (activePack.holdAtlasTailMh / holdMhScale.coerceAtLeast(1)),
                    holdHeadMhPx = (activePack.holdAtlasHeadMh / holdMhScale.coerceAtLeast(1)),
                    hitFxScale = activePack.hitFxScale.coerceIn(0.2f, 3.0f),
                    fxTint = Color(activePack.perfectColorArgb),
                    clickAudioPath = PhiraRespackStore.findAudioPath(activePack, "click") ?: defaultAudio["click.ogg"],
                    dragAudioPath = PhiraRespackStore.findAudioPath(activePack, "drag") ?: defaultAudio["drag.ogg"],
                    flickAudioPath = PhiraRespackStore.findAudioPath(activePack, "flick") ?: defaultAudio["flick.ogg"]
                )
            }
        }
        sprites = loaded
        soundEngine.reload(loaded.clickAudioPath, loaded.dragAudioPath, loaded.flickAudioPath)
        loading = false
    }

    // Continuous 60/120fps clock (1.0s loop) + exact judgment-line hit sound triggering
    var loopSec by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var startNanos = 0L
        var prevElapsed = -1f
        while (true) {
            withFrameNanos { now ->
                if (startNanos == 0L) startNanos = now
                val elapsed = (now - startNanos) / 1_000_000_000f
                val curMod = elapsed % PREVIEW_LOOP_SEC
                if (prevElapsed >= 0f && soundEnabled) {
                    val prevMod = prevElapsed % PREVIEW_LOOP_SEC
                    val wrapped = curMod < prevMod
                    for (ev in ONE_SEC_FOUR_NOTE_PATTERN) {
                        val t = ev.hitTimeSec
                        val crossed = if (!wrapped) {
                            prevMod < t && curMod >= t
                        } else {
                            // Loop wrapped across 1.0s -> 0.0s boundary
                            (prevMod < t && t <= PREVIEW_LOOP_SEC) || (0f <= t && curMod >= t)
                        }
                        if (crossed) {
                            soundEngine.play(ev.kind)
                        }
                    }
                }
                prevElapsed = elapsed
                loopSec = curMod
            }
        }
    }

    val sp = sprites
    // Exact Phigros 16:9 default 1.0x note physical width derived from REAL screen dimensions (NEVER scaled down!)
    val realScreenLongSideDp = maxOf(config.screenWidthDp, config.screenHeightDp).dp

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Control bar: Normal vs Multi-Press HL + Real HitSound Mute/Unmute
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(false to "普通单键", true to "双押高亮").forEach { (hl, label) ->
                    val selected = previewMultiHighlight == hl
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(
                                if (selected) MiuixTheme.colorScheme.primary
                                else MiuixTheme.colorScheme.surfaceVariant
                            )
                            .clickable { previewMultiHighlight = hl }
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) Color.White else MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MiuixTheme.colorScheme.surfaceVariant)
                        .clickable { noteScaleIdx = (noteScaleIdx + 1) % scaleSteps.size }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = String.format(java.util.Locale.US, "大小 %.1fx", noteScale),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (soundEnabled) MiuixTheme.colorScheme.primary.copy(alpha = 0.18f)
                            else MiuixTheme.colorScheme.surfaceVariant
                        )
                        .clickable { soundEnabled = !soundEnabled }
                        .padding(horizontal = 9.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = if (soundEnabled) "音效：开" else "音效：关",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = if (soundEnabled) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }
        }

        // 1:1 True-Size Preview Viewport (NO proportional scale-down!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(228.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0xFF070A12), Color(0xFF0F1625), Color(0xFF090D16))
                    )
                )
        ) {
            if (sp != null && sp.hasAnyTexture) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val judgeY = h * 0.79f

                    // TRUE 1:1 REAL IN-GAME PHYSICAL WIDTH (~13.2% of real 16:9 gameplay width * noteScale)
                    val realBaseNoteW = realScreenLongSideDp.toPx() * 0.132f * noteScale
                    val clickRefRawW = sp.click.rawWidth.coerceAtLeast(1).toFloat()
                    val fallDist = judgeY + realBaseNoteW * 0.25f

                    // AP judgment line tinted with active respack colorPerfect
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, sp.fxTint.copy(alpha = 0.22f), Color.Transparent),
                            startY = judgeY - 10.dp.toPx(),
                            endY = judgeY + 10.dp.toPx()
                        ),
                        topLeft = Offset(0f, judgeY - 10.dp.toPx()),
                        size = Size(w, 20.dp.toPx())
                    )
                    drawLine(
                        color = sp.fxTint,
                        start = Offset(0f, judgeY),
                        end = Offset(w, judgeY),
                        strokeWidth = 2.6.dp.toPx()
                    )

                    for (ev in ONE_SEC_FOUR_NOTE_PATTERN) {
                        val x = w * ev.lane
                        var dt = ev.hitTimeSec - loopSec
                        if (dt > PREVIEW_LOOP_SEC * 0.5f) dt -= PREVIEW_LOOP_SEC
                        if (dt < -PREVIEW_LOOP_SEC * 0.5f) dt += PREVIEW_LOOP_SEC

                        if (ev.kind == PreviewNoteKind.HOLD) {
                            // Also handle wraparound where hold started at 0.75s and is still active near 0.0s
                            var holdDt = dt
                            if (holdDt > 0.35f) holdDt -= PREVIEW_LOOP_SEC
                            val tailDt = holdDt + ev.holdDurationSec
                            if (holdDt <= FALL_DURATION_SEC && tailDt >= 0f) {
                                val headY = judgeY - (holdDt.coerceAtLeast(0f) / FALL_DURATION_SEC) * fallDist
                                val tailY = judgeY - (tailDt / FALL_DURATION_SEC) * fallDist
                                val bodyTop = tailY.coerceAtLeast(-24f)
                                val bodyBottom = headY.coerceAtMost(judgeY)
                                if (bodyBottom > bodyTop) {
                                    drawRealSizeHoldNote(
                                        x = x,
                                        topY = bodyTop,
                                        bottomY = bodyBottom,
                                        clippedAtHead = holdDt < 0f,
                                        realBaseNoteW = realBaseNoteW,
                                        clickRefRawW = clickRefRawW,
                                        multi = previewMultiHighlight,
                                        sp = sp
                                    )
                                }
                                if (holdDt <= 0f && tailDt >= 0f) {
                                    val pulse = ((-holdDt) % 0.18f) / 0.18f
                                    drawHitEffect(x, judgeY, pulse, realBaseNoteW, sp)
                                }
                            }
                        } else if (dt in 0f..FALL_DURATION_SEC) {
                            val y = judgeY - (dt / FALL_DURATION_SEC) * fallDist
                            drawRealSizeSingleNote(
                                x = x,
                                y = y,
                                realBaseNoteW = realBaseNoteW,
                                clickRefRawW = clickRefRawW,
                                kind = ev.kind,
                                multi = previewMultiHighlight,
                                sp = sp
                            )
                        }

                        // HitFX immediately upon impact (single notes only; Hold renders its own continuous hold pulse above)
                        if (ev.kind != PreviewNoteKind.HOLD) {
                            val sinceHit = (loopSec - ev.hitTimeSec + PREVIEW_LOOP_SEC) % PREVIEW_LOOP_SEC
                            if (sinceHit in 0f..HITFX_DURATION_SEC) {
                                val p = (sinceHit / HITFX_DURATION_SEC).coerceIn(0f, 1f)
                                drawHitEffect(x, judgeY, p, realBaseNoteW, sp)
                            }
                        }
                    }
                }
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = if (loading) "正在从本机 Phigros 提取真实音符贴图与打击音效…" else "未找到可加载的真实音符贴图（请确认已安装 Phigros 或导入有效音符包）",
                        fontSize = 12.sp,
                        color = Color.White.copy(alpha = 0.72f)
                    )
                }
            }

            // Top-left live status badge
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.56f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = sp?.sourceLabel ?: "正在加载当前音符…",
                    fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.90f)
                )
            }
        }

        // Compact real active-skin 4-texture strip (Tap / Drag / Flick / Hold)
        if (sp != null && sp.hasAnyTexture) {
            val stripItems = listOf(
                Triple("Tap", if (previewMultiHighlight) (sp.clickMh.bitmap ?: sp.click.bitmap) else sp.click.bitmap, false),
                Triple("Drag", if (previewMultiHighlight) (sp.dragMh.bitmap ?: sp.drag.bitmap) else sp.drag.bitmap, false),
                Triple("Flick", if (previewMultiHighlight) (sp.flickMh.bitmap ?: sp.flick.bitmap) else sp.flick.bitmap, false),
                Triple("Hold", if (previewMultiHighlight) (sp.holdMh.bitmap ?: sp.hold.bitmap) else sp.hold.bitmap, true)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                stripItems.forEach { (label, bmp, isHold) ->
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF0E1320))
                            .padding(horizontal = 6.dp, vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(34.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = label,
                                    contentScale = ContentScale.Fit,
                                    modifier = if (isHold) {
                                        Modifier.height(32.dp)
                                    } else {
                                        Modifier.fillMaxWidth().height(26.dp)
                                    }
                                )
                            } else {
                                Text("缺失", fontSize = 10.sp, color = Color.White.copy(alpha = 0.45f))
                            }
                        }
                        Text(
                            text = label,
                            fontSize = 10.sp,
                            color = Color.White.copy(alpha = 0.78f)
                        )
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawRealSizeSingleNote(
    x: Float,
    y: Float,
    realBaseNoteW: Float,
    clickRefRawW: Float,
    kind: PreviewNoteKind,
    multi: Boolean,
    sp: LoadedActiveSkinSprites
) {
    val slot = when (kind) {
        PreviewNoteKind.TAP -> if (multi && sp.clickMh.bitmap != null) sp.clickMh else sp.click
        PreviewNoteKind.DRAG -> if (multi && sp.dragMh.bitmap != null) sp.dragMh else sp.drag
        PreviewNoteKind.FLICK -> if (multi && sp.flickMh.bitmap != null) sp.flickMh else sp.flick
        PreviewNoteKind.HOLD -> if (multi && sp.holdMh.bitmap != null) sp.holdMh else sp.hold
    }
    val bmp = slot.bitmap ?: return
    if (bmp.width <= 0 || bmp.height <= 0 || slot.rawWidth <= 0) return
    // Exact original un-downsampled pixel width ratio (immune to inSampleSize differences!)
    val drawW = realBaseNoteW * (slot.rawWidth.toFloat() / clickRefRawW)
    val drawH = drawW * (bmp.height.toFloat() / bmp.width.toFloat())
    drawImage(
        image = bmp,
        dstOffset = IntOffset((x - drawW / 2f).roundToInt(), (y - drawH / 2f).roundToInt()),
        dstSize = IntSize(drawW.roundToInt().coerceAtLeast(1), drawH.roundToInt().coerceAtLeast(1)),
        filterQuality = FilterQuality.High
    )
}

private fun DrawScope.drawRealSizeHoldNote(
    x: Float,
    topY: Float,
    bottomY: Float,
    clippedAtHead: Boolean,
    realBaseNoteW: Float,
    clickRefRawW: Float,
    multi: Boolean,
    sp: LoadedActiveSkinSprites
) {
    val slot = if (multi && sp.holdMh.bitmap != null) sp.holdMh else sp.hold
    val bmp = slot.bitmap ?: return
    if (bmp.width <= 0 || bmp.height <= 0 || slot.rawWidth <= 0) return

    val totalH = (bottomY - topY).coerceAtLeast(1f)
    // Always use original un-downsampled rawWidth / clickRefRawW so Hold NEVER shrinks relative to Tap!
    val drawW = realBaseNoteW * (slot.rawWidth.toFloat() / clickRefRawW)
    val leftX = (x - drawW / 2f).roundToInt()
    val dstW = drawW.roundToInt().coerceAtLeast(1)

    // Authentic 3-slice Hold rendering (Hold_End top cap + Hold body + Hold_Head bottom cap)
    // Exact Unity Sprite rects for Phigros Hold2 (50/1900/50 -> 12/475/13) and Hold2HL (50/1852/98 -> 12/464/24)
    val tailSrc = (if (sp.isGameDefault) 12 else if (multi) sp.holdTailMhPx else sp.holdTailPx).coerceIn(0, bmp.height / 3)
    val headSrc = (if (sp.isGameDefault) (if (multi) 24 else 13) else if (multi) sp.holdHeadMhPx else sp.holdHeadPx).coerceIn(0, bmp.height / 3)
    val bodySrcH = (bmp.height - tailSrc - headSrc).coerceAtLeast(1)
    val scale = drawW / bmp.width.toFloat()
    val tailDstH = (tailSrc * scale).roundToInt().coerceAtMost((totalH * 0.35f).roundToInt())
    // When being held on the judgment line, Phigros clips the head at the line (body gets eaten cleanly)
    val headDstH = if (clippedAtHead) 0 else (headSrc * scale).roundToInt().coerceAtMost((totalH * 0.35f).roundToInt())
    val bodyDstH = (totalH.roundToInt() - headDstH - tailDstH).coerceAtLeast(0)

    if (tailSrc > 0 && tailDstH > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(0, 0),
            srcSize = IntSize(bmp.width, tailSrc),
            dstOffset = IntOffset(leftX, topY.roundToInt()),
            dstSize = IntSize(dstW, tailDstH),
            filterQuality = FilterQuality.High
        )
    }
    if (bodyDstH > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(0, tailSrc),
            srcSize = IntSize(bmp.width, bodySrcH),
            dstOffset = IntOffset(leftX, topY.roundToInt() + tailDstH),
            dstSize = IntSize(dstW, bodyDstH),
            filterQuality = FilterQuality.High
        )
    }
    if (headSrc > 0 && headDstH > 0) {
        drawImage(
            image = bmp,
            srcOffset = IntOffset(0, bmp.height - headSrc),
            srcSize = IntSize(bmp.width, headSrc),
            dstOffset = IntOffset(leftX, bottomY.roundToInt() - headDstH),
            dstSize = IntSize(dstW, headDstH),
            filterQuality = FilterQuality.High
        )
    }
}

private fun DrawScope.drawHitEffect(
    x: Float,
    y: Float,
    progress: Float, // 0..1
    realBaseNoteW: Float,
    sp: LoadedActiveSkinSprites
) {
    val fxBmp = sp.hitFx
    if (fxBmp != null && fxBmp.width > 0 && fxBmp.height > 0) {
        val cols = sp.fxCols.coerceAtLeast(1)
        val rows = sp.fxRows.coerceAtLeast(1)
        val totalFrames = cols * rows
        val frame = (progress * totalFrames).toInt().coerceIn(0, totalFrames - 1)
        val col = frame % cols
        val row = frame / cols
        // Exact floating-point grid coordinates prevent integer-division drift & row-wrap shaking
        // on non-divisible downsampled sheets (e.g. 3000/4 = 750px across 8x8 -> 93.75px/cell).
        val cellWf = fxBmp.width.toFloat() / cols
        val cellHf = fxBmp.height.toFloat() / rows
        val srcX = (col * cellWf).roundToInt().coerceIn(0, fxBmp.width - 1)
        val srcY = (row * cellHf).roundToInt().coerceIn(0, fxBmp.height - 1)
        val srcW = cellWf.roundToInt().coerceIn(1, fxBmp.width - srcX)
        val srcH = cellHf.roundToInt().coerceIn(1, fxBmp.height - srcY)
        // Exact Phigros/Phira HitFX physical size (~1.42x real note width * hitFxScale)
        val drawSize = (realBaseNoteW * 1.42f * sp.hitFxScale).roundToInt().coerceAtLeast(1)
        drawImage(
            image = fxBmp,
            srcOffset = IntOffset(srcX, srcY),
            srcSize = IntSize(srcW, srcH),
            dstOffset = IntOffset((x - drawSize / 2f).roundToInt(), (y - drawSize / 2f).roundToInt()),
            dstSize = IntSize(drawSize, drawSize),
            alpha = (1f - progress * 0.15f).coerceIn(0f, 1f),
            colorFilter = ColorFilter.tint(sp.fxTint),
            filterQuality = FilterQuality.High
        )
        // Phigros NewHitFx 4 small AP golden square particles bursting outward
        val pAlpha = (1f - progress).coerceIn(0f, 1f) * 0.85f
        val radius = realBaseNoteW * (0.14f + (1f - (1f - progress) * (1f - progress)) * 0.68f)
        val pSize = realBaseNoteW * 0.055f * (1f - progress * 0.55f)
        for (i in 0 until 4) {
            val angle = (i * (PI / 2.0) + 0.52).toFloat()
            val px = x + cos(angle) * radius
            val py = y + sin(angle) * radius
            drawRect(
                color = sp.fxTint.copy(alpha = pAlpha),
                topLeft = Offset(px - pSize / 2f, py - pSize / 2f),
                size = Size(pSize, pSize)
            )
        }
        return
    }
}
