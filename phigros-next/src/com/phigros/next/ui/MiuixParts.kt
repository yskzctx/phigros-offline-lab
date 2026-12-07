package com.phigros.next.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageInfo
import android.os.Build
import android.system.Os
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.io.BufferedReader
import java.io.InputStreamReader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

data class TargetPackageState(
    val installed: Boolean,
    val versionName: String,
    val versionCode: Long,
    val matched: Boolean
)

data class DeviceFingerprintInfo(
    val managerVersion: String,
    val kernelVersion: String,
    val deviceModel: String,
    val fingerprint: String,
    val abiSummary: String
)

data class NavTabSpec(val title: String, val icon: ImageVector)

object SystemDiagnostics {
    fun inspectTarget(context: Context, pkg: String, expectedCode: Long): TargetPackageState {
        return try {
            val info: PackageInfo = context.packageManager.getPackageInfo(pkg, 0)
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            val name = info.versionName ?: "?"
            TargetPackageState(
                installed = true,
                versionName = name,
                versionCode = code,
                matched = code == expectedCode
            )
        } catch (_: Throwable) {
            TargetPackageState(installed = false, versionName = "", versionCode = -1L, matched = false)
        }
    }

    fun collectDeviceInfo(moduleVersion: String): DeviceFingerprintInfo {
        val kernel = try {
            Os.uname().release ?: System.getProperty("os.version") ?: "unknown"
        } catch (_: Throwable) {
            System.getProperty("os.version") ?: "unknown"
        }
        val brand = Build.BRAND?.replaceFirstChar { it.uppercase() } ?: ""
        val model = Build.MODEL ?: "Android"
        val deviceText = if (model.startsWith(brand, ignoreCase = true)) model else "$brand $model".trim()
        val abis = Build.SUPPORTED_ABIS?.joinToString(", ") ?: "arm64-v8a"
        return DeviceFingerprintInfo(
            managerVersion = moduleVersion,
            kernelVersion = kernel,
            deviceModel = "$deviceText (Android ${Build.VERSION.RELEASE} / API ${Build.VERSION.SDK_INT})",
            fingerprint = Build.FINGERPRINT ?: "unknown",
            abiSummary = abis
        )
    }

    fun readRecentLogs(tagFilter: String): String {
        return try {
            val proc = ProcessBuilder("logcat", "-d", "-v", "time", "-t", "120", "-s", "$tagFilter:V", "LSPosed-Bridge:I")
                .redirectErrorStream(true)
                .start()
            val sb = StringBuilder()
            BufferedReader(InputStreamReader(proc.inputStream)).use { br ->
                var line: String?
                var count = 0
                while (br.readLine().also { line = it } != null) {
                    val l = line ?: continue
                    if (l.contains(tagFilter, ignoreCase = true) || l.contains("phigros", ignoreCase = true) || l.contains("phira", ignoreCase = true)) {
                        sb.append(l).append('\n')
                        count++
                    }
                }
                if (count == 0) {
                    sb.append("暂无 $tagFilter 近期日志。\n提示：如开启了“详细调试日志”，请先启动一次目标游戏后再刷新。")
                }
            }
            proc.waitFor()
            sb.toString().trimEnd()
        } catch (t: Throwable) {
            "无法在当前权限下读取系统 logcat：${t.message ?: t.javaClass.simpleName}\n可在电脑端执行 adb logcat -s $tagFilter 查看完整日志。"
        }
    }

    fun copyText(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }

