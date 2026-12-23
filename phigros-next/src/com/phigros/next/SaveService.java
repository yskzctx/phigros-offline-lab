package com.phigros.next;

import android.content.Context;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Optional, on-demand Phigros 4.1.0 (161) save management backend.
 *
 * Never invoked during game startup or gameplay. Frontend UI can call any
 * method here at any time to inspect, snapshot, restore, unlock (0-score or
 * all-AP), compute custom target RKS, or edit individual charts/keys.
 * Game restart is required after mutating PlayerPrefs XML so Unity reloads it.
 */
public final class SaveService {
    public static final String PREFS_FILE = "com.PigeonGames.Phigros.v2.playerprefs.xml";
    public static final String BACKUP_DIR = "phigros-next-snapshots";

    private static final Pattern ACC_PATTERN = Pattern.compile("\"a\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)");
    private static final Pattern SCORE_PATTERN = Pattern.compile("\"s\"\\s*:\\s*([0-9]+)");

    /** Player identity and personal settings preserved by default during template unlocks. */
    private static final Set<String> PRESERVED_PROFILE_KEYS = new HashSet<String>(Arrays.asList(
            "playerID", "playerIDUpdated", "PlayerIdAppear", "selfIntro",
            "UserIconKeyName", "UserIllustrationKeyName", "UserIllustrationKeyLevel",
            "ChallengeModeRank", "autoSync", "offset", "bright", "noteScale",
            "musicVolume", "SEVolume", "HitFXVolume", "hitFxIsOn", "chordSupport",
            "aPfCisOn", "chartMirror", "IsLowRes", "IsVisionReplayEnable",
            "IsVisionReplayOn", "SortDirectionInSongSelector", "SortTypeInSongSelector",
            "dspSliderValue", "AntiAddictionRestrictType", "readPrivacyPolicy",
            "splashWarningDisplayedV3_0", "IsFirstRun", "IsOldScoreClearedV390",
            "songsUpdateInfoVersionCode"
    ));

    /** Granular flags so a future frontend can toggle any subset freely. */
    public static final class UnlockOptions {
        public static final int CHART_MODE_NONE = 0;
        public static final int CHART_MODE_UNLOCK_KEEP_SCORES = 1;
        public static final int CHART_MODE_ALL_AP = 2;

        /** true = overwrite all 1072 charts with 1,000,000 AP; kept in sync with chartMode. */
        public boolean allAp;
        /** 0=do not touch charts, 1=unlock missing charts at 0 score (keep existing), 2=all 1072 AP. */
        public int chartMode = CHART_MODE_UNLOCK_KEEP_SCORES;
        public boolean singleSongs = true;     // 0key*
        public boolean collections = true;     // 1key* + *CollectionTextOpened
        public boolean illustrations = true;   // 2key*
        public boolean avatars = true;         // 3key*
        public boolean chapterFlags = true;    // C8/C9/Spasmodic/Igallta/Rrharil/SideStory/Lanota
        public boolean atUnlockFlags = true;   // *INSGrade (AT difficulty unlock prerequisites)
        public boolean setDataMoney = false;   // NumOfMoney0..4 (KB/MB/GB/TB/PB)
        public int dataMoneyGb = 0;            // written to NumOfMoney2 when setDataMoney=true
        public int dataMoneyMb = 0;            // written to NumOfMoney1 when setDataMoney=true
        public boolean setChallengeRank = false; // ChallengeModeRank (color*100 + score)
        public int challengeRank = 0;          // e.g. 548 = rainbow 48
        public boolean preserveProfile = true; // keep playerID / settings / equipped avatar

        public static UnlockOptions fullUnlockKeepScores() {
            UnlockOptions o = new UnlockOptions();
            o.allAp = false;
            o.chartMode = CHART_MODE_UNLOCK_KEEP_SCORES;
            return o;
        }

