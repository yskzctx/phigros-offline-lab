package com.phigros.next;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Unified settings & optional save-request queue shared between:
 *  - Standalone Module App (com.phigros.next) via modern libxposed RemotePreferences
 *  - Hooked Game Process (com.PigeonGames.Phigros) via XposedModule.getRemotePreferences
 *
 * Keeps zero direct Xposed/libxposed imports so embedded offline mode stays completely decoupled.
 *
 * Menu trigger mode (strict 1-of-3, shared with in-game menu for offline-mod parity):
 *  - 0: Floating button (best for emulators without volume keys)
 *  - 1: Volume key trigger
 *  - 2: Notification shade shortcut
 */
public final class Store {
    public static final String MODULE_PKG = "com.phigros.next";
    public static final String PREFS_NAME = "config";

    public interface RemotePrefsListener {
        void onRemotePrefsChanged(boolean ready);
    }

    private static volatile SharedPreferences remotePrefs;
    private static final java.util.concurrent.CopyOnWriteArraySet<RemotePrefsListener> remoteListeners =
            new java.util.concurrent.CopyOnWriteArraySet<>();

    public static void setRemotePreferences(SharedPreferences prefs) {
        remotePrefs = prefs;
        boolean ready = prefs != null;
        for (RemotePrefsListener l : remoteListeners) {
            try { l.onRemotePrefsChanged(ready); } catch (Throwable ignored) {}
        }
    }

    public static boolean isRemotePrefsReady() {
        return remotePrefs != null;
    }

    public static void addRemotePrefsListener(RemotePrefsListener listener) {
        if (listener != null) remoteListeners.add(listener);
    }

    public static void removeRemotePrefsListener(RemotePrefsListener listener) {
        if (listener != null) remoteListeners.remove(listener);
    }

    /**
     * Set true at startup by OfflineApplication in the standalone offline modded edition.
     * In embedded mode, no Xposed API is present and all preferences live locally in MODE_PRIVATE.
     */
    public static volatile boolean EMBEDDED_OFFLINE_MODE = false;

    public static final int TRIGGER_FLOATING = 0;
    public static final int TRIGGER_VOLUME = 1;
    public static final int TRIGGER_NOTIFICATION = 2;

    /* Standalone app display & debug settings */
    public int layoutMode = 0;         // 0=Auto, 1=Phone, 2=Tablet/Emulator
    public int menuTrigger = TRIGGER_FLOATING;
    public int floatingAlpha = 85;     // 30..100 (%)
    public boolean debugLog = false;
    public boolean safeMode = false;   // true = skip installing native hooks for troubleshooting
    public boolean autoLaunchGame = false; // for future embedded launcher edition: skip console on boot
    public String activeSkinId = "default"; // active Phira respack id synced to hooked game process
    public int chaptersRev = 0;            // bumped ONLY when user clicks "保存并应用" on chapters/charts

    /* Gameplay settings (controlled in-game; ONLY applied when user clicks "保存并应用") */
    public boolean autoEnabled = false;
    public int autoMode = 0;               // 0=All AP, 1=Target Score, 2=Target Accuracy
    public int autoTargetScore = 1000000;
    public int autoTargetAcc = 10000;      // basis points 0..10000 (100.00%)
    public boolean autoBlockTouch = true;
    public String judgeRules = "";         // serialized custom autoplay judge rules

    public int kind = 0;               // 0=off, 1=AP, 2=FC, 3=score floor
    public int floor = 900000;
    public boolean forceOn = false;
    public int score = 1000000;
    public int accuracy = 10000;
    public int perfect, good, bad, miss, combo;
    public boolean earlyOn = false;
    public int early, late, symbol;

    /* Optional one-shot save request queued from the module app (0 = none) */
    public static final int SAVE_OP_NONE = 0;
    public static final int SAVE_OP_UNLOCK = 1;
    public static final int SAVE_OP_ALL_AP = 2;
    public static final int SAVE_OP_TARGET_RKS = 3;
    public static final int SAVE_OP_SNAPSHOT = 4;
    public static final int SAVE_OP_RESTORE_LATEST = 5;
    public static final int SAVE_OP_RESTORE_NAMED = 6;
    public static final int SAVE_OP_SYNC = 7;
    public static final int SAVE_OP_CUSTOM = 8;