    fun launchTarget(context: Context, pkg: String, displayName: String) {
        val intent = context.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            Toast.makeText(context, "未安装 $displayName ($pkg)", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            context.startActivity(intent)
        } catch (t: Throwable) {
            Toast.makeText(context, "启动失败：${t.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun rememberBlurBackdropCompat(): HazeState {
    return rememberHazeState()
}

fun Modifier.captureBlurBackdrop(backdrop: HazeState): Modifier {
    return this.hazeSource(backdrop)
}

@Composable
fun BlurredBarSurface(
    backdrop: HazeState,
    modifier: Modifier = Modifier,
    shape: Shape = RectangleShape,
    enabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val bg = MiuixTheme.colorScheme.surface
    val blurModifier = if (enabled) {
        modifier
            .clip(shape)
            .hazeEffect(
                state = backdrop,
                style = HazeStyle(
                    backgroundColor = bg,
                    tint = HazeTint(bg.copy(alpha = 0.72f)),
                    blurRadius = 25.dp
                )
            )
    } else {
        modifier
    }
    Box(modifier = blurModifier) {
        content()
    }
}

/**
 * KernelSU / HyperOS Liquid Glass floating capsule navigation bar:
 *  - Live Haze frosted refraction backdrop + dual-peak Fresnel glass rim border + inner top sheen
 *  - Finger-draggable liquid-glass lens pill: press & slide horizontally across tabs with haptic ticks,
 *    lens magnification (1.08x) + glossy specular border while dragging, and spring snap on release
 *  - Smooth continuous synchronization with HorizontalPager scroll offset
 */
@Composable
fun FloatingCapsuleBottomBar(
    tabs: List<NavTabSpec>,
    selectedIndex: Int,
    pagerPosition: Float,
    backdrop: HazeState,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = isSystemInDarkTheme()
    val haptic = LocalHapticFeedback.current
    val capsuleBase = if (dark) Color(0xFF1A1D24) else Color(0xFFFDFEFF)

    // Dual-peak Fresnel liquid-glass rim highlight (bright top-left & soft cool bottom-right)
    val outerRimBrush = remember(dark) {
        if (dark) {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.42f),
                    Color.White.copy(alpha = 0.08f),
                    Color(0xFF9AC8FF).copy(alpha = 0.24f)
                )
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.96f),
                    Color.White.copy(alpha = 0.36f),
                    Color(0xFF90B8FF).copy(alpha = 0.35f)
                )
            )
        }
    }
    val innerTopSheen = remember(dark) {
        Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = if (dark) 0.14f else 0.52f),
                Color.Transparent,
                Color.Black.copy(alpha = if (dark) 0.16f else 0.04f)
            )
        )
    }

    var dragging by remember { mutableStateOf(false) }
    var dragPos by remember { mutableFloatStateOf(selectedIndex.toFloat()) }
    var lastHapticIdx by remember { mutableIntStateOf(selectedIndex) }

    val targetPos = if (dragging) dragPos else pagerPosition
    val animatedPos by animateFloatAsState(
        targetValue = targetPos,
        animationSpec = if (dragging) {
            spring(dampingRatio = 0.88f, stiffness = 900f)
        } else {
            spring(dampingRatio = 0.78f, stiffness = 420f)
        },
        label = "liquidPillPos"
    )
    val pillScaleX by animateFloatAsState(
        targetValue = if (dragging) 1.09f else 1.0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "liquidPillScaleX"
    )
    val pillScaleY by animateFloatAsState(
        targetValue = if (dragging) 1.12f else 1.0f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "liquidPillScaleY"
    )
    val barScale by animateFloatAsState(
        targetValue = if (dragging) 1.02f else 1.0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f),
        label = "liquidBarScale"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        val barShape = CircleShape
        val frostedModifier = Modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(66.dp)
            .graphicsLayer {
                scaleX = barScale
                scaleY = barScale
            }
            .shadow(
                elevation = if (dark) 16.dp else 18.dp,
                shape = barShape,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.55f else 0.16f)
            )
            .clip(barShape)
            .hazeEffect(
                state = backdrop,
                style = HazeStyle(
                    backgroundColor = capsuleBase,
                    tint = HazeTint(capsuleBase.copy(alpha = if (dark) 0.48f else 0.54f)),
                    blurRadius = 30.dp
                )
            )
            .background(innerTopSheen)
            .border(width = 1.dp, brush = outerRimBrush, shape = barShape)

        BoxWithConstraints(
            modifier = frostedModifier
                .padding(5.dp)
                .pointerInput(tabs.size) {
                    val count = tabs.size.coerceAtLeast(1)
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val cell = w / count
                            dragging = true
                            dragPos = ((offset.x / cell) - 0.5f).coerceIn(0f, (count - 1).toFloat())
                            lastHapticIdx = dragPos.roundToInt().coerceIn(0, count - 1)
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            val cell = w / count
                            dragPos = (dragPos + dragAmount / cell).coerceIn(0f, (count - 1).toFloat())
                            val idx = dragPos.roundToInt().coerceIn(0, count - 1)
                            if (idx != lastHapticIdx) {
                                lastHapticIdx = idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(idx)
                            }
                        },
                        onDragEnd = {
                            val idx = dragPos.roundToInt().coerceIn(0, count - 1)
                            dragging = false
                            onSelect(idx)
                        },
                        onDragCancel = {
                            dragging = false
                        }
                    )
                }
        ) {
            val count = tabs.size.coerceAtLeast(1)
            val tabWidthPx = constraints.maxWidth.toFloat() / count
            val clampedPos = animatedPos.coerceIn(0f, (count - 1).toFloat())

            val pillFillBrush = if (dark) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dragging) 0.34f else 0.24f),
                        Color.White.copy(alpha = if (dragging) 0.16f else 0.11f)
                    )
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = if (dragging) 0.94f else 0.80f),
                        Color(0xFFEAF1FF).copy(alpha = if (dragging) 0.72f else 0.45f)
                    )
                )
            }
            val pillRimBrush = Brush.linearGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (dark) 0.58f else 0.98f),
                    Color.White.copy(alpha = if (dark) 0.12f else 0.25f),
                    Color(0xFF9AC8FF).copy(alpha = if (dragging) 0.60f else 0.30f)
                )
            )

            // Liquid-glass magnifying pill indicator
            Box(
                modifier = Modifier
                    .offset { IntOffset((clampedPos * tabWidthPx).roundToInt(), 0) }
                    .width(maxWidth / count)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = pillScaleX
                        scaleY = pillScaleY
                    }
                    .shadow(
                        elevation = if (dragging) 8.dp else 3.dp,
                        shape = CircleShape,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.35f else 0.10f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.35f else 0.10f)
                    )
                    .clip(CircleShape)
                    .background(pillFillBrush)
                    .border(width = if (dragging) 1.2.dp else 0.8.dp, brush = pillRimBrush, shape = CircleShape)
            )

            Row(modifier = Modifier.fillMaxSize()) {
                tabs.forEachIndexed { index, tab ->
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    val scale by animateFloatAsState(
                        targetValue = if (pressed) 0.90f else 1f,
                        animationSpec = spring(dampingRatio = 0.65f, stiffness = 550f),
                        label = "tabScale"
                    )
                    val activeIdx = if (dragging) clampedPos.roundToInt() else selectedIndex
                    val isSelected = activeIdx == index
                    val tint by animateColorAsState(
                        targetValue = if (isSelected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        animationSpec = spring(stiffness = 450f),
                        label = "tabTint"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                            }
                            .clickable(
                                interactionSource = interaction,
                                indication = null,
                                onClick = { onSelect(index) }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = tab.title,
                            tint = tint,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = tab.title,
                            fontSize = 11.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}

/**
 * KernelSU v3.3.1-style pastel status hero card with MIUIX PressFeedbackType.Sink spring press
 * and animated state color transitions.
 */
@Composable
fun StatusHeroCard(
    active: Boolean,
    safeMode: Boolean,
    title: String,
    subtitle: String,
    footerBadge: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    val dark = isSystemInDarkTheme()
    val targetBg = when {
        safeMode -> if (dark) Color(0xFF332914) else Color(0xFFFFF3DC)
        active -> if (dark) Color(0xFF163224) else Color(0xFFE3FAEC)
        else -> if (dark) Color(0xFF342222) else Color(0xFFFFEBEB)
    }
    val targetAccent = when {
        safeMode -> if (dark) Color(0xFFF5B742) else Color(0xFFD48806)
        active -> if (dark) Color(0xFF3AD178) else Color(0xFF28C76F)
        else -> if (dark) Color(0xFFFF6B6B) else Color(0xFFE04848)
    }
    val containerColor by animateColorAsState(targetBg, animationSpec = spring(stiffness = 300f), label = "heroBg")
    val accentColor by animateColorAsState(targetAccent, animationSpec = spring(stiffness = 300f), label = "heroAccent")
    val titleColor = if (dark) Color(0xFFF3F6F4) else Color(0xFF141816)
    val subColor = if (dark) Color(0xFFB7C4BC) else Color(0xFF3F4A43)

    val cardColors = CardDefaults.defaultColors(
        color = containerColor,
        contentColor = titleColor
    )

    Card(
        modifier = modifier.fillMaxWidth(),
        colors = cardColors,
        pressFeedbackType = PressFeedbackType.Sink,
        showIndication = onClick != null,
        onClick = onClick ?: {}
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
        ) {
            Canvas(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 18.dp, y = 22.dp)
                    .size(126.dp)
            ) {
                val strokeW = 10.dp.toPx()
                val radius = size.minDimension / 2f - strokeW / 2f
                val center = Offset(size.width / 2f, size.height / 2f)
                drawCircle(
                    color = accentColor.copy(alpha = if (dark) 0.55f else 0.85f),
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeW)
                )
                if (active && !safeMode) {
                    val p1 = Offset(center.x - radius * 0.42f, center.y + radius * 0.04f)
                    val p2 = Offset(center.x - radius * 0.08f, center.y + radius * 0.36f)
                    val p3 = Offset(center.x + radius * 0.46f, center.y - radius * 0.28f)
                    drawLine(
                        color = accentColor.copy(alpha = if (dark) 0.55f else 0.85f),
                        start = p1,
                        end = p2,
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = accentColor.copy(alpha = if (dark) 0.55f else 0.85f),
                        start = p2,
                        end = p3,
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                } else {
                    drawLine(
                        color = accentColor.copy(alpha = if (dark) 0.55f else 0.85f),
                        start = Offset(center.x, center.y - radius * 0.38f),
                        end = Offset(center.x, center.y + radius * 0.08f),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )
                    drawCircle(
                        color = accentColor.copy(alpha = if (dark) 0.55f else 0.85f),
                        radius = strokeW * 0.55f,
                        center = Offset(center.x, center.y + radius * 0.36f)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text(
                        text = title,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = titleColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = subtitle,
                        fontSize = 14.sp,
                        color = subColor
                    )
                }
                Text(
                    text = footerBadge,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = titleColor
                )
            }
        }
    }
}

@Composable
fun InfoRow(
    icon: ImageVector,
    title: String,
    summary: String,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {
    BasicComponent(
        modifier = modifier,
        title = title,
        summary = summary,
        startAction = {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(end = 14.dp)
                    .size(22.dp)
            )
        },
        onClick = onClick
    )
}

@Composable
fun AdaptiveTwoPaneContent(
    isWide: Boolean,
    leftColumn: @Composable ColumnScope.() -> Unit,
    rightColumn: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier
) {
    if (isWide) {
        Row(
            modifier = modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.Top
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = leftColumn
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = rightColumn
            )
        }
    } else {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            leftColumn()
            rightColumn()
        }
    }
}