        public static UnlockOptions fullAllAp() {
            UnlockOptions o = new UnlockOptions();
            o.allAp = true;
            o.chartMode = CHART_MODE_ALL_AP;
            return o;
        }
    }

    public static final class Summary {
        public final int totalEntries;
        public final int chartRecords;
        public final int apRecords;
        public final int singleSongs;
        public final int collections;
        public final int illustrations;
        public final int avatars;
        public final float rks;

        Summary(int totalEntries, int chartRecords, int apRecords, int singleSongs,
                int collections, int illustrations, int avatars, float rks) {
            this.totalEntries = totalEntries;
            this.chartRecords = chartRecords;
            this.apRecords = apRecords;
            this.singleSongs = singleSongs;
            this.collections = collections;
            this.illustrations = illustrations;
            this.avatars = avatars;
            this.rks = rks;
        }
    }

    private SaveService() {}

    public static File playerPrefsFile(Context context) {
        ensurePhigrosPackage(context);
        return new File(new File(context.getApplicationInfo().dataDir, "shared_prefs"),
                context.getPackageName() + ".v2.playerprefs.xml");
    }

    public static File snapshotDir(Context context) {
        ensurePhigrosPackage(context);
        return new File(context.getFilesDir(), BACKUP_DIR);
    }

    private static void ensurePhigrosPackage(Context context) {
        String pkg = context.getPackageName();
        if (!"com.PigeonGames.Phigros".equals(pkg) && !"com.PigeonGames.Phigros.offline".equals(pkg)) {
            throw new SecurityException("拒绝修改非 Phigros 包的存档：" + pkg);
        }
    }

    /* ---- Snapshots (Save / List / Restore) ---- */

    public static synchronized File snapshot(Context context, String tag) throws IOException {
        return snapshotFile(playerPrefsFile(context), snapshotDir(context), tag);
    }

