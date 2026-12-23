package com.phigros.next.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import java.util.Locale
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.phigros.next.SaveBridgeProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.extra.DialogDefaults
import top.yukonga.miuix.kmp.extra.SuperArrow
import top.yukonga.miuix.kmp.extra.SuperRadioButton
import top.yukonga.miuix.kmp.extra.WindowDialog
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Back
import top.yukonga.miuix.kmp.icon.extended.Backup
import top.yukonga.miuix.kmp.icon.extended.Edit
import top.yukonga.miuix.kmp.icon.extended.File
import top.yukonga.miuix.kmp.icon.extended.Folder
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Layers
import top.yukonga.miuix.kmp.icon.extended.Music
import top.yukonga.miuix.kmp.icon.extended.Ok
import top.yukonga.miuix.kmp.icon.extended.Playlist
import top.yukonga.miuix.kmp.icon.extended.Theme
import top.yukonga.miuix.kmp.icon.extended.Unlock
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

object StoragePermissionHelper {
    fun hasStorageAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun openAllFilesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                    data = Uri.parse("package:${context.packageName}")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                return
            } catch (_: Throwable) {}
            try {
                val fallback = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            } catch (t: Throwable) {
                Toast.makeText(context, "无法打开权限设置页：${t.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun persistTreePermission(context: Context, uri: Uri): String {
        try {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: Throwable) {}
        SaveBridgeProvider.setBackupTreeUri(context, uri.toString())
        return SaveBridgeProvider.getBackupTreeDisplay(context)
    }

    fun queryDisplayName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (_: Throwable) {
            null
        } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "未命名文件"
    }
}

/**
 * 3rd Top-Level Tab ("功能"): Outer-of-game feature hub.
 * Tapping an item inside pushes its dedicated MIUIX NavDisplay sub-page.
 */
@Composable
fun PhigrosFeatureHubTab(
    isWide: Boolean,
    onOpenSaveManager: () -> Unit,
    onOpenNoteSkins: () -> Unit,
    onOpenChapterManager: () -> Unit
) {
    val context = LocalContext.current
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
        Toast.makeText(context, if (storageGranted) "已授予存储读写权限" else "未授予存储权限", Toast.LENGTH_SHORT).show()
    }

    val treePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            backupDirDisplay = StoragePermissionHelper.persistTreePermission(context, uri)
            Toast.makeText(context, "已绑定导出目录：$backupDirDisplay", Toast.LENGTH_SHORT).show()
        }
    }

    AdaptiveTwoPaneContent(
        isWide = isWide,
        leftColumn = {
            SmallTitle(text = "游戏外管理功能")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperArrow(
                    title = "存档管理",
                    summary = "全解锁 / 全 AP / 自定义解锁与修改 / 目标 RKS / 备份导出与恢复",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Backup,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.primary,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = onOpenSaveManager
                )
                SuperArrow(
                    title = "自制音符皮肤",
                    summary = "导入 Phira 音符包 (.zip)，切换当前使用的音符或增删管理",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Theme,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = onOpenNoteSkins
                )
                SuperArrow(
                    title = "章节与谱面管理",
                    summary = "管理自制章节与游戏内置章节，直接导入 Phira 谱面 (.pez/.zip) 并自由增删",
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Playlist,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = onOpenChapterManager
                )
            }
        },
        rightColumn = {
            SmallTitle(text = "存储权限与导出目录")
            Card(modifier = Modifier.fillMaxWidth()) {
                SuperArrow(
                    title = if (storageGranted) "文件存储权限（已授权）" else "申请文件存储权限",
                    summary = if (storageGranted) {
                        "已获得完整存储访问权限，可直接读写导出目录、音符包与谱面"
                    } else {
                        "导出存档、导入音符包与自制谱前请先授予存储访问权限"
                    },
                    startAction = {
                        Icon(
                            imageVector = if (storageGranted) MiuixIcons.Ok else MiuixIcons.Unlock,
                            contentDescription = null,
                            tint = if (storageGranted) Color(0xFF28C76F) else MiuixTheme.colorScheme.primary,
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
                SuperArrow(
                    title = "存档导出目录",
                    summary = if (backupDirDisplay.isNotBlank()) {
                        "当前目录：$backupDirDisplay（点击可更换）"
                    } else {
                        "尚未选择手机目录 · 点击选择（建议 Download/PhigrosNext）"
                    },
                    startAction = {
                        Icon(
                            imageVector = MiuixIcons.Folder,
                            contentDescription = null,
                            tint = MiuixTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                        )
                    },
                    onClick = { treePicker.launch(null) }
                )
            }

            SmallTitle(text = "功能划分说明")
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(
                    icon = MiuixIcons.Layers,
                    title = "局外管理 vs 局内菜单",
                    summary = "本页集中管理游戏外资源与数据（存档、Phira 音符包、全游戏章节与谱面）；局内打歌功能全部保留在游戏内菜单。"
                )
            }
        }
    )
}