/**
 * KernelSU v3.3.1 / MIUIX official animated About page:
 *  - Live softly-drifting pastel aura background (analogous to BgEffectBackground)
 *  - Collapsing SmallTopAppBar whose title fades in smoothly on scroll + frosted blur
 *  - HyperOS overScrollVertical spring bounce + scrollEndHaptic
 *  - Frosted card with ArrowPreference placeholders ready for later customization
 */
data class AboutItemSpec(
    val title: String,
    val summary: String,
    val onClick: () -> Unit
)

@Composable
fun AboutGradientScreen(
    appName: String,
    versionText: String,
    tagline: String,
    accentStart: Color,
    accentEnd: Color,
    orbWarm: Color,
    orbCool: Color,
    onBack: () -> Unit,
    items: List<AboutItemSpec>
) {
    val dark = isSystemInDarkTheme()
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val listState = rememberLazyListState()
    var headerHeightPx by remember { mutableIntStateOf(0) }
    val scrollProgress by remember {
        derivedStateOf {
            if (headerHeightPx <= 0) 0f
            else if (listState.firstVisibleItemIndex > 0) 1f
            else (listState.firstVisibleItemScrollOffset.toFloat() / headerHeightPx).coerceIn(0f, 1f)
        }
    }
    val backdrop = rememberBlurBackdropCompat()

    // Gentle living ambient gradient drift (KernelSU BgEffectBackground style)
    val infinite = rememberInfiniteTransition(label = "aboutAura")
    val phase by infinite.animateFloat(
        initialValue = 0f,
        targetValue = (2.0 * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "auraPhase"
    )

    val baseColor = if (dark) Color(0xFF171620) else Color(0xFFF9F4FA)
    val cardColor = if (dark) Color(0xC823252E) else Color(0xE8FFFFFF)
    val titleColor = if (dark) Color(0xFFF2D6E6) else accentStart

    Scaffold(
        topBar = {
            BlurredBarSurface(backdrop = backdrop, enabled = scrollProgress > 0.6f) {
                SmallTopAppBar(
                    title = appName,
                    scrollBehavior = scrollBehavior,
                    color = Color.Transparent,
                    titleColor = MiuixTheme.colorScheme.onSurface.copy(
                        alpha = ((scrollProgress - 0.35f) / 0.65f).coerceIn(0f, 1f)
                    ),
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                                tint = MiuixTheme.colorScheme.onBackground
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .captureBlurBackdrop(backdrop)
                .background(baseColor)
        ) {
            // Live animated dual-orb aurora mesh
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val c1 = Offset(
                    x = w * (0.25f + 0.14f * cos(phase)),
                    y = h * (0.24f + 0.10f * sin(phase))
                )
                val c2 = Offset(
                    x = w * (0.78f + 0.14f * sin(phase * 0.85f)),
                    y = h * (0.72f + 0.12f * cos(phase * 0.85f))
                )
                val r = maxOf(w, h) * 0.78f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orbWarm.copy(alpha = if (dark) 0.42f else 0.72f), Color.Transparent),
                        center = c1,
                        radius = r
                    ),
                    radius = r,
                    center = c1
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(orbCool.copy(alpha = if (dark) 0.42f else 0.78f), Color.Transparent),
                        center = c2,
                        radius = r
                    ),
                    radius = r,
                    center = c2
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .scrollEndHaptic()
                    .overScrollVertical()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                contentPadding = PaddingValues(
                    start = 20.dp,
                    end = 20.dp,
                    top = innerPadding.calculateTopPadding() + 28.dp,
                    bottom = innerPadding.calculateBottomPadding() + 48.dp
                ),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                item {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .onSizeChanged { headerHeightPx = it.height },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Brush.linearGradient(listOf(accentStart, accentEnd))),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.size(64.dp)) {
                                val gap = size.width * 0.08f
                                val box = (size.width - gap) / 2f
                                val cr = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.88f),
                                    topLeft = Offset(box + gap, 0f),
                                    size = Size(box, box),
                                    cornerRadius = cr
                                )
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.88f),
                                    topLeft = Offset(0f, box + gap),
                                    size = Size(box, box),
                                    cornerRadius = cr
                                )
                                drawRoundRect(
                                    color = Color.White.copy(alpha = 0.28f),
                                    topLeft = Offset(0f, 0f),
                                    size = Size(box, box),
                                    cornerRadius = cr,
                                    style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round)
                                )
                            }
                        }

                        Spacer(Modifier.height(22.dp))

                        Text(
                            text = appName,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold,
                            color = titleColor
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = versionText,
                            fontSize = 15.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = tagline,
                            fontSize = 13.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.85f)
                        )
                        Spacer(Modifier.height(42.dp))
                    }
                }

                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .widthIn(max = 520.dp),
                        colors = CardDefaults.defaultColors(
                            color = cardColor,
                            contentColor = MiuixTheme.colorScheme.onSurface
                        )
                    ) {
                        items.forEach { item ->
                            SuperArrow(
                                title = item.title,
                                summary = item.summary,
                                onClick = item.onClick
                            )
                        }
                    }
                }
            }
        }
    }
}
