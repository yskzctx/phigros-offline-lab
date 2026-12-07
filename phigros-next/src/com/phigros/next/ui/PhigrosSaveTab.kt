package com.phigros.next.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import top.yukonga.miuix.kmp.icon.extended.Folder
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phigros.next.RksEngine
import com.phigros.next.SaveBridgeProvider
import com.phigros.next.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperDropdown
import top.yukonga.miuix.kmp.extra.SuperSwitch
import top.yukonga.miuix.kmp.extra.WindowDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Refresh
import top.yukonga.miuix.kmp.icon.extended.Tune
import top.yukonga.miuix.kmp.icon.extended.Unlock
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private const val TARGET_PHIGROS_PKG = "com.PigeonGames.Phigros"

private sealed interface SaveConfirmAction {
    data object FullUnlockKeepScores : SaveConfirmAction
    data object FullAllApAndUnlock : SaveConfirmAction
    data object CustomUnlock : SaveConfirmAction
    data class ApplyTargetRks(val target: Float) : SaveConfirmAction
}

@Composable
fun PhigrosSaveTab(
    isWide: Boolean,
    customCfg: CustomUnlockConfig,
    onCustomCfgChange: (CustomUnlockConfig) -> Unit,
    saveOp: Int,
    saveRequestId: Long,
    saveTag: String,
    externalRefreshTick: Int = 0,
    targetRksInput: String,
    onTargetRksInput: (String) -> Unit,
    onQueueSave: (op: Int, rks: Float?, tag: String?) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val timeFmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }

    var refreshTick by remember { mutableIntStateOf(0) }
    var snapshots by remember { mutableStateOf<List<SaveBridgeProvider.SnapshotItem>>(emptyList()) }
    var liveStatus by remember { mutableStateOf(PhigrosBackendBridge.readLiveStatus(context)) }
    var maxRksValue by remember { mutableStateOf(17.32f) }
    var catalogLabel by remember { mutableStateOf("4.1.0 曲库定数加载中…") }
    var rksPreview by remember { mutableStateOf<String?>(null) }
    var showAdvancedOptions by remember { mutableStateOf(false) }

    var moneyGbText by remember(customCfg.moneyGb) { mutableStateOf(customCfg.moneyGb.toString()) }
    var challengeRankText by remember(customCfg.challengeRank) { mutableStateOf(customCfg.challengeRank.toString()) }

    var confirmAction by remember { mutableStateOf<SaveConfirmAction?>(null) }
    var showNewSnapshotDialog by remember { mutableStateOf(false) }
    var newSnapshotName by remember { mutableStateOf("") }
    var selectedSnapshot by remember { mutableStateOf<SaveBridgeProvider.SnapshotItem?>(null) }
    var exportPendingName by remember { mutableStateOf<String?>(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var storageGranted by remember { mutableStateOf(StoragePermissionHelper.hasStorageAccess(context)) }
    var backupDirDisplay by remember { mutableStateOf(SaveBridgeProvider.getBackupTreeDisplay(context)) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                storageGranted = StoragePermissionHelper.hasStorageAccess(context)
                backupDirDisplay = SaveBridgeProvider.getBackupTreeDisplay(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val legacyPermLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        storageGranted = StoragePermissionHelper.hasStorageAccess(context)
        Toast.makeText(context, if (storageGranted) "已授予存储权限" else "未授予存储权限", Toast.LENGTH_SHORT).show()
    }

    val backupTreePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            backupDirDisplay = StoragePermissionHelper.persistTreePermission(context, uri)
            Toast.makeText(context, "导出目录已设为：$backupDirDisplay", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(refreshTick, externalRefreshTick) {
        withContext(Dispatchers.IO) {
            val status = PhigrosBackendBridge.readLiveStatus(context)
            val snaps = SaveBridgeProvider.listSnapshotsWithStats(context)
            var maxVal = maxRksValue
            var catText = catalogLabel
            try {
                val (charts, maxR) = ModuleCacheHub.getRksCatalog(context)
                maxVal = maxR
                catText = String.format(Locale.US, "4.1.0 曲库 %d 张谱面 · 理论满 RKS %.2f", charts.size, maxVal)
            } catch (_: Throwable) {}
            withContext(Dispatchers.Main) {
                liveStatus = status
                snapshots = snaps
                maxRksValue = maxVal
                catalogLabel = catText
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val xml = context.contentResolver.openInputStream(uri)?.use { input ->
                    val bos = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    var n: Int
                    while (input.read(buf).also { n = it } >= 0) bos.write(buf, 0, n)
                    String(bos.toByteArray(), StandardCharsets.UTF_8)
                } ?: throw IllegalStateException("无法读取所选文件")
                val stamp = SimpleDateFormat("MMdd-HHmm", Locale.US).format(Date())
                val saved = SaveBridgeProvider.saveSnapshotXml(context, "imported-$stamp.xml", xml)
                withContext(Dispatchers.Main) {
                    refreshTick++
                    Toast.makeText(context, "已导入快照：${saved.name}", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/xml")
    ) { uri: Uri? ->
        val fileName = exportPendingName
        exportPendingName = null
        if (uri == null || fileName == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val xml = SaveBridgeProvider.readSnapshotXml(context, fileName)
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(xml.toByteArray(StandardCharsets.UTF_8))
                } ?: throw IllegalStateException("无法写入目标路径")
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "已导出 $fileName", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "导出失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val isPending = saveOp != Store.SAVE_OP_NONE && saveRequestId > 0L && saveRequestId > liveStatus.lastReqId
    val pendingText = when (saveOp) {
        Store.SAVE_OP_UNLOCK -> "待应用：全曲库解锁（保留原成绩）"
        Store.SAVE_OP_ALL_AP -> "待应用：全谱面 AP + 全解锁"
        Store.SAVE_OP_CUSTOM -> "待应用：自定义解锁配置（${customCfg.chartModeLabel()}）"
        Store.SAVE_OP_TARGET_RKS -> "待应用：自定义目标 RKS ($targetRksInput) + 全解锁"
        Store.SAVE_OP_SNAPSHOT -> "待备份：新建快照「$saveTag」"
        Store.SAVE_OP_RESTORE_NAMED -> "待恢复：快照「$saveTag」"
        Store.SAVE_OP_RESTORE_LATEST -> "待恢复：最近一次自动备份"
        Store.SAVE_OP_SYNC -> "待同步：读取当前 Phigros 存档实况与原档"
        else -> ""
    }

    fun runDryRun(raw: String) {
        val parsed = raw.trim().toFloatOrNull()
        if (parsed == null) {
            rksPreview = "请输入合法数字，例如 16.00"
            return
        }
        try {
            val (charts, _) = ModuleCacheHub.getRksCatalog(context)
            val recs = RksEngine.generateForTarget(charts, parsed)
            val actual = RksEngine.calculate(recs)
            val apCount = recs.count { it.ap }
            rksPreview = String.format(
                Locale.US,
                "试算通过：生成 %d 首成绩（AP %d 首），真实 B27+AP3 = %.5f（误差 %.5f）",
                recs.size, apCount, actual, kotlin.math.abs(actual - parsed)
            )
        } catch (t: Throwable) {
            rksPreview = "试算失败：${t.message}"
        }
    }

    val chartModeChoices = listOf(
        "不改动谱面记录（纯解锁收藏品等）",
        "全谱面解锁（保留已有成绩）",
        "全 1,072 谱面写满 AP"
    )

    AdaptiveTwoPaneContent(
        isWide = isWide,
        leftColumn = {
            AnimatedVisibility(
                visible = isPending,
                enter = fadeIn() + expandVertically(spring()),
                exit = fadeOut() + shrinkVertically(spring())
            ) {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = pendingText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MiuixTheme.colorScheme.primary
                        )
                        Text(
                            text = "下次重启 Phigros 时自动执行一次（执行前会自动备份原存档），正常游玩零开销。",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = "取消",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    onQueueSave(Store.SAVE_OP_NONE, null, null)
                                    Toast.makeText(context, "已取消待执行任务", Toast.LENGTH_SHORT).show()
                                }
                            )
                            TextButton(
                                text = "启动 Phigros 生效",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1.4f),
                                onClick = { PhigrosBackendBridge.launchGame(context) }
                            )
                        }
                    }
                }
            }

            SmallTitle(text = "一键存档预设")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                SuperArrow(
                    title = "全曲库解锁（保留原成绩）",
                    summary = "解锁全曲、全收藏品、曲绘、头像、AT 前置与主线章节，不覆盖已有高分",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Unlock,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { confirmAction = SaveConfirmAction.FullUnlockKeepScores }
                )
                SuperArrow(
                    title = "全谱面 AP + 全解锁",
                    summary = "包含完整全解锁，并将 4.1.0 全部 1,072 张谱面设为 1,000,000 AP",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Ok,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { confirmAction = SaveConfirmAction.FullAllApAndUnlock }
                )
                SuperArrow(
                    title = "自定义解锁与修改",
                    summary = if (showAdvancedOptions) {
                        "点击收起 · 调整后点击底部「应用以上自定义配置」排队"
                    } else {
                        "按需勾选谱面/单曲/收藏品/曲绘/头像/AT/Data货币/课题段位（已选 ${customCfg.enabledItemCount()} 项）"
                    },
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Tune,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { showAdvancedOptions = !showAdvancedOptions }
                )
                AnimatedVisibility(
                    visible = showAdvancedOptions,
                    enter = fadeIn() + expandVertically(spring()),
                    exit = fadeOut() + shrinkVertically(spring())
                ) {
                    Column {
                        SuperDropdown(
                            title = "谱面记录处理",
                            summary = "决定自定义执行时如何处理 1,072 张谱面成绩",
                            items = chartModeChoices,
                            selectedIndex = customCfg.chartMode.coerceIn(0, 2),
                            onSelectedIndexChange = { onCustomCfgChange(customCfg.copy(chartMode = it)) }
                        )
                        SuperSwitch(
                            title = "单曲精选集",
                            summary = "0key*（148 项）",
                            checked = customCfg.singleSongs,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(singleSongs = it)) }
                        )
                        SuperSwitch(
                            title = "收藏品与阅读进度",
                            summary = "1key*（320 项）",
                            checked = customCfg.collections,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(collections = it)) }
                        )
                        SuperSwitch(
                            title = "曲绘背景",
                            summary = "2key*（336 项）",
                            checked = customCfg.illustrations,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(illustrations = it)) }
                        )
                        SuperSwitch(
                            title = "头像资源",
                            summary = "3key*（109 项，已对齐 4.1.0）",
                            checked = customCfg.avatars,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(avatars = it)) }
                        )
                        SuperSwitch(
                            title = "主线与支线剧情 / 魔王解锁",
                            summary = "C8/C9、Spasmodic、Igallta、Rrhar'il 等",
                            checked = customCfg.chapters,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(chapters = it)) }
                        )
                        SuperSwitch(
                            title = "AT 难度前置 S 评级标记",
                            summary = "*INSGrade（解锁各魔王与高难 AT 谱面）",
                            checked = customCfg.atFlags,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(atFlags = it)) }
                        )
                        SuperSwitch(
                            title = "自定义 Data 货币",
                            summary = if (customCfg.setDataMoney) "将设为 ${customCfg.moneyGb} GB" else "保持存档原有 Data 不变",
                            checked = customCfg.setDataMoney,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(setDataMoney = it)) }
                        )
                        AnimatedVisibility(
                            visible = customCfg.setDataMoney,
                            enter = fadeIn() + expandVertically(spring()),
                            exit = fadeOut() + shrinkVertically(spring())
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(10, 100, 512, 999).forEach { gb ->
                                        val picked = customCfg.moneyGb == gb
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (picked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceVariant)
                                                .clickable {
                                                    moneyGbText = gb.toString()
                                                    onCustomCfgChange(customCfg.copy(moneyGb = gb, moneyMb = 0))
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = "$gb GB",
                                                fontSize = 12.sp,
                                                color = if (picked) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                                TextField(
                                    value = moneyGbText,
                                    onValueChange = { raw ->
                                        moneyGbText = raw
                                        val v = raw.trim().toIntOrNull()
                                        if (v != null && v >= 0) {
                                            onCustomCfgChange(customCfg.copy(moneyGb = v.coerceAtMost(999999), moneyMb = 0))
                                        }
                                    },
                                    label = "自定义 Data 数值（单位：GB）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        SuperSwitch(
                            title = "自定义课题模式段位",
                            summary = if (customCfg.setChallengeRank) {
                                "将设为 ${CustomUnlockConfig.formatChallengeRank(customCfg.challengeRank)}"
                            } else {
                                "保持存档原有课题段位不变"
                            },
                            checked = customCfg.setChallengeRank,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(setChallengeRank = it)) }
                        )
                        AnimatedVisibility(
                            visible = customCfg.setChallengeRank,
                            enter = fadeIn() + expandVertically(spring()),
                            exit = fadeOut() + shrinkVertically(spring())
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    listOf(
                                        "清空 (0)" to 0,
                                        "蓝 36" to 236,
                                        "红 42" to 342,
                                        "金 45" to 445,
                                        "彩 48" to 548,
                                        "彩 51" to 551
                                    ).forEach { (label, code) ->
                                        val picked = customCfg.challengeRank == code
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (picked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceVariant)
                                                .clickable {
                                                    challengeRankText = code.toString()
                                                    onCustomCfgChange(customCfg.copy(challengeRank = code))
                                                }
                                                .padding(horizontal = 12.dp, vertical = 6.dp)
                                        ) {
                                            Text(
                                                text = label,
                                                fontSize = 12.sp,
                                                color = if (picked) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                }
                                TextField(
                                    value = challengeRankText,
                                    onValueChange = { raw ->
                                        challengeRankText = raw
                                        val v = raw.trim().toIntOrNull()
                                        if (v != null && v in 0..551) {
                                            onCustomCfgChange(customCfg.copy(challengeRank = v))
                                        }
                                    },
                                    label = "段位编码（百位1绿2蓝3红4金5彩 + 两位数分，如 548）",
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }

                        SuperSwitch(
                            title = "保留个人资料与设置",
                            summary = "不覆盖 playerID、延迟、音量与当前装备头像",
                            checked = customCfg.preserveProfile,
                            onCheckedChange = { onCustomCfgChange(customCfg.copy(preserveProfile = it)) }
                        )

                        // Dedicated Apply & Confirm button for Custom Unlock!
                        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                            TextButton(
                                text = "应用以上自定义配置",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    if (customCfg.enabledItemCount() == 0) {
                                        Toast.makeText(context, "请至少勾选一项要解锁或修改的内容", Toast.LENGTH_SHORT).show()
                                    } else {
                                        confirmAction = SaveConfirmAction.CustomUnlock
                                    }
                                }
                            )
                        }
                    }
                }
            }

            SmallTitle(text = "自定义目标 RKS（含全解锁）")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = catalogLabel,
                        fontSize = 12.sp,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val presets = listOf(
                            "15.00" to "15.00",
                            "15.50" to "15.50",
                            "16.00" to "16.00",
                            "16.50" to "16.50",
                            "满 RKS" to String.format(Locale.US, "%.2f", maxRksValue)
                        )
                        presets.forEach { (label, valStr) ->
                            val selected = targetRksInput.trim() == valStr
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(
                                        if (selected) MiuixTheme.colorScheme.primary
                                        else MiuixTheme.colorScheme.surfaceVariant
                                    )
                                    .clickable {
                                        onTargetRksInput(valStr)
                                        runDryRun(valStr)
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    TextField(
                        value = targetRksInput,
                        onValueChange = onTargetRksInput,
                        label = "输入目标 RKS（B27 + AP3 真实公式）",
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TextButton(
                            text = "离线试算",
                            modifier = Modifier.weight(1f),
                            onClick = { runDryRun(targetRksInput) }
                        )
                        TextButton(
                            text = "应用此 RKS",
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val parsed = targetRksInput.trim().toFloatOrNull()
                                if (parsed == null) {
                                    Toast.makeText(context, "请输入合法数字", Toast.LENGTH_SHORT).show()
                                } else {
                                    runDryRun(targetRksInput)
                                    confirmAction = SaveConfirmAction.ApplyTargetRks(parsed)
                                }
                            }
                        )
                    }

                    AnimatedVisibility(visible = rksPreview != null) {
                        Text(
                            text = rksPreview ?: "",
                            fontSize = 12.sp,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                        )
                    }
                }
            }
        },
        rightColumn = {
            SmallTitle(text = "导出目录与权限")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperArrow(
                    title = "手机导出目录",
                    summary = if (backupDirDisplay.isNotBlank()) {
                        "将自动导出到：$backupDirDisplay（点击更换）"
                    } else {
                        "尚未选择导出目录 · 点击选择手机里的文件夹"
                    },
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Folder,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { backupTreePicker.launch(null) }
                )
                SuperArrow(
                    title = if (storageGranted) "存储访问权限（已授权）" else "申请存储访问权限",
                    summary = if (storageGranted) {
                        "读写权限正常，备份后自动写入所选目录"
                    } else {
                        "点此授予所有文件访问权限以便读写手机目录"
                    },
                    startAction = {
                        Icon(
                            imageVector = if (storageGranted) MiuixIcons.Ok else MiuixIcons.Unlock,
                            contentDescription = null,
                            tint = if (storageGranted) androidx.compose.ui.graphics.Color(0xFF28C76F) else MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            StoragePermissionHelper.openAllFilesSettings(context)
                        } else {
                            legacyPermLauncher.launch(
                                arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                            )
                        }
                    }
                )
            }

            SmallTitle(text = "当前游戏存档实况与备份")
            Card(modifier = Modifier.fillMaxWidth()) {
                val summaryTitle = if (liveStatus.hasSynced) {
                    String.format(Locale.US, "当前 RKS %.4f · %d 首记录（AP %d）", liveStatus.rks, liveStatus.chartCount, liveStatus.apCount)
                } else {
                    "尚未从 Phigros 同步存档实况"
                }
                val summaryDesc = buildString {
                    if (liveStatus.hasSynced) {
                        append("最近同步：").append(timeFmt.format(Date(liveStatus.updatedAt)))
                        if (liveStatus.lastMessage.isNotBlank()) {
                            append(" · ").append(liveStatus.lastMessage)
                        }
                    } else {
                        append("点击「备份并导出」并启动一次 Phigros，即可把原档导出为 .xml 到上方所选手机目录并显示真实 RKS。")
                    }
                }
                InfoRow(
                    icon = MiuixIcons.Backup,
                    title = summaryTitle,
                    summary = summaryDesc
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    TextButton(
                        text = "备份并导出",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1.1f),
                        onClick = {
                            newSnapshotName = "Phigros-原档-${SimpleDateFormat("MMdd", Locale.US).format(Date())}"
                            showNewSnapshotDialog = true
                        }
                    )
                    TextButton(
                        text = "导入 .xml",
                        modifier = Modifier.weight(0.95f),
                        onClick = { importLauncher.launch(arrayOf("text/xml", "application/xml", "*/*")) }
                    )
                    TextButton(
                        text = "刷新",
                        modifier = Modifier.weight(0.7f),
                        onClick = {
                            refreshTick++
                            Toast.makeText(context, "已刷新快照与目录状态", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }

            SmallTitle(text = "本地存档快照管理（${snapshots.size} 份）")
            Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                if (snapshots.isEmpty()) {
                    InfoRow(
                        icon = MiuixIcons.File,
                        title = "暂无存档快照",
                        summary = "可以点击「新建快照」备份当前 Phigros 存档，或「导入 .xml」导入外部存档文件。每次改档前系统也会自动留存一份安全快照。"
                    )
                    SuperArrow(
                        title = "同步当前游戏存档",
                        summary = if (Store.EMBEDDED_OFFLINE_MODE) {
                            "立即读取当前离线版原档并生成快照，同时计算真实 RKS"
                        } else {
                            "下次启动 Phigros 时自动抓取一份原档到本列表并计算 RKS"
                        },
                        startAction = {
                            Icon(
                                imageVector = MiuixIcons.Refresh,
                                contentDescription = null,
                                tint = MiuixTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(end = 14.dp).size(22.dp)
                            )
                        },
                        onClick = {
                            onQueueSave(Store.SAVE_OP_SYNC, null, "sync")
                            if (!Store.EMBEDDED_OFFLINE_MODE) {
                                Toast.makeText(context, "已登记同步，打开一次 Phigros 即可拉取原档", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                } else {
                    snapshots.forEach { item ->
                        val rksStr = if (item.rks >= 0f) {
                            String.format(Locale.US, "RKS %.2f · %d 曲 (%d AP)", item.rks, item.chartCount, item.apCount)
                        } else {
                            "XML 存档"
                        }
                        val kb = (item.sizeBytes / 1024L).coerceAtLeast(1L)
                        SuperArrow(
                            title = item.displayName,
                            summary = "$rksStr · ${timeFmt.format(Date(item.lastModified))} · ${kb}KB",
                            startAction = {
                                Icon(
                                    imageVector = MiuixIcons.File,
                                    contentDescription = null,
                                    tint = MiuixTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(end = 14.dp).size(22.dp)
                                )
                            },
                            onClick = { selectedSnapshot = item }
                        )
                    }
                }
            }
        }
    )

    val pendingConfirm = confirmAction
    WindowDialog(
        show = pendingConfirm != null,
        title = when (pendingConfirm) {
            SaveConfirmAction.FullUnlockKeepScores -> "确认全曲库解锁？"
            SaveConfirmAction.FullAllApAndUnlock -> "确认写入全谱面 AP + 全解锁？"
            SaveConfirmAction.CustomUnlock -> "确认应用自定义配置？"
            is SaveConfirmAction.ApplyTargetRks -> "确认写入目标 RKS ${String.format(Locale.US, "%.2f", pendingConfirm.target)}？"
            null -> ""
        },
        summary = when (pendingConfirm) {
            SaveConfirmAction.FullUnlockKeepScores ->
                "将解锁全部单曲、收藏品、曲绘、头像、AT 前置和主线章节，并保留你已打出的全部成绩。写入前会自动备份当前存档到快照列表。"
            SaveConfirmAction.FullAllApAndUnlock ->
                "包含完整全解锁（全单曲 / 收藏品 / 曲绘 / 头像 / AT 前置 / 章节），并将 4.1.0 全部 1,072 张谱面设为 1,000,000 AP。写入前会自动备份原存档。"
            SaveConfirmAction.CustomUnlock ->
                "${customCfg.buildSummaryLines()}\n\n写入前会自动留存一份原档快照，重启 Phigros 生效。"
            is SaveConfirmAction.ApplyTargetRks ->
                "按真实 B27+AP3 公式生成对应成绩并补齐未解锁曲目/收藏品。写入前会自动备份原存档，重启 Phigros 生效。"
            null -> ""
        },
        onDismissRequest = { confirmAction = null }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            TextButton(
                text = "取消",
                modifier = Modifier.weight(1f),
                onClick = { confirmAction = null }
            )
            TextButton(
                text = if (Store.EMBEDDED_OFFLINE_MODE) "立即执行" else "确认并排队",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.weight(1f),
                onClick = {
                    when (val act = pendingConfirm) {
                        SaveConfirmAction.FullUnlockKeepScores ->
                            onQueueSave(Store.SAVE_OP_UNLOCK, null, "unlock")
                        SaveConfirmAction.FullAllApAndUnlock ->
                            onQueueSave(Store.SAVE_OP_ALL_AP, null, "all-ap")
                        SaveConfirmAction.CustomUnlock ->
                            onQueueSave(Store.SAVE_OP_CUSTOM, null, "custom")
                        is SaveConfirmAction.ApplyTargetRks ->
                            onQueueSave(Store.SAVE_OP_TARGET_RKS, act.target, "rks")
                        null -> {}
                    }
                    confirmAction = null
                    if (!Store.EMBEDDED_OFFLINE_MODE) {
                        Toast.makeText(context, "已准备好，重启 Phigros 后自动生效", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }

    WindowDialog(
        show = showNewSnapshotDialog,
        title = "备份并导出存档",
        summary = if (backupDirDisplay.isNotBlank()) {
            "导出目录：$backupDirDisplay\n下次打开 Phigros 时将自动抓取原档、保存在快照列表并导出为 .xml 到该目录。"
        } else {
            "你还没有选择手机导出目录！请先点击下方「选择导出目录」，选好后再确定备份。"
        },
        onDismissRequest = { showNewSnapshotDialog = false }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(
                text = if (backupDirDisplay.isNotBlank()) "更换导出目录（当前：$backupDirDisplay）" else "先选择手机导出目录",
                modifier = Modifier.fillMaxWidth(),
                onClick = { backupTreePicker.launch(null) }
            )
            TextField(
                value = newSnapshotName,
                onValueChange = { newSnapshotName = it },
                label = "导出文件名（自动加 .xml 后缀）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                TextButton(
                    text = "取消",
                    modifier = Modifier.weight(1f),
                    onClick = { showNewSnapshotDialog = false }
                )
                TextButton(
                    text = "确认备份并导出",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1.2f),
                    onClick = {
                        if (backupDirDisplay.isBlank()) {
                            Toast.makeText(context, "请先选择手机里的导出目录", Toast.LENGTH_SHORT).show()
                            backupTreePicker.launch(null)
                        } else {
                            val tag = newSnapshotName.trim().ifEmpty { "Phigros-backup" }
                            onQueueSave(Store.SAVE_OP_SNAPSHOT, null, tag)
                            showNewSnapshotDialog = false
                            if (!Store.EMBEDDED_OFFLINE_MODE) {
                                Toast.makeText(context, "已登记导出「$tag.xml」到 $backupDirDisplay，打开 Phigros 生效", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                )
            }
        }
    }

    val snap = selectedSnapshot
    WindowDialog(
        show = snap != null,
        title = snap?.displayName ?: "",
        summary = if (snap != null) {
            val rksStr = if (snap.rks >= 0f) String.format(Locale.US, "实算 RKS %.4f（%d 首记录 / %d AP）", snap.rks, snap.chartCount, snap.apCount) else "本地 XML 备份"
            val dirHint = if (backupDirDisplay.isNotBlank()) "\n当前导出目录：$backupDirDisplay" else ""
            "$rksStr\n时间：${timeFmt.format(Date(snap.lastModified))}$dirHint"
        } else "",
        onDismissRequest = { selectedSnapshot = null }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextButton(
                text = "恢复此存档到 Phigros",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (snap != null) {
                        onQueueSave(Store.SAVE_OP_RESTORE_NAMED, null, snap.fileName)
                        selectedSnapshot = null
                        if (!Store.EMBEDDED_OFFLINE_MODE) {
                            Toast.makeText(context, "已排队恢复「${snap.displayName}」，重启 Phigros 生效", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            )
            TextButton(
                text = if (backupDirDisplay.isNotBlank()) "一键导出到当前目录" else "导出并选择目录…",
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    if (snap != null) {
                        if (backupDirDisplay.isNotBlank()) {
                            scope.launch(Dispatchers.IO) {
                                val xml = try { SaveBridgeProvider.readSnapshotXml(context, snap.fileName) } catch (_: Throwable) { null }
                                val exported = if (xml != null) SaveBridgeProvider.exportToConfiguredTree(context, snap.fileName, xml) else null
                                withContext(Dispatchers.Main) {
                                    selectedSnapshot = null
                                    if (exported != null) {
                                        Toast.makeText(context, "已导出到：$exported", Toast.LENGTH_LONG).show()
                                    } else {
                                        exportPendingName = snap.fileName
                                        exportLauncher.launch(snap.fileName)
                                    }
                                }
                            }
                        } else {
                            exportPendingName = snap.fileName
                            selectedSnapshot = null
                            exportLauncher.launch(snap.fileName)
                        }
                    }
                }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    text = "另存为…",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (snap != null) {
                            exportPendingName = snap.fileName
                            selectedSnapshot = null
                            exportLauncher.launch(snap.fileName)
                        }
                    }
                )
                TextButton(
                    text = "删除备份",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (snap != null) {
                            SaveBridgeProvider.deleteSnapshot(context, snap.fileName)
                            selectedSnapshot = null
                            refreshTick++
                            Toast.makeText(context, "已删除本地快照", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}