@Composable
fun SubFeatureScaffold(
    title: String,
    isWide: Boolean,
    onBack: () -> Unit,
    content: @Composable () -> Unit
) {
    val scrollBehavior = MiuixScrollBehavior(rememberTopAppBarState())
    val backdrop = rememberBlurBackdropCompat()
    Scaffold(
        topBar = {
            BlurredBarSurface(backdrop = backdrop) {
                SmallTopAppBar(
                    title = title,
                    scrollBehavior = scrollBehavior,
                    color = Color.Transparent,
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = MiuixIcons.Back,
                                contentDescription = "返回",
                                tint = MiuixTheme.colorScheme.onSurface
                            )
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .captureBlurBackdrop(backdrop)
                .scrollEndHaptic()
                .overScrollVertical()
                .nestedScroll(scrollBehavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = if (isWide) 20.dp else 14.dp,
                end = if (isWide) 20.dp else 14.dp,
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 36.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { content() }
        }
    }
}

/* ============================================================================
 * Sub-page: Phira Format Note Skins (自制音符皮肤)
 * Pure Phira .zip Respack workflow: Import / Switch Active (full pack) / Rename / Delete
 * with REAL decoded sprite preview (click/drag/flick/hold.png) — zero fake rectangles!
 * ============================================================================ */

@Composable
fun PhigrosNoteSkinsScreen(
    isWide: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var reloadTick by remember { mutableIntStateOf(0) }
    var packs by remember { mutableStateOf<List<PhiraRespackItem>>(emptyList()) }
    // Strict preview vs applied separation: tapping list ONLY previews; "保存并应用" writes to game!
    var appliedId by remember { mutableStateOf(PhiraRespackStore.getAppliedGameId(context)) }
    var selectedId by remember { mutableStateOf(appliedId) }
    var manageTarget by remember { mutableStateOf<PhiraRespackItem?>(null) }
    var renameText by remember { mutableStateOf("") }

    LaunchedEffect(reloadTick) {
        val loaded = withContext(Dispatchers.IO) { PhiraRespackStore.loadAll(context) }
        packs = loaded
        val curApplied = PhiraRespackStore.getAppliedGameId(context)
        appliedId = curApplied
        if (selectedId != PhiraRespackStore.DEFAULT_ID && loaded.none { it.id == selectedId }) {
            selectedId = curApplied
        }
    }

    val activePack = packs.firstOrNull { it.id == selectedId }
    val appliedPack = packs.firstOrNull { it.id == appliedId }
    val hasPendingSkinChange = selectedId != appliedId

    val importZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val imported = PhiraRespackStore.importZip(context, uri)
                withContext(Dispatchers.Main) {
                    selectedId = imported.id
                    reloadTick++
                    Toast.makeText(context, "已导入「${imported.name}」，请确认预览后点「保存并应用」", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    SubFeatureScaffold(title = "自制音符皮肤", isWide = isWide, onBack = onBack) {
        AdaptiveTwoPaneContent(
            isWide = isWide,
            leftColumn = {
                SmallTitle(text = "动态下落预览（Phira 格式 · 整包应用）")
                Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Real 60/120fps animated falling-note + HitFX preview stage!
                        PhiraNotePreviewStage(activePack = activePack)

                        if (activePack == null) {
                            Text(
                                text = "当前使用：Phigros 原版默认音符",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "导入标准 Phira 音符包（.zip，含 info.yml、click/drag/flick/hold.png、hit_fx.png 及音效）后，选中即整包全量应用并在上方舞台实时播放真贴图与打击光效。",
                                fontSize = 12.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        } else {
                            Text(
                                text = "${activePack.name} · ${activePack.author}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = MiuixTheme.colorScheme.onSurface
                            )
                            if (activePack.description.isNotBlank()) {
                                Text(
                                    text = activePack.description,
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                            if (activePack.detectedAssets.isNotEmpty()) {
                                Text(
                                    text = "已识别资源（整包生效 · HitFX ${activePack.hitFxCols}×${activePack.hitFxRows}）：${activePack.detectedAssets.joinToString(" · ")}",
                                    fontSize = 11.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                                )
                            }
                        }

                        Text(
                            text = if (hasPendingSkinChange) {
                                "状态：正在预览「${activePack?.name ?: "Phigros 原版默认"}」（尚未保存，当前游戏生效：${appliedPack?.name ?: "Phigros 原版默认"}）"
                            } else {
                                "状态：当前已应用到游戏（${appliedPack?.name ?: "Phigros 原版默认"}）"
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (hasPendingSkinChange) Color(0xFFFF9800) else Color(0xFF28C76F)
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextButton(
                                text = "导入音符包 (.zip)",
                                modifier = Modifier.weight(1f),
                                onClick = { importZipLauncher.launch(arrayOf("application/zip", "*/*")) }
                            )
                            TextButton(
                                text = if (hasPendingSkinChange) "保存并应用*" else "保存并应用",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    val err = PhiraRespackStore.setActiveId(context, selectedId)
                                    if (err != null) {
                                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                                    } else {
                                        appliedId = selectedId
                                        val label = activePack?.name ?: "Phigros 原版默认"
                                        Toast.makeText(context, "已保存并应用「$label」，重启游戏或重新进曲生效", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        }
                    }
                }
            },
            rightColumn = {
                SmallTitle(text = "音符包列表（共 ${packs.size + 1} 项）")
                Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                    SuperRadioButton(
                        title = "Phigros 原版默认" + if (appliedId == PhiraRespackStore.DEFAULT_ID) "（已应用）" else "",
                        summary = "使用游戏内置原版音符贴图与打击音效（选中仅预览，点保存并应用才生效）",
                        selected = selectedId == PhiraRespackStore.DEFAULT_ID,
                        onClick = {
                            selectedId = PhiraRespackStore.DEFAULT_ID
                        }
                    )
                    packs.forEach { pack ->
                        SuperRadioButton(
                            title = pack.name + if (appliedId == pack.id) "（已应用）" else "",
                            summary = "作者：${pack.author} · ${pack.detectedAssets.size} 个已识别资源",
                            selected = selectedId == pack.id,
                            onClick = {
                                selectedId = pack.id
                            },
                            endActions = {
                                IconButton(
                                    onClick = {
                                        renameText = pack.name
                                        manageTarget = pack
                                    }
                                ) {
                                    Icon(
                                        imageVector = MiuixIcons.Edit,
                                        contentDescription = "管理音符包",
                                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        )
                    }
                }

                SmallTitle(text = "缓存与格式说明")
                Card(modifier = Modifier.fillMaxWidth()) {
                    InfoRow(
                        icon = MiuixIcons.Info,
                        title = "贴图 LRU 缓存 + 整包应用",
                        summary = "音符包导入时自动解压至本地并进入内存 LruCache，切换与实时预览零卡顿；选中即整包生效，点右侧编辑可重命名或删除。"
                    )
                }
            }
        )
    }

    val target = manageTarget
    WindowDialog(
        show = target != null,
        title = "管理音符包",
        summary = if (target != null) "源文件：${target.fileName}\n包含资源：${target.detectedAssets.joinToString(", ").ifEmpty { "常规压缩包" }}" else "",
        onDismissRequest = { manageTarget = null }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextField(
                value = renameText,
                onValueChange = { renameText = it },
                label = "音符包显示名称",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextButton(
                    text = "删除此音符包",
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (target != null) {
                            val err = PhiraRespackStore.delete(context, target.id)
                            manageTarget = null
                            reloadTick++
                            Toast.makeText(context, err ?: "已删除「${target.name}」", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                TextButton(
                    text = "保存名称",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (target != null) {
                            val err = PhiraRespackStore.rename(context, target.id, renameText)
                            manageTarget = null
                            reloadTick++
                            Toast.makeText(context, err ?: "已更新名称", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
            }
        }
    }
}

/* ============================================================================
 * Sub-page: Chapters & Charts Manager (章节与谱面管理)
 * Manages BOTH Custom Chapters AND Built-in Phigros Chapters + Phira (.pez/.zip) charts
 * ============================================================================ */

@Composable
fun PhigrosChaptersScreen(
    isWide: Boolean,
    onBack: () -> Unit,
    onOpenChapter: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var reloadTick by remember { mutableIntStateOf(0) }
    var loadingCatalog by remember { mutableStateOf(ModuleCacheHub.getMemoryCatalogOrNull() == null) }
    var chapters by remember { mutableStateOf(if (ModuleCacheHub.getMemoryCatalogOrNull() != null) ChapterLibraryStore.loadMerged(context) else emptyList()) }
    var hasPendingApply by remember { mutableStateOf(ChapterLibraryStore.hasUnappliedChanges(context)) }
    var applyingBundle by remember { mutableStateOf(false) }
    var applyResult by remember { mutableStateOf<String?>(null) }
    var filterMode by remember { mutableIntStateOf(0) } // 0=全部, 1=自制章节, 2=游戏内置章节
    var searchQuery by remember { mutableStateOf("") }

    var showCreateDialog by remember { mutableStateOf(false) }
    var newChapterName by remember { mutableStateOf("") }
    var newChapterSub by remember { mutableStateOf("") }
    var newChapterCoverUri by remember { mutableStateOf<Uri?>(null) }
    var pendingImportChartUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(reloadTick) {
        if (reloadTick > 0 || chapters.isEmpty()) {
            loadingCatalog = chapters.isEmpty()
            val loaded = withContext(Dispatchers.IO) { ChapterLibraryStore.loadMerged(context, forceRefreshGame = false) }
            chapters = loaded
            loadingCatalog = false
        }
        hasPendingApply = ChapterLibraryStore.hasUnappliedChanges(context)
    }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) newChapterCoverUri = uri
    }

    val quickChartPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportChartUri = uri
    }

    val filtered = chapters.filter { ch ->
        val matchKind = when (filterMode) {
            1 -> !ch.builtIn
            2 -> ch.builtIn
            else -> true
        }
        val q = searchQuery.trim()
        val matchSearch = q.isEmpty()
            || ch.name.contains(q, ignoreCase = true)
            || ch.subtitle.contains(q, ignoreCase = true)
            || ch.charts.any { it.title.contains(q, ignoreCase = true) }
        matchKind && matchSearch
    }

    val customChapters = filtered.filter { !it.builtIn }
    val builtInChapters = filtered.filter { it.builtIn }

    SubFeatureScaffold(title = "章节与谱面管理", isWide = isWide, onBack = onBack) {
        AdaptiveTwoPaneContent(
            isWide = isWide,
            leftColumn = {
                SmallTitle(text = "快速操作与筛选")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            TextButton(
                                text = "新建自制章节",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    newChapterName = ""
                                    newChapterSub = ""
                                    newChapterCoverUri = null
                                    showCreateDialog = true
                                }
                            )
                            TextButton(
                                text = "导入 Phira 谱面",
                                modifier = Modifier.weight(1f),
                                onClick = { quickChartPicker.launch(arrayOf("application/zip", "*/*")) }
                            )
                        }
                        TextButton(
                            text = when {
                                applyingBundle -> "正在保存并应用到游戏…"
                                hasPendingApply -> "保存并应用到游戏*（有未保存修改）"
                                else -> "保存并应用到游戏"
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (applyingBundle) return@TextButton
                                applyingBundle = true
                                scope.launch(Dispatchers.IO) {
                                    val msg = try {
                                        val (cCh, cChart, eBuiltIn) = PhiraChartBundleBuilder.buildAndCommitAppliedBundle(context)
                                        hasPendingApply = false
                                        "已保存并应用：$cCh 个自制章节、$cChart 首自制谱、$eBuiltIn 处内置修改。重启游戏即可见。"
                                    } catch (t: Throwable) {
                                        "保存应用失败：${t.message}"
                                    }
                                    withContext(Dispatchers.Main) {
                                        applyingBundle = false
                                        applyResult = msg
                                    }
                                }
                            }
                        )
                        WindowDialog(
                            show = applyResult != null,
                            title = if (applyResult?.startsWith("已保存") == true) "保存完成" else "保存失败",
                            summary = applyResult ?: "",
                            onDismissRequest = { applyResult = null }
                        ) {
                            TextButton(
                                text = "知道了",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { applyResult = null }
                            )
                        }
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            label = "搜索章节名或谱面名",
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("全部章节", "自制章节", "游戏内置章节").forEachIndexed { idx, label ->
                                val picked = filterMode == idx
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (picked) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.surfaceVariant)
                                        .clickable { filterMode = idx }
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
                    }
                }

                if (filterMode != 2) {
                    SmallTitle(text = "自制章节（${customChapters.size} 个）")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        if (customChapters.isEmpty()) {
                            InfoRow(
                                icon = MiuixIcons.Playlist,
                                title = "还没有自制章节",
                                summary = "点击上方「新建自制章节」自定义章节名称、简介与封面，再往里面导入 Phira 格式自制谱（.pez / .zip）或添加游戏内置曲目。"
                            )
                        } else {
                            customChapters.forEach { ch ->
                                ChapterSummaryRow(ch = ch, onClick = { onOpenChapter(ch.id) })
                            }
                        }
                    }
                }
            },
            rightColumn = {
                if (filterMode != 1) {
                    val totalBuiltInSongs = builtInChapters.sumOf { it.charts.size }
                    SmallTitle(
                        text = if (loadingCatalog) "正在从本机 Phigros APK 动态提取章节与曲库…"
                        else "游戏内置章节（${builtInChapters.size} 章 · $totalBuiltInSongs 首 · 动态提取）"
                    )
                    Card(modifier = Modifier.fillMaxWidth()) {
                        if (loadingCatalog) {
                            InfoRow(
                                icon = MiuixIcons.Music,
                                title = "正在实时提取游戏数据…",
                                summary = "首次加载正从已安装的 Phigros APK 解析完整章节与全部曲目，解析后将自动写入本地缓存。"
                            )
                        } else if (builtInChapters.isEmpty()) {
                            InfoRow(
                                icon = MiuixIcons.Info,
                                title = "未检测到已安装的 Phigros",
                                summary = "请确认已安装 Phigros，或在「调试」页点击「刷新游戏数据与缓存」重新提取。"
                            )
                        } else {
                            builtInChapters.forEach { ch ->
                                ChapterSummaryRow(ch = ch, onClick = { onOpenChapter(ch.id) })
                            }
                        }
                    }
                } else {
                    SmallTitle(text = "说明")
                    Card(modifier = Modifier.fillMaxWidth()) {
                        InfoRow(
                            icon = MiuixIcons.Info,
                            title = "整游戏章节与谱面统一管理",
                            summary = "点击任意自制章节或游戏内置章节，均可进入详情页管理该章节的名称/封面、直接导入 Phira 自制谱（.pez/.zip）、从 4.1.0 内置曲库增选曲目，或隐藏/移除不需要的曲目。"
                        )
                    }
                }
            }
        )
    }

    // Dialog: Create Custom Chapter
    val screenH = LocalConfiguration.current.screenHeightDp
    val dialogMaxH = (screenH.dp - 210.dp).coerceIn(140.dp, 440.dp)
    val dialogInsideMargin = if (screenH < 560) DpSize(20.dp, 16.dp) else DialogDefaults.insideMargin
    WindowDialog(
        show = showCreateDialog,
        title = "新建自制章节",
        summary = "设置章节名称、简介和可选封面。",
        insideMargin = dialogInsideMargin,
        onDismissRequest = { showCreateDialog = false }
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
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextField(
                    value = newChapterName,
                    onValueChange = { newChapterName = it },
                    label = "章节名称（如：我的自制精选）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextField(
                    value = newChapterSub,
                    onValueChange = { newChapterSub = it },
                    label = "章节简介（选填）",
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    text = if (newChapterCoverUri != null) "已选封面图（点击更换）" else "选择章节封面图（选填）",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { coverPicker.launch(arrayOf("image/*")) }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { showCreateDialog = false })
                TextButton(
                    text = "创建章节",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        if (newChapterName.trim().isEmpty()) {
                            Toast.makeText(context, "请输入章节名称", Toast.LENGTH_SHORT).show()
                        } else {
                            val created = ChapterLibraryStore.createCustomChapter(context, newChapterName, newChapterSub, newChapterCoverUri)
                            showCreateDialog = false
                            reloadTick++
                            Toast.makeText(context, "已创建章节「${created.name}」", Toast.LENGTH_SHORT).show()
                            onOpenChapter(created.id)
                        }
                    }
                )
            }
        }
    }

    // Dialog: Choose target chapter for quick-imported Phira chart
    val importUri = pendingImportChartUri
    WindowDialog(
        show = importUri != null,
        title = "选择要放入的章节",
        summary = if (importUri != null) "文件：${StoragePermissionHelper.queryDisplayName(context, importUri)}" else "",
        insideMargin = dialogInsideMargin,
        onDismissRequest = { pendingImportChartUri = null }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = dialogMaxH),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                chapters.take(8).forEach { ch ->
                    SuperArrow(
                        title = ch.name,
                        summary = if (ch.builtIn) "游戏内置章节 · ${ch.charts.size} 首" else "自制章节 · ${ch.charts.size} 首",
                        onClick = {
                            val u = importUri ?: return@SuperArrow
                            pendingImportChartUri = null
                            scope.launch(Dispatchers.IO) {
                                try {
                                    val (added, err) = ChapterLibraryStore.importPhiraChart(context, u, ch.id)
                                    withContext(Dispatchers.Main) {
                                        reloadTick++
                                        Toast.makeText(context, err ?: "已导入「${added?.title}」到「${ch.name}」", Toast.LENGTH_SHORT).show()
                                    }
                                } catch (t: Throwable) {
                                    withContext(Dispatchers.Main) {
                                        Toast.makeText(context, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }
                    )
                }
            }
            TextButton(text = "取消", modifier = Modifier.fillMaxWidth(), onClick = { pendingImportChartUri = null })
        }
    }
}

@Composable
private fun ChapterSummaryRow(ch: ManagedChapter, onClick: () -> Unit) {
    val activeCount = ch.charts.count { !it.hidden }
    val hiddenCount = ch.charts.count { it.hidden }
    val customCount = ch.charts.count { !it.builtIn }
    val countDesc = when {
        ch.charts.isEmpty() -> "暂无谱面 · 点此添加"
        hiddenCount > 0 && customCount > 0 -> "$activeCount 首显示（+$customCount 自制 / -$hiddenCount 隐藏）"
        customCount > 0 && ch.builtIn -> "$activeCount 首显示（含 $customCount 首新增自制谱）"
        hiddenCount > 0 -> "$activeCount 首显示（已隐藏 $hiddenCount 首）"
        else -> "$activeCount 首谱面"
    }
    val thumb = remember(ch.coverPath) { decodeThumb(ch.coverPath) }

    SuperArrow(
        title = ch.name,
        summary = "$countDesc · ${ch.subtitle}",
        startAction = {
            if (thumb != null) {
                Image(
                    bitmap = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .padding(end = 14.dp)
                        .size(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                )
            } else {
                Icon(
                    imageVector = if (ch.builtIn) MiuixIcons.Music else MiuixIcons.Playlist,
                    contentDescription = null,
                    tint = if (ch.builtIn) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.primary,
                    modifier = Modifier.padding(end = 14.dp).size(22.dp)
                )
            }
        },
        onClick = onClick
    )
}

/* ============================================================================
 * Level-3 Sub-page: Single Chapter Detail & Chart Editor (章节详情与谱面编排)
 * ============================================================================ */

@Composable
fun PhigrosChapterDetailScreen(
    chapterId: String,
    isWide: Boolean,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var reloadTick by remember { mutableIntStateOf(0) }
    var allChapters by remember { mutableStateOf(ChapterLibraryStore.loadMerged(context)) }
    var builtInPool by remember { mutableStateOf<List<ExtractedSong>>(emptyList()) }
    var applyingDetail by remember { mutableStateOf(false) }
    var detailPendingApply by remember { mutableStateOf(ChapterLibraryStore.hasUnappliedChanges(context)) }
    var detailApplyResult by remember { mutableStateOf<String?>(null) }

    var showEditChapterDialog by remember { mutableStateOf(false) }
    var editChName by remember { mutableStateOf("") }
    var editChSub by remember { mutableStateOf("") }
    var editChCoverUri by remember { mutableStateOf<Uri?>(null) }

    var showAddBuiltInDialog by remember { mutableStateOf(false) }
    var builtInSearch by remember { mutableStateOf("") }

    var selectedChart by remember { mutableStateOf<ManagedChart?>(null) }
    var editChartTitle by remember { mutableStateOf("") }
    var editChartComposer by remember { mutableStateOf("") }

    var editingDiffSlot by remember { mutableStateOf<ChartDifficultySlot?>(null) }
    var editDiffLabel by remember { mutableStateOf("IN") }
    var editDiffValueText by remember { mutableStateOf("15.0") }
    var editDiffCharter by remember { mutableStateOf("") }
    var editDiffPendingUri by remember { mutableStateOf<Uri?>(null) }

    var showAddDiffDialog by remember { mutableStateOf(false) }
    var addDiffLabel by remember { mutableStateOf("AT") }
    var addDiffValueText by remember { mutableStateOf("16.0") }
    var addDiffCharter by remember { mutableStateOf("") }
    var addDiffPendingUri by remember { mutableStateOf<Uri?>(null) }

    LaunchedEffect(reloadTick) {
        if (reloadTick > 0) {
            val loaded = withContext(Dispatchers.IO) { ChapterLibraryStore.loadMerged(context) }
            allChapters = loaded
            selectedChart = selectedChart?.let { prev ->
                loaded.firstOrNull { it.id == chapterId }?.charts?.firstOrNull { it.id == prev.id }
            }
            detailPendingApply = ChapterLibraryStore.hasUnappliedChanges(context)
        }
    }

    val chapter = allChapters.firstOrNull { it.id == chapterId }

    val importIntoChapterLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch(Dispatchers.IO) {
            try {
                val (added, err) = ChapterLibraryStore.importPhiraChart(context, uri, chapterId)
                withContext(Dispatchers.Main) {
                    reloadTick++
                    Toast.makeText(context, err ?: "已导入「${added?.title}」", Toast.LENGTH_SHORT).show()
                }
            } catch (t: Throwable) {
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, "导入失败：${t.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val editCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) editChCoverUri = uri
    }

    val editDiffFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) editDiffPendingUri = uri
    }

    val addDiffFilePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) addDiffPendingUri = uri
    }

    SubFeatureScaffold(title = chapter?.name ?: "章节详情", isWide = isWide, onBack = onBack) {
        if (chapter == null) {
            Card(modifier = Modifier.fillMaxWidth()) {
                InfoRow(icon = MiuixIcons.Info, title = "章节不存在", summary = "该章节可能已被删除。")
            }
            return@SubFeatureScaffold
        }

        val activeCount = chapter.charts.count { !it.hidden }
        val hiddenCount = chapter.charts.count { it.hidden }

        AdaptiveTwoPaneContent(
            isWide = isWide,
            leftColumn = {
                SmallTitle(text = if (chapter.builtIn) "游戏内置章节信息" else "自制章节信息")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            val coverBmp = remember(chapter.coverPath) { decodeThumb(chapter.coverPath) }
                            if (coverBmp != null) {
                                Image(
                                    bitmap = coverBmp,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(56.dp).clip(RoundedCornerShape(12.dp))
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(chapter.name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MiuixTheme.colorScheme.onSurface)
                                Text(chapter.subtitle.ifBlank { "暂无简介" }, fontSize = 13.sp, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                                Text("显示 $activeCount 首 · 已隐藏 $hiddenCount 首", fontSize = 12.sp, color = MiuixTheme.colorScheme.primary)
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                text = "导入 Phira 谱面",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.weight(1.1f),
                                onClick = { importIntoChapterLauncher.launch(arrayOf("application/zip", "*/*")) }
                            )
                            TextButton(
                                text = "添加内置曲",
                                modifier = Modifier.weight(0.9f),
                                onClick = {
                                    if (builtInPool.isEmpty()) {
                                        scope.launch(Dispatchers.IO) {
                                            val pool = ChapterLibraryStore.getAllExtractedSongs(context)
                                            withContext(Dispatchers.Main) {
                                                builtInPool = pool
                                                showAddBuiltInDialog = true
                                            }
                                        }
                                    } else {
                                        showAddBuiltInDialog = true
                                    }
                                }
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(
                                text = "编辑章节名称/封面",
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    editChName = chapter.name
                                    editChSub = chapter.subtitle
                                    editChCoverUri = null
                                    showEditChapterDialog = true
                                }
                            )
                            if (chapter.builtIn) {
                                TextButton(
                                    text = "还原默认",
                                    modifier = Modifier.weight(0.8f),
                                    onClick = {
                                        val err = ChapterLibraryStore.restoreBuiltInChapter(context, chapter.id)
                                        reloadTick++
                                        Toast.makeText(context, err ?: "已还原内置章节默认曲目", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            } else {
                                TextButton(
                                    text = "删除章节",
                                    modifier = Modifier.weight(0.8f),
                                    onClick = {
                                        val err = ChapterLibraryStore.deleteCustomChapter(context, chapter.id)
                                        Toast.makeText(context, err ?: "已删除章节「${chapter.name}」", Toast.LENGTH_SHORT).show()
                                        if (err == null) onBack()
                                    }
                                )
                            }
                        }

                        TextButton(
                            text = when {
                                applyingDetail -> "正在保存并应用到游戏…"
                                detailPendingApply -> "保存并应用到游戏*（有未保存修改）"
                                else -> "保存并应用到游戏"
                            },
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (applyingDetail) return@TextButton
                                applyingDetail = true
                                scope.launch(Dispatchers.IO) {
                                    val msg = try {
                                        val (cCh, cChart, eBuiltIn) = PhiraChartBundleBuilder.buildAndCommitAppliedBundle(context)
                                        detailPendingApply = false
                                        "已保存并应用：$cCh 个自制章节、$cChart 首自制谱、$eBuiltIn 处内置修改。重启游戏即可见。"
                                    } catch (t: Throwable) {
                                        "保存应用失败：${t.message}"
                                    }
                                    withContext(Dispatchers.Main) {
                                        applyingDetail = false
                                        detailApplyResult = msg
                                    }
                                }
                            }
                        )
                        WindowDialog(
                            show = detailApplyResult != null,
                            title = if (detailApplyResult?.startsWith("已保存") == true) "保存完成" else "保存失败",
                            summary = detailApplyResult ?: "",
                            onDismissRequest = { detailApplyResult = null }
                        ) {
                            TextButton(
                                text = "知道了",
                                colors = ButtonDefaults.textButtonColorsPrimary(),
                                modifier = Modifier.fillMaxWidth(),
                                onClick = { detailApplyResult = null }
                            )
                        }
                    }
                }
            },
            rightColumn = {
                SmallTitle(text = "本章节谱面列表（${chapter.charts.size} 首）")
                Card(modifier = Modifier.fillMaxWidth().animateContentSize(spring())) {
                    if (chapter.charts.isEmpty()) {
                        InfoRow(
                            icon = MiuixIcons.File,
                            title = "本章节暂无谱面",
                            summary = "点击「导入 Phira 谱面」直接选手机里的 .pez / .zip 文件，或点「添加内置曲」从 4.1.0 曲库挑选曲目加入本章节。"
                        )
                    } else {
                        chapter.charts.forEach { chart ->
                            val cThumb = remember(chart.coverPath) { decodeThumb(chart.coverPath) }
                            val tag = when {
                                chart.hidden -> "已隐藏"
                                chart.builtIn -> "内置"
                                else -> "Phira 自制"
                            }
                            val diffSummary = if (chart.builtIn) chart.level else ChapterLibraryStore.formatDiffSummary(chart)
                            val diffBadge = if (!chart.builtIn) {
                                val dc = ChapterLibraryStore.effectiveDifficulties(chart).size
                                if (dc > 1) " · ${dc}难度" else ""
                            } else ""
                            SuperArrow(
                                modifier = Modifier.alpha(if (chart.hidden) 0.48f else 1f),
                                title = chart.title,
                                summary = "[$tag$diffBadge] $diffSummary · ${chart.composer} / ${chart.charter}",
                                startAction = {
                                    if (cThumb != null) {
                                        Image(
                                            bitmap = cThumb,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .padding(end = 14.dp)
                                                .size(38.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (chart.builtIn) MiuixIcons.Music else MiuixIcons.File,
                                            contentDescription = null,
                                            tint = if (chart.builtIn) MiuixTheme.colorScheme.onSurface else MiuixTheme.colorScheme.primary,
                                            modifier = Modifier.padding(end = 14.dp).size(22.dp)
                                        )
                                    }
                                },
                                onClick = {
                                    editChartTitle = chart.title
                                    editChartComposer = chart.composer
                                    selectedChart = chart
                                }
                            )
                        }
                    }
                }
            }
        )
    }

    // Dialog: Edit Chapter Metadata
    val detailScreenH = LocalConfiguration.current.screenHeightDp
    val detailDialogMaxH = (detailScreenH.dp - 210.dp).coerceIn(140.dp, 440.dp)
    val detailInsideMargin = if (detailScreenH < 560) DpSize(20.dp, 16.dp) else DialogDefaults.insideMargin
    WindowDialog(
        show = showEditChapterDialog,
        title = "编辑章节信息",
        summary = "修改本章节的名称、简介或封面图。",
        insideMargin = detailInsideMargin,
        onDismissRequest = { showEditChapterDialog = false }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = detailDialogMaxH),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                TextField(value = editChName, onValueChange = { editChName = it }, label = "章节名称", singleLine = true, modifier = Modifier.fillMaxWidth())
                TextField(value = editChSub, onValueChange = { editChSub = it }, label = "章节简介", singleLine = true, modifier = Modifier.fillMaxWidth())
                TextButton(
                    text = if (editChCoverUri != null) "已选新封面（点击更换）" else "选择/更换章节封面图",
                    modifier = Modifier.fillMaxWidth(),
                    onClick = { editCoverPicker.launch(arrayOf("image/*")) }
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { showEditChapterDialog = false })
                TextButton(
                    text = "保存",
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val err = ChapterLibraryStore.updateChapterMeta(context, chapterId, editChName, editChSub, editChCoverUri)
                        showEditChapterDialog = false
                        reloadTick++
                        Toast.makeText(context, err ?: "章节信息已更新", Toast.LENGTH_SHORT).show()
                    }
                )
            }
        }
    }

    // Dialog: Pick Built-in Song from 4.1.0 Catalog to add to this chapter (full scrollable list)
    val existingBuiltInIds = remember(chapter?.charts) {
        chapter?.charts?.filter { it.builtIn }?.map { it.id }?.toSet() ?: emptySet()
    }
    WindowDialog(
        show = showAddBuiltInDialog,
        title = "添加 Phigros 内置曲目（共 ${builtInPool.size} 首）",
        onDismissRequest = { showAddBuiltInDialog = false }
    ) {
        val matches = remember(builtInPool, builtInSearch) {
            val q = builtInSearch.trim()
            if (q.isEmpty()) builtInPool
            else builtInPool.filter { s ->
                s.name.contains(q, ignoreCase = true) ||
                    s.composer.contains(q, ignoreCase = true) ||
                    s.songsId.contains(q, ignoreCase = true)
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TextField(
                value = builtInSearch,
                onValueChange = { builtInSearch = it },
                label = "搜索曲名 / 曲师（匹配 ${matches.size} 首，可滑动）",
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .height((detailScreenH.dp - 290.dp).coerceIn(100.dp, 300.dp))
                    .clip(RoundedCornerShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                    .overScrollVertical(),
                contentPadding = PaddingValues(vertical = 4.dp)
            ) {
                if (matches.isEmpty()) {
                    item {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 28.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "未找到匹配的内置曲目",
                                fontSize = 13.sp,
                                color = MiuixTheme.colorScheme.onSurfaceVariantSummary
                            )
                        }
                    }
                } else {
                    items(items = matches, key = { it.songsId }) { song ->
                        val alreadyIn = song.songsId in existingBuiltInIds
                        SuperArrow(
                            title = if (alreadyIn) "${song.name}（已在章节内）" else song.name,
                            summary = "${song.formatDiffSummary()} · ${song.composer}",
                            modifier = Modifier.alpha(if (alreadyIn) 0.55f else 1f),
                            onClick = {
                                if (alreadyIn) {
                                    Toast.makeText(context, "「${song.name}」已在当前章节中", Toast.LENGTH_SHORT).show()
                                } else {
                                    val err = ChapterLibraryStore.addBuiltInSongToChapter(context, chapterId, song)
                                    reloadTick++
                                    Toast.makeText(context, err ?: "已添加「${song.name}」", Toast.LENGTH_SHORT).show()
                                }
                            }
                        )
                    }
                }
            }
            TextButton(
                text = "完成",
                colors = ButtonDefaults.textButtonColorsPrimary(),
                modifier = Modifier.fillMaxWidth(),
                onClick = { showAddBuiltInDialog = false }
            )
        }
    }

    // Dialog: Manage Single Chart inside Chapter (Metadata + Multi-Difficulty Slots)
    val chart = selectedChart
    WindowDialog(
        show = chart != null,
        title = chart?.title ?: "",
        summary = if (chart != null) "来源：${chart.fileName}\n类型：${if (chart.builtIn) "游戏内置曲目" else "Phira 自制谱"}" else "",
        onDismissRequest = { selectedChart = null }
    ) {
        if (chart != null) {
            val diffs = remember(chart) { ChapterLibraryStore.effectiveDifficulties(chart) }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = detailDialogMaxH)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!chart.builtIn) {
                    TextField(value = editChartTitle, onValueChange = { editChartTitle = it }, label = "曲名", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextField(value = editChartComposer, onValueChange = { editChartComposer = it }, label = "曲师", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(
                        text = "保存曲目信息",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            val err = ChapterLibraryStore.updateCustomChartMeta(
                                context,
                                chapterId,
                                chart.id,
                                editChartTitle,
                                editChartComposer,
                                chart.charter,
                                ChapterLibraryStore.formatDiffSummary(chart)
                            )
                            reloadTick++
                            Toast.makeText(context, err ?: "已保存曲目信息", Toast.LENGTH_SHORT).show()
                        }
                    )

                    Text(
                        text = "难度管理（${diffs.size}/4）",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                    diffs.forEach { slot ->
                        val fileTag = if (slot.chartFilePath.isNotBlank()) slot.fileName.ifBlank { "独立谱面" } else "主谱面包"
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(MiuixTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .clickable {
                                    editDiffLabel = slot.label
                                    editDiffValueText = String.format(Locale.US, "%.1f", slot.difficulty)
                                    editDiffCharter = slot.charter
                                    editDiffPendingUri = null
                                    editingDiffSlot = slot
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    "${slot.label} Lv.${String.format(Locale.US, "%.1f", slot.difficulty)}",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MiuixTheme.colorScheme.onSurface
                                )
                                Text(
                                    "${slot.charter} · $fileTag",
                                    fontSize = 12.sp,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                "编辑/换谱",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                color = MiuixTheme.colorScheme.primary
                            )
                        }
                    }
                    if (diffs.size < 4) {
                        TextButton(
                            text = "+ 添加新难度",
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                val used = diffs.map { it.label.uppercase(Locale.US) }.toSet()
                                addDiffLabel = listOf("IN", "HD", "AT", "EZ").firstOrNull { it !in used } ?: "AT"
                                addDiffValueText = when (addDiffLabel) {
                                    "EZ" -> "6.0"
                                    "HD" -> "11.0"
                                    "IN" -> "15.0"
                                    else -> "16.0"
                                }
                                addDiffCharter = chart.charter
                                addDiffPendingUri = null
                                showAddDiffDialog = true
                            }
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(
                        text = if (chart.hidden) "恢复显示" else "隐藏此曲",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val err = ChapterLibraryStore.toggleHideChart(context, chapterId, chart)
                            selectedChart = null
                            reloadTick++
                            if (err != null) Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                        }
                    )
                    TextButton(
                        text = "从此章节移除",
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val err = ChapterLibraryStore.removeChartFromChapter(context, chapterId, chart)
                            selectedChart = null
                            reloadTick++
                            Toast.makeText(context, err ?: "已移出本章节", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }

    // Dialog: Edit or Replace Chart File for an existing Difficulty Slot
    val activeSlot = editingDiffSlot
    WindowDialog(
        show = activeSlot != null && chart != null,
        title = "编辑难度 · ${activeSlot?.label ?: ""}",
        summary = "可调整难度标签、定数、谱师，或更换谱面文件。",
        insideMargin = detailInsideMargin,
        onDismissRequest = { editingDiffSlot = null }
    ) {
        if (activeSlot != null && chart != null) {
            val totalDiffs = remember(chart) { ChapterLibraryStore.effectiveDifficulties(chart).size }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = detailDialogMaxH),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("EZ", "HD", "IN", "AT").forEach { lbl ->
                            TextButton(
                                text = lbl,
                                colors = if (editDiffLabel == lbl) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                modifier = Modifier.weight(1f),
                                onClick = { editDiffLabel = lbl }
                            )
                        }
                    }
                    TextField(value = editDiffValueText, onValueChange = { editDiffValueText = it }, label = "定数（如 15.6）", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextField(value = editDiffCharter, onValueChange = { editDiffCharter = it }, label = "谱师", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(
                        text = if (editDiffPendingUri != null) "已选新谱面（点击更换）" else "导入/更换此难度谱面 (.json/.pez/.zip)",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { editDiffFilePicker.launch(arrayOf("*/*")) }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (totalDiffs > 1) {
                        TextButton(
                            text = "删除难度",
                            modifier = Modifier.weight(1f),
                            onClick = {
                                val err = ChapterLibraryStore.removeChartDifficulty(context, chapterId, chart.id, activeSlot.id)
                                editingDiffSlot = null
                                reloadTick++
                                Toast.makeText(context, err ?: "已删除难度", Toast.LENGTH_SHORT).show()
                            }
                        )
                    } else {
                        TextButton(
                            text = "取消",
                            modifier = Modifier.weight(1f),
                            onClick = { editingDiffSlot = null }
                        )
                    }
                    TextButton(
                        text = "保存修改",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val diffVal = editDiffValueText.trim().toFloatOrNull() ?: activeSlot.difficulty
                            val err = ChapterLibraryStore.updateChartDifficulty(
                                context,
                                chapterId,
                                chart.id,
                                activeSlot.id,
                                editDiffLabel,
                                diffVal,
                                editDiffCharter,
                                editDiffPendingUri
                            )
                            editingDiffSlot = null
                            reloadTick++
                            Toast.makeText(context, err ?: "难度信息已保存（请点「保存并应用到游戏」）", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }

    // Dialog: Add a New Difficulty Slot to the Custom Song
    WindowDialog(
        show = showAddDiffDialog && chart != null,
        title = "添加新难度",
        summary = "最多支持 4 个难度（EZ / HD / IN / AT）。",
        insideMargin = detailInsideMargin,
        onDismissRequest = { showAddDiffDialog = false }
    ) {
        if (chart != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = detailDialogMaxH),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("EZ", "HD", "IN", "AT").forEach { lbl ->
                            TextButton(
                                text = lbl,
                                colors = if (addDiffLabel == lbl) ButtonDefaults.textButtonColorsPrimary() else ButtonDefaults.textButtonColors(),
                                modifier = Modifier.weight(1f),
                                onClick = { addDiffLabel = lbl }
                            )
                        }
                    }
                    TextField(value = addDiffValueText, onValueChange = { addDiffValueText = it }, label = "定数（如 16.2）", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextField(value = addDiffCharter, onValueChange = { addDiffCharter = it }, label = "谱师", singleLine = true, modifier = Modifier.fillMaxWidth())
                    TextButton(
                        text = if (addDiffPendingUri != null) "已选谱面文件（点击更换）" else "选择谱面文件 (.json/.pez/.zip，可选)",
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { addDiffFilePicker.launch(arrayOf("*/*")) }
                    )
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextButton(text = "取消", modifier = Modifier.weight(1f), onClick = { showAddDiffDialog = false })
                    TextButton(
                        text = "确认添加",
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            val diffVal = addDiffValueText.trim().toFloatOrNull() ?: 15.0f
                            val err = ChapterLibraryStore.addChartDifficulty(
                                context,
                                chapterId,
                                chart.id,
                                addDiffLabel,
                                diffVal,
                                addDiffCharter,
                                addDiffPendingUri
                            )
                            showAddDiffDialog = false
                            reloadTick++
                            Toast.makeText(context, err ?: "已添加难度（请点「保存并应用到游戏」）", Toast.LENGTH_SHORT).show()
                        }
                    )
                }
            }
        }
    }
}

private fun decodeThumb(path: String): ImageBitmap? {
    if (path.isBlank()) return null
    return ModuleCacheHub.getOrDecodeBitmap(path, sampleSize = 2)?.asImageBitmap()
}