    public long saveRequestId = 0L;
    public int saveOp = SAVE_OP_NONE;
    public float saveTargetRks = 16.0f;
    public String saveTag = "manual";
    public int optChartMode = SaveService.UnlockOptions.CHART_MODE_UNLOCK_KEEP_SCORES;
    public boolean optSingle = true;
    public boolean optCollections = true;
    public boolean optIllustrations = true;
    public boolean optAvatars = true;
    public boolean optChapters = true;
    public boolean optAtFlags = true;
    public boolean optSetMoney = false;
    public int optMoneyGb = 100;
    public int optMoneyMb = 0;
    public boolean optSetChallenge = false;
    public int optChallengeRank = 548; // Rainbow 48
    public boolean optPreserveProfile = true;

    public boolean worldReadable = false;

    private Store() {}

    public static SharedPreferences openModulePrefs(Context context, boolean[] outWorldReadable) {
        if (EMBEDDED_OFFLINE_MODE) {
            if (outWorldReadable != null && outWorldReadable.length > 0) outWorldReadable[0] = true;
            return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        }
        SharedPreferences remote = remotePrefs;
        if (remote != null) {
            if (outWorldReadable != null && outWorldReadable.length > 0) outWorldReadable[0] = true;
            return remote;
        }
        if (outWorldReadable != null && outWorldReadable.length > 0) outWorldReadable[0] = false;
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public static Store loadModule(Context moduleContext) {
        boolean[] wr = new boolean[1];
        SharedPreferences prefs = openModulePrefs(moduleContext, wr);
        Store s = readFrom(prefs);
        s.worldReadable = wr[0];
        return s;
    }

    public static Store load(Context hostContext) {
        Store mod = null;
        if (EMBEDDED_OFFLINE_MODE) {
            mod = readFrom(hostContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
            mod.worldReadable = true;
        } else {
            SharedPreferences remote = remotePrefs;
            if (remote != null) {
                try {
                    mod = readFrom(remote);
                    mod.worldReadable = true;
                } catch (Throwable ignored) {}
            }
        }
        SharedPreferences localSp = hostContext.getSharedPreferences("phigros_next", Context.MODE_PRIVATE);
        Store local = readFrom(localSp);
        if (mod == null) return local;
        // Overlay gameplay settings saved inside Phigros's in-game floating panel onto module-level settings
        if (localSp.getBoolean("ingame_saved", false)) {
            mod.floatingAlpha = local.floatingAlpha;
            mod.autoEnabled = local.autoEnabled;
            mod.autoMode = local.autoMode;
            mod.autoTargetScore = local.autoTargetScore;
            mod.autoTargetAcc = local.autoTargetAcc;
            mod.autoBlockTouch = local.autoBlockTouch;
            mod.judgeRules = local.judgeRules;
            mod.kind = local.kind;
            mod.floor = local.floor;
            mod.forceOn = local.forceOn;
            mod.score = local.score;
            mod.accuracy = local.accuracy;
            mod.perfect = local.perfect;
            mod.good = local.good;
            mod.bad = local.bad;
            mod.miss = local.miss;
            mod.combo = local.combo;
            mod.earlyOn = local.earlyOn;
            mod.early = local.early;
            mod.late = local.late;
            mod.symbol = local.symbol;
        }
        return mod;
    }

    private static Store readFrom(SharedPreferences prefs) {
        Store store = new Store();
        store.layoutMode = clamp(prefs.getInt("layout_mode", 0), 0, 2);
        store.menuTrigger = clamp(prefs.getInt("menu_trigger", TRIGGER_FLOATING), 0, 2);
        store.floatingAlpha = clamp(prefs.getInt("floating_alpha", 85), 30, 100);
        store.debugLog = prefs.getBoolean("debug_log", false);
        store.safeMode = prefs.getBoolean("safe_mode", false);
        store.autoLaunchGame = prefs.getBoolean("auto_launch_game", false);
        store.activeSkinId = prefs.getString("active_skin_id", "default");
        store.chaptersRev = Math.max(0, prefs.getInt("chapters_rev", 0));

        store.autoEnabled = prefs.getBoolean("auto_enabled", false);
        store.autoMode = clamp(prefs.getInt("auto_mode", 0), 0, 2);
        store.autoTargetScore = clamp(prefs.getInt("auto_target_score", 1000000), 0, 1000000);
        store.autoTargetAcc = clamp(prefs.getInt("auto_target_acc", 10000), 0, 10000);
        store.autoBlockTouch = prefs.getBoolean("auto_block_touch", true);
        store.judgeRules = prefs.getString("judge_rules", "");
        if (store.judgeRules == null) store.judgeRules = "";

        store.kind = clamp(prefs.getInt("kind", 0), 0, 3);
        store.floor = clamp(prefs.getInt("floor", 900000), 1, 1000000);
        store.forceOn = prefs.getBoolean("force", false);
        store.score = clamp(prefs.getInt("score", 1000000), 0, 99999999);
        store.accuracy = clamp(prefs.getInt("accuracy", 10000), 0, 10000);
        store.perfect = clamp(prefs.getInt("perfect", 0), 0, 999999);
        store.good = clamp(prefs.getInt("good", 0), 0, 999999);
        store.bad = clamp(prefs.getInt("bad", 0), 0, 999999);
        store.miss = clamp(prefs.getInt("miss", 0), 0, 999999);
        store.combo = clamp(prefs.getInt("combo", 0), 0, 999999);
        store.earlyOn = prefs.getBoolean("early_on", false);
        store.early = clamp(prefs.getInt("early", 0), 0, 999999);
        store.late = clamp(prefs.getInt("late", 0), 0, 999999);
        store.symbol = clamp(prefs.getInt("symbol", 0), 0, 2);

        store.saveRequestId = prefs.getLong("save_req_id", 0L);
        store.saveOp = clamp(prefs.getInt("save_op", SAVE_OP_NONE), 0, 8);
        store.saveTargetRks = prefs.getFloat("save_target_rks", 16.0f);
        store.saveTag = prefs.getString("save_tag", "manual");
        store.optChartMode = clamp(prefs.getInt("opt_chart_mode", SaveService.UnlockOptions.CHART_MODE_UNLOCK_KEEP_SCORES), 0, 2);
        store.optSingle = prefs.getBoolean("opt_single", true);
        store.optCollections = prefs.getBoolean("opt_collections", true);
        store.optIllustrations = prefs.getBoolean("opt_illustrations", true);
        store.optAvatars = prefs.getBoolean("opt_avatars", true);
        store.optChapters = prefs.getBoolean("opt_chapters", true);
        store.optAtFlags = prefs.getBoolean("opt_at_flags", true);
        store.optSetMoney = prefs.getBoolean("opt_set_money", false);
        store.optMoneyGb = clamp(prefs.getInt("opt_money_gb", 100), 0, 999999);
        store.optMoneyMb = clamp(prefs.getInt("opt_money_mb", 0), 0, 1023);
        store.optSetChallenge = prefs.getBoolean("opt_set_challenge", false);
        store.optChallengeRank = clamp(prefs.getInt("opt_challenge_rank", 548), 0, 551);
        store.optPreserveProfile = prefs.getBoolean("opt_preserve", true);
        return store;
    }

    public boolean saveModule(Context moduleContext) {
        boolean[] wr = new boolean[1];
        SharedPreferences prefs = openModulePrefs(moduleContext, wr);
        writeTo(prefs);
        if (remotePrefs != null && prefs != moduleContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)) {
            try {
                writeTo(moduleContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE));
            } catch (Throwable ignored) {}
        }
        worldReadable = wr[0];
        return worldReadable;
    }

