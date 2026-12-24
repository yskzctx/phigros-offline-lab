package com.phigros.next.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.PredictiveBackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import androidx.navigation3.ui.NavDisplayTransitionEffects
import com.phigros.next.Catalog
import com.phigros.next.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.NavigationRail
import top.yukonga.miuix.kmp.basic.NavigationRailDisplayMode
import top.yukonga.miuix.kmp.basic.NavigationRailItem
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TopAppBar
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.GridView
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Messages
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Notes
import top.yukonga.miuix.kmp.icon.extended.Play
import top.yukonga.miuix.kmp.icon.extended.ScreenMirroring
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.icon.extended.Sidebar
import top.yukonga.miuix.kmp.icon.extended.Tasks
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.Unlock
import top.yukonga.miuix.kmp.icon.extended.VolumeUp
import top.yukonga.miuix.kmp.extra.DialogDefaults
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.extra.SuperRadioButton
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.extra.WindowDialog
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import java.util.Locale

private const val PHIGROS_PKG = "com.PigeonGames.Phigros"
private const val PHIGROS_CODE = 161L

private sealed interface PhigrosRoute {
    data object Main : PhigrosRoute
    data object About : PhigrosRoute
    data object SaveManager : PhigrosRoute
    data object NoteSkins : PhigrosRoute
    data object ChapterManager : PhigrosRoute
    data class ChapterDetail(val chapterId: String) : PhigrosRoute
}

private val PHIGROS_TABS = listOf(
    NavTabSpec("主页", MiuixIcons.GridView),
    NavTabSpec("呼出", MiuixIcons.Tune),
    NavTabSpec("功能", MiuixIcons.Layers),
    NavTabSpec("调试", MiuixIcons.Settings)
)