    public static File snapshotFile(File prefsFile, File backupDir, String tag) throws IOException {
        if (!prefsFile.isFile()) throw new IOException("还没有本地存档，请先进入一次游戏");
        if (!backupDir.isDirectory() && !backupDir.mkdirs()) {
            throw new IOException("无法创建存档备份目录");
        }
        String safeTag = (tag == null || tag.trim().isEmpty())
                ? "snap"
                : tag.trim().replaceAll("[^a-zA-Z0-9_-]", "_");
        File dest = new File(backupDir, System.currentTimeMillis() + "-" + safeTag + ".xml");
        Files.copy(prefsFile.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return dest;
    }

    public static List<File> listSnapshots(Context context) {
        return listSnapshotsInDir(snapshotDir(context));
    }

    public static List<File> listSnapshotsInDir(File backupDir) {
        if (!backupDir.isDirectory()) return Collections.emptyList();
        File[] files = backupDir.listFiles();
        if (files == null || files.length == 0) return Collections.emptyList();
        List<File> out = new ArrayList<File>();
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".xml")) out.add(f);
        }
        Collections.sort(out, new Comparator<File>() {
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return out;
    }

    public static synchronized void restoreSnapshot(Context context, File snapshot) throws IOException {
        restoreSnapshotToFile(snapshot, playerPrefsFile(context), snapshotDir(context));
    }

    public static void restoreSnapshotToFile(File snapshot, File targetPrefs, File backupDir) throws IOException {
        if (snapshot == null || !snapshot.isFile()) throw new IOException("指定的存档备份不存在");
        String canonicalSnap = snapshot.getCanonicalPath();
        String canonicalDir = backupDir.getCanonicalPath() + File.separator;
        if (!canonicalSnap.startsWith(canonicalDir)) {
            throw new SecurityException("拒绝从备份目录外部恢复文件");
        }
        String xml = SaveCrypto.readUtf8(snapshot);
        if (!xml.contains("</map>")) throw new IOException("备份存档 XML 结构损坏");
        if (targetPrefs.isFile()) {
            snapshotFile(targetPrefs, backupDir, "pre-restore");
        }
        SaveCrypto.writeAtomicUtf8(targetPrefs, xml);
    }

    /* ---- Inspect ---- */

    public static Summary inspect(Context context) throws Exception {
        try (InputStream catIn = ModuleAssets.open(context, TargetGame.chartCatalog(context))) {
            return inspectFile(playerPrefsFile(context), RksEngine.parseCatalog(catIn));
        }
    }

    public static Summary inspectFile(File prefsFile, List<RksEngine.Chart> catalog) throws Exception {
        String xml = SaveCrypto.readUtf8(prefsFile);
        Map<String, String> plain = SaveCrypto.decryptXmlEntries(xml);
        Map<String, RksEngine.Chart> byKey = new HashMap<String, RksEngine.Chart>(catalog.size() * 2);
        for (RksEngine.Chart c : catalog) byKey.put(c.key, c);

        int charts = 0, ap = 0, k0 = 0, k1 = 0, k2 = 0, k3 = 0;
        List<RksEngine.Record> records = new ArrayList<RksEngine.Record>(catalog.size());
        for (Map.Entry<String, String> e : plain.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            if (k.contains(".Record.")) {
                charts++;
                float acc = parseAccuracy(v);
                int score = parseScore(v);
                boolean isAp = score >= 1000000 || Math.abs(acc - 100f) < 0.0001f;
                if (isAp) ap++;
                RksEngine.Chart chart = byKey.get(k);
                if (chart != null) {
                    RksEngine.Record r = new RksEngine.Record(chart, acc, isAp);
                    r.score = score;
                    records.add(r);
                }
            } else if (k.startsWith("0key")) k0++;
            else if (k.startsWith("1key")) k1++;
            else if (k.startsWith("2key")) k2++;
            else if (k.startsWith("3key")) k3++;
        }
        return new Summary(plain.size(), charts, ap, k0, k1, k2, k3, RksEngine.calculate(records));
    }

    /* ---- Full Unlock / All-AP ---- */

    public static synchronized int applyFullUnlock(Context context, UnlockOptions options) throws Exception {
        String templateXml;
        List<RksEngine.Chart> catalog;
        try (InputStream tplIn = ModuleAssets.open(context, TargetGame.allApTemplate(context));
             InputStream catIn = ModuleAssets.open(context, TargetGame.chartCatalog(context))) {
            templateXml = SaveCrypto.readUtf8(tplIn);
            catalog = RksEngine.parseCatalog(catIn);
        }
        return applyFullUnlockToFile(playerPrefsFile(context), snapshotDir(context), templateXml, catalog, options);
    }

    public static int applyFullUnlockToFile(
            File prefsFile, File backupDir, String templateXml,
            List<RksEngine.Chart> catalog, UnlockOptions options) throws Exception {
        if (options == null) options = UnlockOptions.fullUnlockKeepScores();
        String currentXml = SaveCrypto.readUtf8(prefsFile);
        Map<String, String> existingPlain = SaveCrypto.decryptXmlEntries(currentXml);
        Map<String, String> templatePlain = SaveCrypto.decryptXmlEntries(templateXml);

        Map<String, String> updates = collectUnlockChanges(templatePlain, existingPlain, catalog, options);
        if (updates.isEmpty()) return 0;

        int effectiveChartMode = options.allAp ? UnlockOptions.CHART_MODE_ALL_AP : options.chartMode;
        snapshotFile(prefsFile, backupDir, effectiveChartMode == UnlockOptions.CHART_MODE_ALL_AP ? "pre-all-ap" : "pre-unlock");
        String merged = SaveCrypto.mergePlainEntries(currentXml, updates);
        SaveCrypto.writeAtomicUtf8(prefsFile, merged);
        return updates.size();
    }

    /* ---- Custom Target RKS ---- */

    public static synchronized float applyTargetRks(Context context, float targetRks, UnlockOptions extraUnlocks) throws Exception {
        String templateXml;
        List<RksEngine.Chart> catalog;
        try (InputStream tplIn = ModuleAssets.open(context, TargetGame.allApTemplate(context));
             InputStream catIn = ModuleAssets.open(context, TargetGame.chartCatalog(context))) {
            templateXml = SaveCrypto.readUtf8(tplIn);
            catalog = RksEngine.parseCatalog(catIn);
        }
        return applyTargetRksToFile(playerPrefsFile(context), snapshotDir(context), templateXml, catalog, targetRks, extraUnlocks);
    }

    public static float applyTargetRksToFile(
            File prefsFile, File backupDir, String templateXml,
            List<RksEngine.Chart> catalog, float targetRks, UnlockOptions extraUnlocks) throws Exception {
        String currentXml = SaveCrypto.readUtf8(prefsFile);
        Map<String, String> existingPlain = SaveCrypto.decryptXmlEntries(currentXml);
        List<RksEngine.Record> generated = RksEngine.generateForTarget(catalog, targetRks);

        Map<String, String> updates = new LinkedHashMap<String, String>();
        if (extraUnlocks != null) {
            UnlockOptions nonRecord = new UnlockOptions();
            nonRecord.allAp = false;
            nonRecord.chartMode = UnlockOptions.CHART_MODE_NONE;
            nonRecord.singleSongs = extraUnlocks.singleSongs;
            nonRecord.collections = extraUnlocks.collections;
            nonRecord.illustrations = extraUnlocks.illustrations;
            nonRecord.avatars = extraUnlocks.avatars;
            nonRecord.chapterFlags = extraUnlocks.chapterFlags;
            nonRecord.atUnlockFlags = extraUnlocks.atUnlockFlags;
            nonRecord.setDataMoney = extraUnlocks.setDataMoney;
            nonRecord.dataMoneyGb = extraUnlocks.dataMoneyGb;
            nonRecord.dataMoneyMb = extraUnlocks.dataMoneyMb;
            nonRecord.setChallengeRank = extraUnlocks.setChallengeRank;
            nonRecord.challengeRank = extraUnlocks.challengeRank;
            nonRecord.preserveProfile = extraUnlocks.preserveProfile;
            updates.putAll(collectUnlockChanges(SaveCrypto.decryptXmlEntries(templateXml), existingPlain, catalog, nonRecord));
        }
        for (RksEngine.Record r : generated) {
            updates.put(r.chart.key, r.toJson());
        }
        // Ensure blank-difficulty charts are at least unlocked if missing.
        for (RksEngine.Chart c : catalog) {
            if (!updates.containsKey(c.key) && !existingPlain.containsKey(c.key)) {
                updates.put(c.key, "{\"s\":0,\"a\":0,\"c\":0}");
            }
        }

        snapshotFile(prefsFile, backupDir, "pre-rks");
        String merged = SaveCrypto.mergePlainEntries(currentXml, updates);
        SaveCrypto.writeAtomicUtf8(prefsFile, merged);
        return RksEngine.calculate(generated);
    }

    /* ---- Single Chart / Arbitrary Key Edit ---- */

    public static synchronized void updateChartRecord(
            Context context, String chartKey, int score, float accuracy, int combo) throws Exception {
        updateChartRecordInFile(playerPrefsFile(context), snapshotDir(context), chartKey, score, accuracy, combo);
    }

    public static void updateChartRecordInFile(
            File prefsFile, File backupDir, String chartKey, int score, float accuracy, int combo) throws Exception {
        if (chartKey == null || !chartKey.contains(".Record.")) {
            throw new IllegalArgumentException("无效的谱面记录键：" + chartKey);
        }
        if (score < 0 || score > 1000000 || !Float.isFinite(accuracy) || accuracy < 0f || accuracy > 100f) {
            throw new IllegalArgumentException("分数或准确率超出有效范围");
        }
        String json = "{\"s\":" + score + ",\"a\":" + Float.toString(accuracy) + ",\"c\":" + (combo != 0 ? 1 : 0) + "}";
        Map<String, String> single = Collections.singletonMap(chartKey, json);
        editEntriesInFile(prefsFile, backupDir, single, "pre-chart-edit");
    }

    public static synchronized void editEntries(Context context, Map<String, String> plainUpdates) throws Exception {
        editEntriesInFile(playerPrefsFile(context), snapshotDir(context), plainUpdates, "pre-edit");
    }

    public static void editEntriesInFile(
            File prefsFile, File backupDir, Map<String, String> plainUpdates, String backupTag) throws Exception {
        if (plainUpdates == null || plainUpdates.isEmpty()) return;
        String currentXml = SaveCrypto.readUtf8(prefsFile);
        snapshotFile(prefsFile, backupDir, backupTag);
        String merged = SaveCrypto.mergePlainEntries(currentXml, plainUpdates);
        SaveCrypto.writeAtomicUtf8(prefsFile, merged);
    }

    /* ---- Internal helpers ---- */

    private static Map<String, String> collectUnlockChanges(
            Map<String, String> templatePlain, Map<String, String> existingPlain,
            List<RksEngine.Chart> catalog, UnlockOptions options) {
        Map<String, String> updates = new LinkedHashMap<String, String>();
        for (Map.Entry<String, String> entry : templatePlain.entrySet()) {
            String k = entry.getKey();
            String v = entry.getValue();
            if (k.contains(".Record.")) continue;
            if (options.preserveProfile && (PRESERVED_PROFILE_KEYS.contains(k) || k.startsWith("NumOfMoney"))) {
                continue;
            }
            if (k.startsWith("0key")) {
                if (options.singleSongs) updates.put(k, v);
            } else if (k.startsWith("1key") || k.endsWith("CollectionTextOpened")) {
                if (options.collections) updates.put(k, v);
            } else if (k.startsWith("2key")) {
                if (options.illustrations) updates.put(k, v);
            } else if (k.startsWith("3key")) {
                if (options.avatars) updates.put(k, v);
            } else if (k.endsWith("INSGrade")) {
                if (options.atUnlockFlags) updates.put(k, v);
            } else if (k.startsWith("NumOfMoney") || "ChallengeModeRank".equals(k)) {
                // Handled explicitly below when user opts in.
            } else if (options.chapterFlags) {
                updates.put(k, v);
            }
        }
        if (options.setDataMoney) {
            updates.put("NumOfMoney0", "0");
            updates.put("NumOfMoney1", Integer.toString(Math.max(0, Math.min(1023, options.dataMoneyMb))));
            updates.put("NumOfMoney2", Integer.toString(Math.max(0, Math.min(999999, options.dataMoneyGb))));
            updates.put("NumOfMoney3", "0");
            updates.put("NumOfMoney4", "0");
        }
        if (options.setChallengeRank) {
            int rank = Math.max(0, Math.min(551, options.challengeRank));
            updates.put("ChallengeModeRank", Integer.toString(rank));
        }
        int effectiveChartMode = options.allAp ? UnlockOptions.CHART_MODE_ALL_AP : options.chartMode;
        if (effectiveChartMode == UnlockOptions.CHART_MODE_ALL_AP) {
            for (RksEngine.Chart c : catalog) {
                updates.put(c.key, "{\"s\":1000000,\"a\":100.0,\"c\":1}");
            }
        } else if (effectiveChartMode == UnlockOptions.CHART_MODE_UNLOCK_KEEP_SCORES) {
            for (RksEngine.Chart c : catalog) {
                if (!existingPlain.containsKey(c.key)) {
                    updates.put(c.key, "{\"s\":0,\"a\":0,\"c\":0}");
                }
            }
        }
        return updates;
    }

    private static float parseAccuracy(String json) {
        Matcher m = ACC_PATTERN.matcher(json);
        return m.find() ? Float.parseFloat(m.group(1)) : 0f;
    }

    private static int parseScore(String json) {
        Matcher m = SCORE_PATTERN.matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }
}