    public void save(Context hostContext) {
        SharedPreferences sp = hostContext.getSharedPreferences("phigros_next", Context.MODE_PRIVATE);
        writeTo(sp);
        sp.edit().putBoolean("ingame_saved", true).commit();
        push();
    }

    public static void saveActiveSkinId(Context moduleContext, String skinId) {
        String val = (skinId == null || skinId.isEmpty()) ? "default" : skinId;
        try {
            openModulePrefs(moduleContext, null).edit().putString("active_skin_id", val).commit();
            if (remotePrefs != null) {
                moduleContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putString("active_skin_id", val).commit();
            }
        } catch (Throwable ignored) {}
    }

    public static int bumpChaptersRev(Context moduleContext) {
        try {
            SharedPreferences sp = openModulePrefs(moduleContext, null);
            int next = Math.max(0, sp.getInt("chapters_rev", 0)) + 1;
            sp.edit().putInt("chapters_rev", next).commit();
            if (remotePrefs != null) {
                moduleContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                        .edit().putInt("chapters_rev", next).commit();
            }
            return next;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private void writeTo(SharedPreferences prefs) {
        prefs.edit()
                .putInt("layout_mode", clamp(layoutMode, 0, 2))
                .putInt("menu_trigger", clamp(menuTrigger, 0, 2))
                .putInt("floating_alpha", clamp(floatingAlpha, 30, 100))
                .putBoolean("debug_log", debugLog)
                .putBoolean("safe_mode", safeMode)
                .putBoolean("auto_launch_game", autoLaunchGame)
                .putString("active_skin_id", (activeSkinId == null || activeSkinId.isEmpty()) ? "default" : activeSkinId)
                .putInt("chapters_rev", Math.max(0, chaptersRev))
                .putBoolean("auto_enabled", autoEnabled)
                .putInt("auto_mode", clamp(autoMode, 0, 2))
                .putInt("auto_target_score", clamp(autoTargetScore, 0, 1000000))
                .putInt("auto_target_acc", clamp(autoTargetAcc, 0, 10000))
                .putBoolean("auto_block_touch", autoBlockTouch)
                .putString("judge_rules", judgeRules == null ? "" : judgeRules)
                .putInt("kind", clamp(kind, 0, 3))
                .putInt("floor", clamp(floor, 1, 1000000))
                .putBoolean("force", forceOn)
                .putInt("score", clamp(score, 0, 99999999))
                .putInt("accuracy", clamp(accuracy, 0, 10000))
                .putInt("perfect", clamp(perfect, 0, 999999))
                .putInt("good", clamp(good, 0, 999999))
                .putInt("bad", clamp(bad, 0, 999999))
                .putInt("miss", clamp(miss, 0, 999999))
                .putInt("combo", clamp(combo, 0, 999999))
                .putBoolean("early_on", earlyOn)
                .putInt("early", clamp(early, 0, 999999))
                .putInt("late", clamp(late, 0, 999999))
                .putInt("symbol", clamp(symbol, 0, 2))
                .putLong("save_req_id", saveRequestId)
                .putInt("save_op", clamp(saveOp, 0, 8))
                .putFloat("save_target_rks", saveTargetRks)
                .putString("save_tag", saveTag == null ? "manual" : saveTag)
                .putInt("opt_chart_mode", clamp(optChartMode, 0, 2))
                .putBoolean("opt_single", optSingle)
                .putBoolean("opt_collections", optCollections)
                .putBoolean("opt_illustrations", optIllustrations)
                .putBoolean("opt_avatars", optAvatars)
                .putBoolean("opt_chapters", optChapters)
                .putBoolean("opt_at_flags", optAtFlags)
                .putBoolean("opt_set_money", optSetMoney)
                .putInt("opt_money_gb", clamp(optMoneyGb, 0, 999999))
                .putInt("opt_money_mb", clamp(optMoneyMb, 0, 1023))
                .putBoolean("opt_set_challenge", optSetChallenge)
                .putInt("opt_challenge_rank", clamp(optChallengeRank, 0, 551))
                .putBoolean("opt_preserve", optPreserveProfile)
                .commit();
    }

    public SaveService.UnlockOptions toUnlockOptions(boolean allAp) {
        SaveService.UnlockOptions o = new SaveService.UnlockOptions();
        o.allAp = allAp;
        o.chartMode = allAp
                ? SaveService.UnlockOptions.CHART_MODE_ALL_AP
                : SaveService.UnlockOptions.CHART_MODE_UNLOCK_KEEP_SCORES;
        o.singleSongs = optSingle;
        o.collections = optCollections;
        o.illustrations = optIllustrations;
        o.avatars = optAvatars;
        o.chapterFlags = optChapters;
        o.atUnlockFlags = optAtFlags;
        o.setDataMoney = optSetMoney;
        o.dataMoneyGb = optMoneyGb;
        o.dataMoneyMb = optMoneyMb;
        o.setChallengeRank = optSetChallenge;
        o.challengeRank = optChallengeRank;
        o.preserveProfile = optPreserveProfile;
        return o;
    }

    public SaveService.UnlockOptions toCustomUnlockOptions() {
        SaveService.UnlockOptions o = toUnlockOptions(optChartMode == SaveService.UnlockOptions.CHART_MODE_ALL_AP);
        o.chartMode = clamp(optChartMode, 0, 2);
        o.allAp = (o.chartMode == SaveService.UnlockOptions.CHART_MODE_ALL_AP);
        return o;
    }

    public void push() {
        Native.configureAutoplay(autoEnabled, autoMode, autoTargetScore, autoTargetAcc, autoBlockTouch);
        Native.configureJudgeRules(packJudgeRules(judgeRules));
        Native.configure(kind, floor);
        Native.configureForced(forceOn, score, accuracy, perfect, good, bad, miss, combo, earlyOn, early, late, symbol);
    }

    /**
     * Packs serialized judge rules (`j:pos:start:end:count:noteType:indices;...`)
     * into a flat int[] `[count, j, pos, start, end, qty, noteType, idxLen, idx0...]` for JNI.
     */
    public static int[] packJudgeRules(String encoded) {
        if (encoded == null || encoded.trim().isEmpty()) return new int[] {0};
        String[] rows = encoded.trim().split(";");
        java.util.ArrayList<Integer> out = new java.util.ArrayList<>();
        out.add(0);
        int validCount = 0;
        for (String row : rows) {
            if (validCount >= 16) break;
            String trimmed = row.trim();
            if (trimmed.isEmpty()) continue;
            String[] p = trimmed.split(":", -1);
            if (p.length < 6) continue;
            try {
                int j = clamp(Integer.parseInt(p[0].trim()), 0, 5);
                int pos = clamp(Integer.parseInt(p[1].trim()), 1, 6);
                int start = clamp(Integer.parseInt(p[2].trim()), 1, 20000);
                int end = clamp(Integer.parseInt(p[3].trim()), 1, 20000);
                int count = clamp(Integer.parseInt(p[4].trim()), 1, 20000);
                int noteType = clamp(Integer.parseInt(p[5].trim()), 0, 4);
                String idxRaw = p.length >= 7 ? p[6].trim() : "";
                java.util.ArrayList<Integer> ids = new java.util.ArrayList<>();
                if (!idxRaw.isEmpty()) {
                    for (String tok : idxRaw.replace('，', ',').split(",")) {
                        String t = tok.trim();
                        if (t.isEmpty()) continue;
                        ids.add(clamp(Integer.parseInt(t), 1, 20000));
                        if (ids.size() >= 256) break;
                    }
                }
                if (pos == 2 && end < start) end = start;
                out.add(j);
                out.add(pos);
                out.add(start);
                out.add(end);
                out.add(count);
                out.add(noteType);
                out.add(ids.size());
                out.addAll(ids);
                validCount++;
            } catch (Throwable ignored) {}
        }
        out.set(0, validCount);
        int[] packed = new int[out.size()];
        for (int i = 0; i < out.size(); i++) packed[i] = out.get(i);
        return packed;
    }

    public static String triggerName(int trigger) {
        switch (trigger) {
            case TRIGGER_VOLUME: return "音量键呼出";
            case TRIGGER_NOTIFICATION: return "通知栏快捷呼出";
            default: return "悬浮按钮呼出";
        }
    }

    private static int clamp(int value, int low, int high) {
        return value < low ? low : value > high ? high : value;
    }
}