@Composable
fun PhigrosApp() {
    val context = LocalContext.current
    val config = LocalConfiguration.current
    val appScope = rememberCoroutineScope()
    val backStack = remember { mutableStateListOf<PhigrosRoute>(PhigrosRoute.Main) }

    val uiPrefs = remember { context.getSharedPreferences("phigros_next_ui", Context.MODE_PRIVATE) }
    var disclaimerAccepted by remember { mutableStateOf(uiPrefs.getBoolean("disclaimer_accepted_v1", false)) }
    var showDisclaimerReview by remember { mutableStateOf(false) }
    var showChangelogDialog by remember { mutableStateOf(false) }
    var showBilibiliDialog by remember { mutableStateOf(false) }

    // Shared reactive settings state across Main + Feature sub-pages
    val initial = remember { Store.loadModule(context) }
    var worldReadable by remember { mutableStateOf(initial.worldReadable) }
    var layoutMode by remember { mutableIntStateOf(initial.layoutMode) }
    var menuTrigger by remember { mutableIntStateOf(initial.menuTrigger) }
    var floatingAlpha by remember { mutableFloatStateOf(initial.floatingAlpha.toFloat()) }
    var debugLog by remember { mutableStateOf(initial.debugLog) }
    var safeMode by remember { mutableStateOf(initial.safeMode) }
    var autoLaunchGame by remember { mutableStateOf(initial.autoLaunchGame) }
    var customCfg by remember { mutableStateOf(CustomUnlockConfig.fromStore(initial)) }
    var saveOp by remember { mutableIntStateOf(initial.saveOp) }
    var saveRequestId by remember { mutableStateOf(initial.saveRequestId) }
    var saveTag by remember { mutableStateOf(initial.saveTag ?: "manual") }
    var saveRefreshTick by remember { mutableIntStateOf(0) }
    var targetRksInput by remember { mutableStateOf(String.format(Locale.US, "%.2f", initial.saveTargetRks)) }

    androidx.compose.runtime.DisposableEffect(context) {
        val listener = Store.RemotePrefsListener { ready ->
            val handler = android.os.Handler(android.os.Looper.getMainLooper())
            handler.post {
                val refreshed = Store.loadModule(context)
                worldReadable = ready || refreshed.worldReadable
                layoutMode = refreshed.layoutMode
                menuTrigger = refreshed.menuTrigger
                floatingAlpha = refreshed.floatingAlpha.toFloat()
                debugLog = refreshed.debugLog
                safeMode = refreshed.safeMode
                autoLaunchGame = refreshed.autoLaunchGame
                customCfg = CustomUnlockConfig.fromStore(refreshed)
                saveOp = refreshed.saveOp
                saveRequestId = refreshed.saveRequestId
                saveTag = refreshed.saveTag ?: "manual"
                targetRksInput = String.format(Locale.US, "%.2f", refreshed.saveTargetRks)
            }
        }
        Store.addRemotePrefsListener(listener)
        onDispose { Store.removeRemotePrefsListener(listener) }
    }

    fun persist(mutate: (Store) -> Unit = {}) {
        val s = Store.loadModule(context)
        s.layoutMode = layoutMode
        s.menuTrigger = menuTrigger
        s.floatingAlpha = floatingAlpha.toInt().coerceIn(30, 100)
        s.debugLog = debugLog
        s.safeMode = safeMode
        s.autoLaunchGame = autoLaunchGame
        PhigrosBackendBridge.applyCustomToStore(s, customCfg)
        s.saveOp = saveOp
        s.saveRequestId = saveRequestId
        s.saveTag = saveTag
        mutate(s)
        worldReadable = s.saveModule(context)
        saveOp = s.saveOp
        saveRequestId = s.saveRequestId
        saveTag = s.saveTag ?: "manual"
    }

    // Background warm-up of live APK catalog, real game note textures/sounds & RKS table so sub-pages open instantly
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try { ModuleCacheHub.getOrExtractCatalog(context) } catch (_: Throwable) {}
            try { ModuleCacheHub.getOrExtractGameNotes(context) } catch (_: Throwable) {}
            try { ModuleCacheHub.getOrExtractGameAudio(context) } catch (_: Throwable) {}
            try { ModuleCacheHub.getRksCatalog(context) } catch (_: Throwable) {}
        }
    }

    val isWide = when (layoutMode) {
        1 -> false
        2 -> true
        else -> config.screenWidthDp >= 600
    }

    fun pushRoute(r: PhigrosRoute) {
        if (backStack.lastOrNull() != r) backStack.add(r)
    }
    fun popRoute() {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }

    // Official MIUIX Navigation3 NavDisplay: native HyperOS curved-corner push/pop + predictive-back edge swipe!
    Box(modifier = Modifier.fillMaxSize()) {
        NavDisplay(
            backStack = backStack,
            transitionEffects = NavDisplayTransitionEffects.Default,
            onBack = { popRoute() },
            entryProvider = { route ->
                NavEntry(route) {
                    when (route) {
                        PhigrosRoute.Main -> PhigrosMainShell(
                            isWide = isWide,
                            worldReadable = worldReadable,
                            layoutMode = layoutMode,
                            onLayoutModeChange = { layoutMode = it; persist() },
                            menuTrigger = menuTrigger,
                            onMenuTriggerChange = { menuTrigger = it; persist() },
                            floatingAlpha = floatingAlpha,
                            onFloatingAlphaChange = { floatingAlpha = it },
                            onFloatingAlphaFinished = { persist() },
                            debugLog = debugLog,
                            onDebugLogChange = { debugLog = it; persist() },
                            safeMode = safeMode,
                            onSafeModeChange = { safeMode = it; persist() },
                            autoLaunchGame = autoLaunchGame,
                            onAutoLaunchGameChange = { autoLaunchGame = it; persist() },
                            onOpenAbout = { pushRoute(PhigrosRoute.About) },
                            onOpenSaveManager = { pushRoute(PhigrosRoute.SaveManager) },
                            onOpenNoteSkins = { pushRoute(PhigrosRoute.NoteSkins) },
                            onOpenChapterManager = { pushRoute(PhigrosRoute.ChapterManager) }
                        )
                        PhigrosRoute.About -> AboutGradientScreen(
                            appName = if (Store.EMBEDDED_OFFLINE_MODE) "Phigros 离线版" else "Phigros Next",
                            versionText = if (Store.EMBEDDED_OFFLINE_MODE) "v2.0.6 · 4.2.0 (163)" else "v1.0.6 · 4.1.0/4.2.0",
                            tagline = if (Store.EMBEDDED_OFFLINE_MODE) "独立离线修改版 · MIUIX 液态玻璃架构" else "独立模块控制端 · MIUIX 液态玻璃架构",
                            accentStart = Color(0xFF7B2D78),
                            accentEnd = Color(0xFF4B6AD4),
                            orbWarm = Color(0xFFF6B7D4),
                            orbCool = Color(0xFFB3D5FF),
                            onBack = { popRoute() },
                            items = listOf(
                                AboutItemSpec(
                                    title = "项目开源地址",
                                    summary = "https://github.com/yskzctx/phigros-next（点击跳转）",
                                    onClick = { openExternalUrlOrCopy(context, "https://github.com/yskzctx/phigros-next", "项目仓库地址") }
                                ),
                                AboutItemSpec(
                                    title = "v2.0.6 版本更新说明",
                                    summary = "查看当前版本与历史版本的全部功能与改动",
                                    onClick = { showChangelogDialog = true }
                                ),
                                AboutItemSpec(
                                    title = "作者 QQ",
                                    summary = "1710049463（点击复制 QQ 号）",
                                    onClick = {
                                        SystemDiagnostics.copyText(context, "作者 QQ", "1710049463")
                                        Toast.makeText(context, "已复制 QQ：1710049463", Toast.LENGTH_SHORT).show()
                                    }
                                ),
                                AboutItemSpec(
                                    title = "作者哔哩哔哩",
                                    summary = "UID：3493125223876824（点击打开主页或复制 UID）",
                                    onClick = { showBilibiliDialog = true }
                                ),
                                AboutItemSpec(
                                    title = "免责声明与使用须知",
                                    summary = "查看开源合规边界、风险提示与数据备份建议",
                                    onClick = { showDisclaimerReview = true }
                                )
                            )
                        )
                    PhigrosRoute.SaveManager -> SubFeatureScaffold(
                        title = "存档管理",
                        isWide = isWide,
                        onBack = { popRoute() }
                    ) {
                        PhigrosSaveTab(
                            isWide = isWide,
                            customCfg = customCfg,
                            onCustomCfgChange = { customCfg = it; persist() },
                            saveOp = saveOp,
                            saveRequestId = saveRequestId,
                            saveTag = saveTag,
                            externalRefreshTick = saveRefreshTick,
                            targetRksInput = targetRksInput,
                            onTargetRksInput = { targetRksInput = it },
                            onQueueSave = { op, rks, tag ->
                                if (Store.EMBEDDED_OFFLINE_MODE) {
                                    if (op != Store.SAVE_OP_NONE) {
                                        appScope.launch {
                                            val (ok, msg) = withContext(Dispatchers.IO) {
                                                PhigrosBackendBridge.executeSaveOpInProcess(context, op, rks, tag, customCfg)
                                            }
                                            saveRefreshTick++
                                            if (msg.isNotBlank()) {
                                                Toast.makeText(context, msg, if (ok) Toast.LENGTH_SHORT else Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    }
                                    persist { s ->
                                        s.saveOp = Store.SAVE_OP_NONE
                                        s.saveRequestId = 0L
                                        if (rks != null) s.saveTargetRks = rks
                                        if (tag != null) s.saveTag = tag
                                    }
                                } else {
                                    val reqId = System.currentTimeMillis()
                                    persist { s ->
                                        s.saveOp = op
                                        s.saveRequestId = if (op == Store.SAVE_OP_NONE) 0L else reqId
                                        if (rks != null) s.saveTargetRks = rks
                                        if (tag != null) s.saveTag = tag
                                    }
                                }
                            }
                        )
                    }
                    PhigrosRoute.NoteSkins -> PhigrosNoteSkinsScreen(
                        isWide = isWide,
                        onBack = { popRoute() }
                    )
                    PhigrosRoute.ChapterManager -> PhigrosChaptersScreen(
                        isWide = isWide,
                        onBack = { popRoute() },
                        onOpenChapter = { chId -> pushRoute(PhigrosRoute.ChapterDetail(chId)) }
                    )
                    is PhigrosRoute.ChapterDetail -> PhigrosChapterDetailScreen(
                        chapterId = route.chapterId,
                        isWide = isWide,
                        onBack = { popRoute() }
                    )
                }
            }
        }
    )

        val dialogMaxH = (config.screenHeightDp.dp - 220.dp).coerceIn(130.dp, 420.dp)
        val dialogInsideMargin = if (config.screenHeightDp < 560) DpSize(20.dp, 16.dp) else DialogDefaults.insideMargin

        // First-launch / Review Disclaimer Modal
        WindowDialog(
            show = !disclaimerAccepted || showDisclaimerReview,
            title = "免责声明与使用须知",
            summary = if (!disclaimerAccepted) "首次使用请阅读并同意以下条款" else "Phigros Next 合规边界与风险提示",
            insideMargin = dialogInsideMargin,
            onDismissRequest = { if (disclaimerAccepted) showDisclaimerReview = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = dialogMaxH),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "1. 仅限学习与技术研究：本项目（Phigros Next）是一款面向 Android / LSPosed 与 Native Hook 技术研究的开源实验工具，与 PigeonGames（鸽游）及《Phigros》官方没有任何关联，未包含也不提供任何游戏本体版权资源。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "2. 禁止破坏公平与线上交互：请勿利用本模块的自动打击、判定护航或数据修改功能干扰官方线上排行榜、联机排行或进行恶意炫耀；请仅在离线单机与自制谱面研究环境中使用。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "3. 风险与数据备份提示：注入与修改客户端运行时状态（如自制章节、极限高物量自制谱、本地存档导入导出）存在闪退、兼容性异常或存档损坏风险，请务必在修改前通过「存档管理」做好完整备份。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "4. 责任自担：您继续使用本软件即视为已充分理解上述风险与开源许可边界；因违规使用或未按规范备份导致的账号、存档及设备异常由使用者自行承担。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                if (!disclaimerAccepted) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            text = "不同意并退出",
                            modifier = Modifier.weight(1f),
                            onClick = { (context as? Activity)?.finishAffinity() }
                        )
                        TextButton(
                            text = "我已阅读并同意",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                uiPrefs.edit().putBoolean("disclaimer_accepted_v1", true).apply()
                                disclaimerAccepted = true
                            }
                        )
                    }
                } else {
                    TextButton(
                        text = "关闭",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showDisclaimerReview = false }
                    )
                }
            }
        }

        // Release Notes Dialog
        WindowDialog(
            show = showChangelogDialog,
            title = "Phigros 离线版 版本更新说明",
            summary = "当前版本：离线版 v2.0.6 (Build 165) · Phigros 4.2.0 (Build 163)",
            insideMargin = dialogInsideMargin,
            onDismissRequest = { showChangelogDialog = false }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = dialogMaxH),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "v2.0.6",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 自动游玩改为真实触摸代打：引擎只决定手指何时落下，Perfect/Good/Bad 的判定、命中特效、长条拖尾、命中音效与 Early/Late 计数全部由游戏按真实时钟自己算出来，不再改写关卡时钟、不再强制改判。\n• 修复全 AP 也会出现 Bad：以前 Bad 是引擎直接调用 bad_original() 造出来的，与是否按早无关；现在只有真的在 Good 窗口之外按下才会判成 Bad。\n• 修复判定与特效不一致：命中粒子与长条拖尾的颜色由游戏自身产生，不会再出现「分数不是 AP、画面却是 AP」的矛盾。\n• 自定义判定规则改为「按早/按晚落到对应判定带」：16 条区段与特定音符规则照旧，改规则即时生效。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v2.0.5",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 内置 Phigros 4.2.0 (Build 163)：重新推导玩法钩子与皮肤/自制章节引擎的全部偏移（字段布局经核验与 4.1.0 一致）。\n• 曲库适配 4.2.0：新增 Rizline 精选集章节与 Written Lines / Pierrot Fixer / Never Say Goodbye 三首新曲（共 10 张新谱），全量曲库更新至 1082 张谱面。\n• 收藏品库适配 4.2.0：全解锁/全 AP 模板补齐新曲绘解锁；经核验 4.2.0 未新增收藏品/头像/章节解锁旗标，原有 320 收藏品、109 头像保持不变。\n• 对齐版本信息：About、设备诊断与游戏内状态栏显示离线版 v2.0.5 (Build 164)，并单独标注目标游戏 Phigros 4.2.0 (Build 163)。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v1.0.4 / 离线版 v2.0.4",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 迁移至现代 libxposed API 101（模块版）：改用 io.github.libxposed:api:101.0.1 与 service:101.0.0，补齐 META-INF/xposed/* 配置并通过 RemotePreferences 同步设置，消除 Vector / LSPosed 旧版 API 弃用提示。\n• 重写渐进式分数保底护航：在目标分上方 min(30%×剩余分, 200000) 缓冲带内按二次曲线软救，高于缓冲带零干预、软救中 Good 保持 Good、仅在理论上限跌破保底时才 100% 硬救，避免低保底分被误触发成 FC 保护。\n• 游戏内分数保底滑块范围扩展至 0~1000000（步长 5000），并对齐 About、设备诊断与游戏内状态栏版本显示。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v1.0.3 / 离线版 v2.0.3",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 对齐版本信息：About、设备诊断和游戏内状态栏分别显示模块版 v1.0.3 (Build 4) 与离线版 v2.0.3，并单独标注目标游戏 Phigros 4.1.0 (Build 161)。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v1.0.2 / 离线版 v2.0.2",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 修复判定规则「保存后消失」：在游戏内浮窗添加的自定义判定规则，之前只写进了游戏进程的私有配置，重新读取时没有同步回来，导致规则看不见（但实际仍然生效），并且再添加一条保存会覆盖掉原有的规则。现在判定规则与其它游戏内设置一样会被正确读取与合并。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 修复自制谱音频偶发闪退：章节数据重置时已释放的音频缓冲没有清空指针，后续再次写入同一首歌会重复释放同一块内存。现在释放后立即置空。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 修复游戏内偶发卡死：游戏主线程与后台同步线程共用一把锁，而主线程在持锁状态下创建 Unity 纹理与精灵（耗时操作），会被后台线程阻塞。现在改为「锁内只读取数据、锁外创建 Unity 对象」，主线程不再等待后台锁。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 降低内存峰值：预解码音频改为由原生层直接读取 .pnxp 文件，不再让整份文件（单曲约 22 MB）在 Java 堆上同时存在两份副本；同时开启 largeHeap，放宽 256 MB 堆上限。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v1.0.1 / 离线版 v2.0.1",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 自制谱进入不再卡顿：音频在「保存并应用到游戏」时预先解码并缓存，进游戏直接读取，不再在游戏主线程上解码。代价是占用空间增大约 6 倍（每首约 20–50 MB）。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 自定义章节与自制谱加载更稳定：修复启动时因同步晚于游戏初始化而导致自制章节偶尔不显示的问题。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 同步更可靠：应用包解压改为先写临时目录、校验完整后再替换，同步失败不再破坏已有数据，并会自动重试。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 「保存并应用到游戏」更快：谱面转换结果按源文件缓存，源文件未变时不再重复转换；完成后弹窗明确提示保存完成或失败。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 修复横屏或模拟器上免责声明等弹窗的按钮被裁切、无法点击的问题；封面内存占用降至原来的四分之一。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "v1.0.0 / 离线版 v2.0.0",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurface
                    )
                    Text(
                        "• 双端协同菜单：内置 Native + Xposed / Zygisk 呼出浮窗（通知栏触发、侧边条、双击状态栏等），支持透明度与横竖屏布局记忆。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 游玩增强与判定系统：自动游玩（AP/FC/指定准度模拟）、实时结算加速/延迟偏移、严格自定义判定窗口、Good/Bad/Miss 护航防断连与全曲/全收集解锁。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 自定义 Note 皮肤包（Phira Respack）：支持导入并可视化预览音符贴图、多套打击特效着色、Hold 伸缩分段参数与 FC/AP 判定线着色配置。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 自制章节与多难度 Phira 自制谱：支持新建/隐藏/重排自制与内置章节、导入 Phira (.pez/.zip/.json) 谱面与曲绘、管理单曲多难度（EZ/HD/IN/AT）及独立换谱；采用流式 RPE 解析与按需读取，快速加载高物量谱面。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Text(
                        "• 全功能存档管理与 MIUIX 界面：支持游戏内存档直读直写、JSON/加密存档导入导出、安全模式兜底与手机/平板自适应 MIUIX 液态玻璃体验。",
                        fontSize = 13.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
                TextButton(
                    text = "知道了",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { showChangelogDialog = false }
                )
            }
        }

        // Bilibili Profile Dialog
        WindowDialog(
            show = showBilibiliDialog,
            title = "作者哔哩哔哩",
            summary = "UID：3493125223876824\n主页：https://space.bilibili.com/3493125223876824",
            onDismissRequest = { showBilibiliDialog = false }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(
                    text = "复制 UID",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        SystemDiagnostics.copyText(context, "B站 UID", "3493125223876824")
                        Toast.makeText(context, "已复制 UID：3493125223876824", Toast.LENGTH_SHORT).show()
                        showBilibiliDialog = false
                    }
                )
                TextButton(
                    text = "打开主页",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        showBilibiliDialog = false
                        openExternalUrlOrCopy(context, "https://space.bilibili.com/3493125223876824", "B站个人主页")
                    }
                )
            }
        }
    }
}

private fun openExternalUrlOrCopy(context: Context, url: String, label: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        SystemDiagnostics.copyText(context, label, url)
        Toast.makeText(context, "未找到可用浏览器，已复制$label：$url", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun PhigrosMainShell(
    isWide: Boolean,
    worldReadable: Boolean,
    layoutMode: Int,
    onLayoutModeChange: (Int) -> Unit,
    menuTrigger: Int,
    onMenuTriggerChange: (Int) -> Unit,
    floatingAlpha: Float,
    onFloatingAlphaChange: (Float) -> Unit,
    onFloatingAlphaFinished: () -> Unit,
    debugLog: Boolean,
    onDebugLogChange: (Boolean) -> Unit,
    safeMode: Boolean,
    onSafeModeChange: (Boolean) -> Unit,
    autoLaunchGame: Boolean,
    onAutoLaunchGameChange: (Boolean) -> Unit,
    onOpenAbout: () -> Unit,
    onOpenSaveManager: () -> Unit,
    onOpenNoteSkins: () -> Unit,
    onOpenChapterManager: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val targetPkg = if (Store.EMBEDDED_OFFLINE_MODE) context.packageName else PHIGROS_PKG
    val targetState = remember { SystemDiagnostics.inspectTarget(context, targetPkg, PHIGROS_CODE) }
    val deviceInfo = remember { SystemDiagnostics.collectDeviceInfo(if (Store.EMBEDDED_OFFLINE_MODE) "v2.0.6 (Build 165; Phigros 4.2.0 · 163)" else "v1.0.6 (Build 7; Phigros 4.1.0/4.2.0)") }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { PHIGROS_TABS.size })
    val pagerSpring = remember { spring<Float>(dampingRatio = 0.86f, stiffness = 360f) }

    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    PredictiveBackHandler(enabled = pagerState.currentPage != 0) { backEvents ->
        try {
            backEvents.collect { event ->
                predictiveBackProgress = event.progress.coerceIn(0f, 1f)
            }
            predictiveBackProgress = 0f
            pagerState.animateScrollToPage(0, animationSpec = pagerSpring)
        } catch (_: CancellationException) {
            predictiveBackProgress = 0f
        }
    }

    fun animateToTab(index: Int) {
        scope.launch {
            pagerState.animateScrollToPage(index, animationSpec = pagerSpring)
        }
    }

    val backdrop = rememberBlurBackdropCompat()
    val currentTitle = if (pagerState.currentPage == 0) "Phigros Next" else PHIGROS_TABS[pagerState.currentPage].title

    val pagerBody: @Composable (PaddingValues, Modifier, Boolean) -> Unit = { innerPadding, extraMod, wide ->
        HorizontalPager(
            state = pagerState,
            beyondViewportPageCount = 3,
            modifier = extraMod
                .fillMaxSize()
                .graphicsLayer {
                    val p = predictiveBackProgress
                    if (p > 0f) {
                        val s = 1f - p * 0.06f
                        scaleX = s
                        scaleY = s
                        translationX = p * size.width * 0.08f
                    }
                }
                .captureBlurBackdrop(backdrop),
            flingBehavior = PagerDefaults.flingBehavior(
                state = pagerState,
                snapAnimationSpec = pagerSpring
            ),
            pageNestedScrollConnection = PagerDefaults.pageNestedScrollConnection(
                state = pagerState,
                orientation = Orientation.Horizontal
            )
        ) { page ->
            PhigrosPageLazyList(
                page = page,
                isWide = wide,
                contentPadding = innerPadding,
                worldReadable = worldReadable,
                layoutMode = layoutMode,
                onLayoutModeChange = onLayoutModeChange,
                menuTrigger = menuTrigger,
                onMenuTriggerChange = onMenuTriggerChange,
                floatingAlpha = floatingAlpha,
                onFloatingAlphaChange = onFloatingAlphaChange,
                onFloatingAlphaFinished = onFloatingAlphaFinished,
                debugLog = debugLog,
                onDebugLogChange = onDebugLogChange,
                safeMode = safeMode,
                onSafeModeChange = onSafeModeChange,
                autoLaunchGame = autoLaunchGame,
                onAutoLaunchGameChange = onAutoLaunchGameChange,
                targetState = targetState,
                deviceInfo = deviceInfo,
                onOpenAbout = onOpenAbout,
                onOpenSaveManager = onOpenSaveManager,
                onOpenNoteSkins = onOpenNoteSkins,
                onOpenChapterManager = onOpenChapterManager
            )
        }
    }

    if (isWide) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .background(MiuixTheme.colorScheme.background)
        ) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight(),
                mode = NavigationRailDisplayMode.IconAndText,
                header = {
                    Column(
                        modifier = Modifier.padding(top = 12.dp, bottom = 14.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(MiuixTheme.colorScheme.primary),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = MiuixIcons.Music,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "Phigros",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            ) {
                PHIGROS_TABS.forEachIndexed { index, tab ->
                    NavigationRailItem(
                        selected = pagerState.currentPage == index,
                        onClick = { animateToTab(index) },
                        icon = tab.icon,
                        label = tab.title
                    )
                }
                Spacer(Modifier.weight(1f))
                NavigationRailItem(
                    selected = false,
                    onClick = onOpenAbout,
                    icon = MiuixIcons.Info,
                    label = "关于"
                )
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                topBar = {
                    BlurredBarSurface(backdrop = backdrop) {
                        SmallTopAppBar(
                            title = currentTitle,
                            color = Color.Transparent,
                            actions = {
                                IconButton(
                                    onClick = { PhigrosBackendBridge.launchGame(context) }
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Play,
                                        contentDescription = "启动 Phigros",
                                        tint = MiuixTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                        )
                    }
                }
            ) { innerPadding ->
                pagerBody(innerPadding, Modifier, true)
            }
        }
    } else {
        val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
        Scaffold(
            topBar = {
                BlurredBarSurface(backdrop = backdrop) {
                    TopAppBar(
                        title = currentTitle,
                        scrollBehavior = scrollBehavior,
                        color = Color.Transparent,
                        actions = {
                            IconButton(onClick = onOpenAbout) {
                                Icon(
                                    imageVector = MiuixIcons.Info,
                                    contentDescription = "关于",
                                    tint = MiuixTheme.colorScheme.onSurface
                                )
                            }
                            IconButton(
                                onClick = { PhigrosBackendBridge.launchGame(context) }
                            ) {
                                Icon(
                                    imageVector = MiuixIcons.Play,
                                    contentDescription = "启动 Phigros",
                                    tint = MiuixTheme.colorScheme.onSurface
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                        }
                    )
                }
            },
            bottomBar = {
                FloatingCapsuleBottomBar(
                    tabs = PHIGROS_TABS,
                    selectedIndex = pagerState.currentPage,
                    pagerPosition = pagerState.currentPage + pagerState.currentPageOffsetFraction,
                    backdrop = backdrop,
                    onSelect = { animateToTab(it) }
                )
            }
        ) { innerPadding ->
            pagerBody(
                innerPadding,
                Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
                false
            )
        }
    }
}

@Composable
private fun PhigrosPageLazyList(
    page: Int,
    isWide: Boolean,
    contentPadding: PaddingValues,
    worldReadable: Boolean,
    layoutMode: Int,
    onLayoutModeChange: (Int) -> Unit,
    menuTrigger: Int,
    onMenuTriggerChange: (Int) -> Unit,
    floatingAlpha: Float,
    onFloatingAlphaChange: (Float) -> Unit,
    onFloatingAlphaFinished: () -> Unit,
    debugLog: Boolean,
    onDebugLogChange: (Boolean) -> Unit,
    safeMode: Boolean,
    onSafeModeChange: (Boolean) -> Unit,
    autoLaunchGame: Boolean,
    onAutoLaunchGameChange: (Boolean) -> Unit,
    targetState: TargetPackageState,
    deviceInfo: DeviceFingerprintInfo,
    onOpenAbout: () -> Unit,
    onOpenSaveManager: () -> Unit,
    onOpenNoteSkins: () -> Unit,
    onOpenChapterManager: () -> Unit
) {
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .scrollEndHaptic()
            .overScrollVertical(),
        contentPadding = PaddingValues(
            start = if (isWide) 20.dp else 14.dp,
            end = if (isWide) 20.dp else 14.dp,
            top = contentPadding.calculateTopPadding() + 8.dp,
            bottom = contentPadding.calculateBottomPadding() + 36.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            when (page) {
                0 -> PhigrosOverviewTab(
                    isWide = isWide,
                    worldReadable = worldReadable,
                    safeMode = safeMode,
                    autoLaunchGame = autoLaunchGame,
                    onAutoLaunchGameChange = onAutoLaunchGameChange,
                    layoutMode = layoutMode,
                    onLayoutModeChange = onLayoutModeChange,
                    menuTrigger = menuTrigger,
                    targetState = targetState,
                    deviceInfo = deviceInfo,
                    onOpenAbout = onOpenAbout
                )
                1 -> PhigrosTriggerTab(
                    isWide = isWide,
                    menuTrigger = menuTrigger,
                    onMenuTriggerChange = onMenuTriggerChange,
                    floatingAlpha = floatingAlpha,
                    onFloatingAlphaChange = onFloatingAlphaChange,
                    onFloatingAlphaFinished = onFloatingAlphaFinished
                )
                2 -> PhigrosFeatureHubTab(
                    isWide = isWide,
                    onOpenSaveManager = onOpenSaveManager,
                    onOpenNoteSkins = onOpenNoteSkins,
                    onOpenChapterManager = onOpenChapterManager
                )
                else -> PhigrosDebugTab(
                    isWide = isWide,
                    safeMode = safeMode,
                    onSafeModeChange = onSafeModeChange,
                    debugLog = debugLog,
                    onDebugLogChange = onDebugLogChange,
                    deviceInfo = deviceInfo,
                    onOpenAbout = onOpenAbout
                )
            }
        }
    }
}

@Composable
private fun PhigrosOverviewTab(
    isWide: Boolean,
    worldReadable: Boolean,
    safeMode: Boolean,
    autoLaunchGame: Boolean,
    onAutoLaunchGameChange: (Boolean) -> Unit,
    layoutMode: Int,
    onLayoutModeChange: (Int) -> Unit,
    menuTrigger: Int,
    targetState: TargetPackageState,
    deviceInfo: DeviceFingerprintInfo,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    val layoutChoices = listOf("自动适配（宽屏切平板）", "手机 UI（底栏胶囊）", "平板 / 模拟器（侧栏双列）")

    val heroTitle = when {
        safeMode -> "安全模式"
        Store.EMBEDDED_OFFLINE_MODE -> "直装离线版 · 已就绪"
        worldReadable -> "工作中"
        else -> "未激活"
    }
    val heroSub = when {
        safeMode -> "已暂停原生 Hook，仅保留模块设置"
        Store.EMBEDDED_OFFLINE_MODE -> "内置 Phigros 4.2.0 (163) · 免 Root 独立离线运行"
        worldReadable -> "版本：4.1.0/4.2.0 · 跨进程同步已就绪"
        else -> "请在 LSPosed / Vector 中勾选本模块与 Phigros"
    }
    val heroBadge = when {
        safeMode -> "SAFE MODE"
        Store.EMBEDDED_OFFLINE_MODE -> "OFFLINE STANDALONE"
        worldReadable -> "LSPosed / Vector"
        else -> "等待激活"
    }
    val targetSummary = when {
        Store.EMBEDDED_OFFLINE_MODE -> "已内置 Phigros 4.2.0 (163) · 独立离线数据包"
        !targetState.installed -> "未检测到 com.PigeonGames.Phigros"
        targetState.matched -> "已安装 v${targetState.versionName} (${targetState.versionCode}) · 版本匹配"
        else -> "已安装 v${targetState.versionName} (${targetState.versionCode}) · 需要 4.1.0/4.2.0"
    }

    AdaptiveTwoPaneContent(
        isWide = isWide,
        leftColumn = {
            StatusHeroCard(
                active = worldReadable,
                safeMode = safeMode,
                title = heroTitle,
                subtitle = heroSub,
                footerBadge = heroBadge,
                onClick = { PhigrosBackendBridge.launchGame(context) }
            )

            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(icon = MiuixIcons.Tasks, title = "模块版本", summary = deviceInfo.managerVersion)
                InfoRow(icon = MiuixIcons.Music, title = "目标游戏", summary = targetSummary)
                InfoRow(
                    icon = MiuixIcons.Tune,
                    title = "游戏内菜单呼出方式",
                    summary = "${Store.triggerName(menuTrigger)}（具体玩法功能请在进游戏后打开菜单调节）"
                )
                InfoRow(icon = MiuixIcons.ScreenMirroring, title = "设备型号", summary = deviceInfo.deviceModel)
            }
        },
        rightColumn = {
            SmallTitle(text = "界面与快捷操作")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperDropdown(
                    title = "界面形态",
                    summary = "手机单列底栏 / 平板模拟器侧栏双列",
                    items = layoutChoices,
                    selectedIndex = layoutMode.coerceIn(0, 2),
                    onSelectedIndexChange = onLayoutModeChange,
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Sidebar,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    }
                )
                SuperArrow(
                    title = if (Store.EMBEDDED_OFFLINE_MODE) "启动 Phigros 离线版" else "启动 Phigros",
                    summary = "打开游戏并在局内呼出具体功能菜单",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Play,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { PhigrosBackendBridge.launchGame(context) }
                )
                SuperSwitch(
                    title = if (Store.EMBEDDED_OFFLINE_MODE) "启动时直进游戏" else "启动时直进游戏（一体版预留）",
                    summary = "关闭则每次先打开本控制台，可在进游戏前先切档或开安全模式",
                    checked = autoLaunchGame,
                    onCheckedChange = onAutoLaunchGameChange
                )
                SuperArrow(
                    title = "关于 Phigros Next",
                    summary = "模块信息与预留扩展页",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Info,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = onOpenAbout
                )
            }

            SmallTitle(text = "架构说明")
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(
                    icon = MiuixIcons.Layers,
                    title = "前后端解耦架构",
                    summary = "本应用仅管理外围配置、呼出方式、存档排队与调试日志；具体玩法开关全部独立放置在游戏内菜单。"
                )
            }
        }
    )
}

@Composable
private fun PhigrosTriggerTab(
    isWide: Boolean,
    menuTrigger: Int,
    onMenuTriggerChange: (Int) -> Unit,
    floatingAlpha: Float,
    onFloatingAlphaChange: (Float) -> Unit,
    onFloatingAlphaFinished: () -> Unit
) {
    val context = LocalContext.current
    var notifGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    val notifPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        notifGranted = granted
        Toast.makeText(context, if (granted) "已授予通知权限，进游戏后下拉即可呼出浮窗" else "未授予通知权限，通知栏呼出将无法显示", Toast.LENGTH_SHORT).show()
    }

    AdaptiveTwoPaneContent(
        isWide = isWide,
        leftColumn = {
            SmallTitle(text = "游戏内菜单呼出方式（严格三选一）")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperRadioButton(
                    title = "悬浮按钮呼出",
                    summary = "使用软件图标，支持自由拖动并在静置/靠边时自动缩小贴边防遮挡",
                    selected = menuTrigger == Store.TRIGGER_FLOATING,
                    onClick = { onMenuTriggerChange(Store.TRIGGER_FLOATING) }
                )
                SuperRadioButton(
                    title = "音量键呼出",
                    summary = "游戏内短按音量键弹出或收起悬浮窗口，画面零遮挡",
                    selected = menuTrigger == Store.TRIGGER_VOLUME,
                    onClick = { onMenuTriggerChange(Store.TRIGGER_VOLUME) }
                )
                SuperRadioButton(
                    title = "通知栏快捷呼出（部分系统受限）",
                    summary = "游戏运行时尝试常驻静默通知；ColorOS / 部分国产 ROM 游戏模式可能拦截后台通知，建议优先选用悬浮按钮或音量键",
                    selected = menuTrigger == Store.TRIGGER_NOTIFICATION,
                    onClick = {
                        onMenuTriggerChange(Store.TRIGGER_NOTIFICATION)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !notifGranted) {
                            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                    }
                )
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                SmallTitle(text = "通知栏呼出权限")
                Card(modifier = Modifier.fillMaxWidth()) {
                    SuperArrow(
                        title = if (notifGranted) "通知权限（已授权）" else "点击授予通知权限",
                        summary = if (notifGranted) {
                            "通知栏快捷呼出已就绪，进入 Phigros 后下拉点击通知即可拉起浮窗"
                        } else {
                            "Android 13+ 使用「通知栏快捷呼出」前需先允许 Phigros Next 发送静默常驻通知"
                        },
                        onClick = {
                            if (!notifGranted) {
                                notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                Toast.makeText(context, "通知权限已就绪", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
        },
        rightColumn = {
            SmallTitle(text = "悬浮按钮视觉")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "悬浮球不透明度",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Medium,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${floatingAlpha.toInt()}%",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.primary
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Slider(
                        value = floatingAlpha,
                        onValueChange = onFloatingAlphaChange,
                        onValueChangeFinished = onFloatingAlphaFinished,
                        valueRange = 30f..100f,
                        enabled = menuTrigger == Store.TRIGGER_FLOATING
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = if (menuTrigger == Store.TRIGGER_FLOATING) {
                            "调整后实时写入跨进程配置，进游戏即按此透明度显示。"
                        } else {
                            "当前非悬浮按钮模式，切回「悬浮按钮呼出」后可调节。"
                        },
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                }
            }

            SmallTitle(text = "与离线修改版同步说明")
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(
                    icon = MiuixIcons.VolumeUp,
                    title = "双端镜像配置",
                    summary = "游戏内菜单中也会同步保留这套三选一呼出切换，确保未来制作独立离线修改版（无本模块 App）时逻辑完全自洽。"
                )
            }
        }
    )
}

@Composable
private fun PhigrosDebugTab(
    isWide: Boolean,
    safeMode: Boolean,
    onSafeModeChange: (Boolean) -> Unit,
    debugLog: Boolean,
    onDebugLogChange: (Boolean) -> Unit,
    deviceInfo: DeviceFingerprintInfo,
    onOpenAbout: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var logText by remember { mutableStateOf("点击「刷新日志」读取近期 PhigrosNext 运行记录。") }
    var searchQuery by remember { mutableStateOf("") }
    var catalogSummary by remember { mutableStateOf("点击查询可按需检索当前游戏版本的全量符号与字段偏移（4.1.0 / 4.2.0）。") }
    var searchResults by remember { mutableStateOf<List<String>>(emptyList()) }
    val cacheRev by ModuleCacheHub.revision.collectAsState()
    var cacheStats by remember { mutableStateOf(ModuleCacheHub.collectStats(context)) }
    var refreshingCache by remember { mutableStateOf(false) }

    LaunchedEffect(cacheRev) {
        cacheStats = withContext(Dispatchers.IO) { ModuleCacheHub.collectStats(context) }
    }

    AdaptiveTwoPaneContent(
        isWide = isWide,
        leftColumn = {
            SmallTitle(text = "运行诊断开关")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperSwitch(
                    title = "安全模式",
                    summary = "仅加载基础探针，跳过游戏内玩法 Hook（排查闪退时开启）",
                    checked = safeMode,
                    onCheckedChange = onSafeModeChange
                )
                SuperSwitch(
                    title = "详细调试日志",
                    summary = "在 logcat 中输出 Hook 挂载、存档桥接与参数同步明细",
                    checked = debugLog,
                    onCheckedChange = onDebugLogChange
                )
            }

            SmallTitle(text = "缓存管理与数据刷新")
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(
                    icon = MiuixIcons.Layers,
                    title = "游戏曲库与原版贴图 · ${cacheStats.versionLabel}",
                    summary = if (cacheStats.hasCatalog) {
                        "已提取 ${cacheStats.chapterCount} 章 / ${cacheStats.songCount} 首 · 原版音符贴图 ${cacheStats.gameNoteCount} 张 · 磁盘 ${cacheStats.diskCacheKb} KB"
                    } else {
                        "尚未提取曲库与原版音符贴图（将从本机已安装的 Phigros 自动提取）"
                    }
                )
                InfoRow(
                    icon = MiuixIcons.Music,
                    title = "贴图与封面内存缓存（LRU）",
                    summary = "当前驻留 ${cacheStats.bitmapEntries} 项 · 占用 ${cacheStats.bitmapMemoryKb} KB（修改章节/音符前自动校验有效性）"
                )
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        text = if (refreshingCache) "正在重新提取并刷新缓存…" else "重新提取并刷新全部缓存",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        enabled = !refreshingCache,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            if (refreshingCache) return@TextButton
                            refreshingCache = true
                            scope.launch(Dispatchers.IO) {
                                val fresh = ModuleCacheHub.refreshAllCaches(context)
                                withContext(Dispatchers.Main) {
                                    cacheStats = fresh
                                    refreshingCache = false
                                    val msg = if (fresh.hasCatalog) {
                                        "缓存已刷新：${fresh.versionLabel} · ${fresh.chapterCount} 章 / ${fresh.songCount} 首 / ${fresh.gameNoteCount} 张音符贴图"
                                    } else {
                                        "缓存已清空（未检测到已安装的 Phigros APK）"
                                    }
                                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    )
                }
            }

            SmallTitle(text = "系统与环境指纹")
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(icon = MiuixIcons.Notes, title = "内核版本", summary = deviceInfo.kernelVersion)
                InfoRow(icon = MiuixIcons.ScreenMirroring, title = "ABI 架构", summary = deviceInfo.abiSummary)
                InfoRow(
                    icon = MiuixIcons.Messages,
                    title = "系统指纹",
                    summary = deviceInfo.fingerprint,
                    onClick = { SystemDiagnostics.copyText(context, "系统指纹", deviceInfo.fingerprint) }
                )
                SuperArrow(
                    title = "关于 Phigros Next",
                    summary = "查看版本信息与预留页面",
                    onClick = onOpenAbout
                )
            }
        },
        rightColumn = {
            SmallTitle(text = "实时日志（Tag: PhigrosNext）")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(
                            text = "刷新日志",
                            modifier = Modifier.weight(1f),
                            onClick = { logText = SystemDiagnostics.readRecentLogs("PhigrosNext") }
                        )
                        TextButton(
                            text = "复制日志",
                            modifier = Modifier.weight(1f),
                            onClick = { SystemDiagnostics.copyText(context, "PhigrosNext 日志", logText) }
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MiuixTheme.colorScheme.surfaceVariant)
                            .padding(12.dp)
                    ) {
                        Text(
                            text = logText,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            color = MiuixTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            SmallTitle(text = "4.1.0/4.2.0 偏移目录检索")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        label = "输入类名 / 方法 / 字段（如 ScoreControl）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(
                        text = "检索偏移",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val stats = Catalog.stats(context)
                            catalogSummary = "目录已加载：主程序 ${stats[0]} · 其他程序集 ${stats[1]} · Unity ${stats[2]} · 字段 ${stats[3]}"
                            searchResults = if (searchQuery.isBlank()) {
                                listOf("请输入关键词，例如 ScoreControl / LevelResultInfo / SetScore")
                            } else {
                                Catalog.search(context, searchQuery, 20).ifEmpty { listOf("未找到匹配项") }
                            }
                        }
                    )
                    Text(
                        text = catalogSummary,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    AnimatedVisibility(
                        visible = searchResults.isNotEmpty(),
                        enter = fadeIn() + expandVertically(spring()),
                        exit = fadeOut() + shrinkVertically(spring())
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MiuixTheme.colorScheme.surfaceVariant)
                                .padding(12.dp)
                        ) {
                            Text(
                                text = searchResults.joinToString("\n"),
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    )
}
