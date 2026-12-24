# Phigros 离线直装修改版 · v2.0.6（4.2.0 arm64）

面向 **Phigros 4.2.0（Build 163, `arm64-v8a`）** 的**免 Root、独立共存离线直装修改版**。采用与 [Phigros Next](https://github.com/yskzctx/phigros-next) 同源的 MIUIX 液态玻璃控制端与原生 ARM64 Hook 引擎，内嵌进独立包名 `com.PigeonGames.Phigros.offline`，断网隔离运行且不覆盖官服本地存档。

---

## v2.0.6 更新内容

- **自动游玩引擎重写为「真实触摸代打」**：引擎不再自己造判定，只决定**手指何时落下**。判定由游戏自己的 `ClickControl.Judge` / `DragControl.Judge` / `FlickControl.Judge` / `HoldControl.Judge` 用**真实关卡时钟**完成，命中粒子、长条拖尾、命中音效、Early/Late 计数与分数全部由游戏产生，四者不可能再互相矛盾。
- **修复「全 AP 却出现 Bad」**：旧引擎在 `perfect_hook` 里直接调用 `bad_original()`，Bad 与「是否按早」毫无关系。现在只有手指真的落在 Good 窗口之外才会判成 Bad——这正是正常游玩里 Bad 的唯一来源。
- **彻底移除时钟篡改与强制改判**：删掉关卡时钟（`progress+0x90`）写入与强制改判通路；判定窗口直接取自游戏的 `PerfectTimeRange` / `GoodTimeRange` / `BadTimeRange`。
- **自定义判定规则改为「落点」而非「改判」**：16 条区段 / 特定音符规则照旧，语义变为「让手指按早或按晚到对应判定带」，`Miss` 规则完全不按、由游戏自然判 Miss。
- **版本对齐**：About、设备诊断与游戏内状态栏统一显示离线版 `v2.0.6 (Build 165)`，并单独标注目标游戏 `Phigros 4.2.0 (Build 163)`。

> 说明：与模块版 v1.0.6 同源，native 引擎完全一致；无真机可测环境（`adb` 无连接设备），行为验证以反汇编核对与逻辑推演为准。

## v2.0.5 更新内容

- **内置 Phigros 4.2.0 (Build 163)**：重新推导玩法钩子与皮肤 / 自制章节引擎的全部偏移（`ScoreControl` / `LevelResultInfo` 等字段布局经核验与 4.1.0 一致），原生引擎与曲库 / 收藏品数据全面适配 4.2.0。
- **曲库适配 4.2.0**：新增 `Rizline` 精选集章节与 `Written Lines` / `Pierrot Fixer` / `Never Say Goodbye` 三首新曲（共 10 张新谱），全量曲库更新至 **1082 张谱面**。
- **收藏品库适配 4.2.0**：全解锁 / 全 AP 模板补齐新曲绘解锁；经对游戏 `level0` 解锁表与 `catalog.json` 逐字节核验，4.2.0 未新增收藏品 / 头像 / 章节解锁旗标，原有 320 收藏品、109 头像保持不变。
- **版本对齐**：About、设备诊断与游戏内状态栏统一显示离线版 `v2.0.5 (Build 164)`，并单独标注目标游戏 `Phigros 4.2.0 (Build 163)`。

## v2.0.4 更新内容

- **同步渐进式分数保底护航（同 Phigros Next v1.0.4）**：在目标分上方 `min(30% × 剩余分, 200000)` 缓冲带内按二次曲线软救；高于缓冲带零干预、软救中 Good 保持 Good、仅在理论上限跌破保底时才 100% 硬救，避免低保底分误触发成 FC 保护。
- **保底滑块扩展与版本对齐**：游戏内分数保底滑块范围扩展至 `0~1000000`（步长 `5000`），并统一 About、设备诊断与游戏内状态栏显示为离线版 `v2.0.4 (Build 163)`。

## v2.0.3 更新内容

- **修复自制谱长条判定特效过密**：Phigros 4.1.0 的 Hold 判定特效节奏由判定线 `bpm` 决定（`HoldControl.NoteMove` 里 `60 / bpm × 0.5`，即每 `30 / bpm` 秒生成一次拖尾粒子）。转换器此前写入的是 `bpm × 4`，间隔被缩短到四分之一，自制谱的长条拖尾因此比官谱密约 4 倍。现在写入真实 bpm（限幅 30~240，与官谱实测 100~210 一致），并提升转换缓存版本号使旧缓存自动重建。
- **修复「分数保底」兜不住目标分**：旧逻辑把保底分当成「每个音符的比例」估算，且忽略了 `100000 × maxCombo / N` 的连击项，结算分数仍可能低于设定值。现在按 Phigros 真实公式 `900000 × acc + 100000 × maxCombo / N` 判断：手里的 Perfect 不够托住保底时才把 Bad/Miss 救成 Perfect，够了就只救成 Good，必要时也允许 Good 升 Perfect。保底不可达时取理论最优，不假称达标。
- **修复 FC 保护反而不 FC**：旧实现用「本次判定之前」的快照恢复 `is_fc`，一旦整局都是被救回来的 Bad/Miss，标志位会一直为 0。现在 FC / Phi 线直接由判定计数推导（蓝线 = 无 Bad 且无 Miss，金线 = 全 Perfect），与结算页口径一致，同时补上 `maxCombo` 快照用于恢复连击。
- **修复「判定规则选 Good 时永远判晚」**：普通 Good 的偏移原先硬编码为 `+0.12s`。现在改为独立随机流上的 50/50 早晚（早/晚 Good 规则仍固定方向），并按音符缓存方向，保证实际命中与记录的 Early/Late 一致；该随机流与「随机位置」规则所用的随机数完全隔离。

## v2.0.2 更新内容

- **修复判定规则「保存后消失」**：在游戏内浮窗添加的自定义判定规则，之前只写进了游戏进程的私有配置，重新读取时没有同步回来，导致规则看不见（但实际仍然生效），并且再添加一条保存会覆盖掉原有的规则。现在判定规则与其它游戏内设置一样会被正确读取与合并。
- **修复游戏内偶发卡死**：游戏主线程与后台同步线程共用一把锁，而主线程在持锁状态下创建 Unity 纹理与精灵（耗时操作），会被后台线程阻塞。现在改为「锁内只读取数据、锁外创建 Unity 对象」，主线程不再等待后台锁。
- **降低内存峰值**：开启 `largeHeap`，放宽 256 MB 的 Java 堆上限。
- **界面修复**：更新日志弹窗在横屏下同样会出现按钮被裁切的问题，现已与免责声明弹窗一并改为按屏幕高度自适应。

## v2.0.1 更新内容

- **自制谱进入不再卡顿**：音频在「保存并应用到游戏」时预先解码并缓存，进游戏直接读取，不再在游戏主线程上解码。代价是占用空间增大约 6 倍（每首约 20–50 MB）。
- **自制章节与自制谱加载更稳定**：修复启动时同步晚于游戏初始化、导致自制章节偶尔不显示的问题。
- **同步更可靠**：应用包解压改为先写临时目录、校验完整后再替换；同步失败不再破坏已有数据，并会自动重试。
- **「保存并应用到游戏」更快**：谱面转换结果按源文件缓存，源文件未变时不再重复转换；完成后弹窗明确提示保存完成或失败。
- **界面修复**：修复横屏或模拟器上首次启动的免责声明按钮被裁切、无法点击的问题。

> 已知限制：物量极高的自制谱（如 25 万物量）仍无法正常游玩，卡在游戏自身的谱面解析环节。

## v2.0.0 重大更新亮点

- **免 Root / 免 LSPosed 直装共存**
  - 包名 `com.PigeonGames.Phigros.offline`（应用名 **Phigros 离线版**），已彻底移除 `android.permission.INTERNET` 权限。
  - 可与官方原版 `com.PigeonGames.Phigros`、独立模块 `com.phigros.next` 同机并存，各自独立读写 PlayerPrefs 存档。
- **MIUIX 液态玻璃独立控制台 + 局内悬浮窗双协同**
  - 启动默认进入控制台（支持开启「启动时直进游戏」开关，也可从局内菜单状态页一键「返回独立控制台」）。
  - 局内支持悬浮球 / 音量键 / 通知栏三种呼出方式、手机/平板双列自适应界面、严格草稿提交机制与一键归位。
- **全功能游玩辅助与强制结算**
  - **自动游玩（Autoplay）**：All AP、目标分数、目标准度、全局禁用触摸及自定义规则精准改判。
  - **判定保护**：保 AP、保 FC、分数线保底（Bad/Miss 护航）。
  - **强制结算**：自由配置结算分数、准度、P/G/B/M、Max Combo、Early/Late 与结算评级符号。
- **内置存档直读写管理器**
  - 无需排队重启游戏，直接在控制台内执行全解锁（保留原成绩）、全谱面 1,072 AP、真实 B27+AP3 目标 RKS 推算、自定义开关修改、本地快照备份与 `.xml` 导入导出。
- **自制章节 / 多难度自制谱 / 自定义 Note 皮肤包（Phira Respack）**
  - 支持导入 `.pez`/`.zip`/`.json` 谱面（流式 RPE v3 解析）、单曲 EZ/HD/IN/AT 多难度管理与内置章节编辑。
  - 支持导入 Phira Note 皮肤包，预览并替换打击音效（Oboe 原生低延迟）与打击特效着色。

---

## 分卷压缩包下载与安装指南（Releases v2.0.5）

由于 GitHub Release 单文件大小限制，完整离线版 APK（约 2.38 GiB）被拆分为 **4 个 7-Zip 存储分卷**。请下载最新 Release 中的全部 4 个分卷到**同一目录**：

- `Phigros-Offline-4.2.0-arm64.zip.001`
- `Phigros-Offline-4.2.0-arm64.zip.002`
- `Phigros-Offline-4.2.0-arm64.zip.003`
- `Phigros-Offline-4.2.0-arm64.zip.004`
- `SHA256SUMS-offline-v2.0.5.txt`（校验文件，含各分卷与合并后 APK 的 SHA-256）

### 手机端（推荐）
1. 使用 **ZArchiver** 或 **MT 管理器** 进入下载目录（确保 `.001`~`.004` 均在同一文件夹且文件名未被浏览器重命名）。
2. 点击 **`Phigros-Offline-4.2.0-arm64.zip.001`** 并选择「解压到当前目录」（分卷会自动合并）。
3. 解压得到完整的 `Phigros-Offline-4.2.0-arm64.apk`，核对 SHA-256（可选）后直接点击安装即可。

### 电脑端
- 使用 **7-Zip** / **WinRAR** / **Bandizip** 右键 **`Phigros-Offline-4.2.0-arm64.zip.001`** 执行解压，即可得到完整 APK。

---

## 从源码自行构建（Developers Only）

仓库遵守开源边界，**不含**原版游戏的 `assets/`、原生库及签名密钥。请自行准备原版 `Phigros 4.2.0 (163) arm64` APK 与解包资源目录：

1. 编译模块本体以验证双模式代码：
   ```bash
   cd phigros-next
   gradle assembleRelease
   ```
2. 编译独立离线壳 APK 并进行去重合并：
   ```bash
   # 在 phigros-offline-next/local.properties 配置 sdk.dir 与 phigros.decResDir
   cd phigros-offline-next
   gradle assembleRelease
   python tools/strip_overlap_dex.py --shell-apk <shell.apk> --base-apk <Phigros-4.2.0.apk> --out-dex build/classes3.dex --apktool-jar <apktool.jar>
   # 设置环境变量 PHIGROS_KEYSTORE_PASSWORD 后运行：
   python tools/assemble_offline_apk.py --shell-apk <shell.apk> --extra-dex build/classes3.dex --base-apk <Phigros-4.2.0.apk> --out-apk Phigros-Offline-4.2.0-arm64.apk --keystore <keystore.jks> --key-alias <alias>
   ```

---

## 关联项目与作者

- 独立 LSPosed / Vector 模块仓库：[yskzctx/phigros-next](https://github.com/yskzctx/phigros-next)
- 作者 QQ：`1710049463`
- 哔哩哔哩：[UID 3493125223876824](https://space.bilibili.com/3493125223876824)
- 免责声明见 [DISCLAIMER.md](DISCLAIMER.md) · 开源许可见 [LICENSE](LICENSE)
