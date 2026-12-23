package com.phigros.next;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.util.Log;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.List;

/**
 * Pure backend lifecycle host for Phigros 4.1.0 (161).
 *
 * Design guarantees:
 * 1. Normal startup does zero hashing on UI thread, zero TSV parsing, and zero save I/O.
 * 2. If the user explicitly queued a one-shot save request from the Module App, it is applied
 *    once before Unity loads PlayerPrefs and marked consumed so subsequent launches stay zero-I/O.
 * 3. Both real arm64 phones (Android 10-17) and x86_64/houdini emulators follow the same
 *    post-il2cpp attach flow.
 */
public final class Host {
    private static final String TAG = "PhigrosNext";
    private static volatile String refusal;
    private static volatile boolean started;
    private static volatile boolean backendStarted;
    private static volatile Context appContext;

    private Host() {}

    public static String refusalReason() { return refusal; }
    public static Context appContext() { return appContext; }

    static boolean isGameActivity(Activity activity) {
        if (activity == null) return false;
        String name = activity.getClass().getName();
        return "com.unity3d.player.UnityPlayerActivity".equals(name)
                || "com.phigros.next.OfflineUnityActivity".equals(name);
    }

    private static synchronized void startBackendOnce(final Context app) {
        if (backendStarted) return;
        backendStarted = true;
        Thread worker = new Thread(new Runnable() {
            public void run() {
                initBackend(app);
            }
        }, "phigros-next");
        worker.setDaemon(true);
        worker.start();
    }

    static void attach(Context context, final Application application) {
        if (started) return;
        started = true;
        appContext = application;

        // Cross-process mode: apply queued one-shot save requests before Unity reads PlayerPrefs.
        if (!Store.EMBEDDED_OFFLINE_MODE) {
            processPendingSaveIfQueued(application);
        }

        application.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            public void onActivityResumed(Activity activity) {
                if (!isGameActivity(activity)) return;
                if (refusal == null && Native.loaded) {
                    Store.load(activity).push();
                    InGameSkinHost.syncAndApplyAsync(activity);
                    InGameChapterHost.syncAndApplyAsync(activity);
                }
                InGameMenuHost.onActivityResumed(activity);
            }
            public void onActivityCreated(Activity activity, Bundle state) {
                if (Store.EMBEDDED_OFFLINE_MODE && isGameActivity(activity)) {
                    startBackendOnce(application);
                }
            }
            public void onActivityStarted(Activity activity) {}
            public void onActivityPaused(Activity activity) {
                InGameMenuHost.onActivityPaused(activity);
            }
            public void onActivityStopped(Activity activity) {
                InGameMenuHost.onActivityStopped(activity);
            }
            public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            public void onActivityDestroyed(Activity activity) {
                InGameMenuHost.onActivityDestroyed(activity);
            }
        });

        if (!Store.EMBEDDED_OFFLINE_MODE) {
            startBackendOnce(application);
        }
    }

    private static void processPendingSaveIfQueued(Context app) {
        try {
            Store cfg = Store.load(app);
            if (cfg.saveRequestId <= 0L || cfg.saveOp == Store.SAVE_OP_NONE) return;
            SharedPreferences hostPrefs = app.getSharedPreferences("phigros_next_state", Context.MODE_PRIVATE);
            long lastDone = hostPrefs.getLong("last_save_req_id", 0L);
            if (cfg.saveRequestId <= lastDone) return;

            String resultMsg;
            if (cfg.saveOp == Store.SAVE_OP_UNLOCK) {
                int n = SaveService.applyFullUnlock(app, cfg.toUnlockOptions(false));
                List<File> snaps = SaveService.listSnapshots(app);
                if (!snaps.isEmpty()) SaveBridgeProvider.pushSnapshotFromGame(app, snaps.get(0));
                resultMsg = "全曲库解锁（保留原成绩）已写入 " + n + " 项";
            } else if (cfg.saveOp == Store.SAVE_OP_ALL_AP) {
                int n = SaveService.applyFullUnlock(app, cfg.toUnlockOptions(true));
                List<File> snaps = SaveService.listSnapshots(app);
                if (!snaps.isEmpty()) SaveBridgeProvider.pushSnapshotFromGame(app, snaps.get(0));
                resultMsg = "全谱面 AP + 全解锁已写入 " + n + " 项";
            } else if (cfg.saveOp == Store.SAVE_OP_TARGET_RKS) {
                float got = SaveService.applyTargetRks(app, cfg.saveTargetRks, cfg.toUnlockOptions(false));
                List<File> snaps = SaveService.listSnapshots(app);
                if (!snaps.isEmpty()) SaveBridgeProvider.pushSnapshotFromGame(app, snaps.get(0));
                resultMsg = String.format("目标 RKS 已写入（实算 %.4f）", got);
            } else if (cfg.saveOp == Store.SAVE_OP_SNAPSHOT) {
                File f = SaveService.snapshot(app, cfg.saveTag);
                SaveBridgeProvider.pushSnapshotFromGame(app, f);
                resultMsg = "已保存快照：" + f.getName();
            } else if (cfg.saveOp == Store.SAVE_OP_RESTORE_LATEST) {
                List<File> snaps = SaveService.listSnapshots(app);
                if (snaps.isEmpty()) throw new IllegalStateException("没有可恢复的存档快照");
                SaveService.restoreSnapshot(app, snaps.get(0));
                resultMsg = "已恢复快照：" + snaps.get(0).getName();
            } else if (cfg.saveOp == Store.SAVE_OP_RESTORE_NAMED) {
                String xml = SaveBridgeProvider.pullSnapshotFromModule(app, cfg.saveTag);
                if (xml == null || !xml.contains("</map>")) {
                    throw new IllegalStateException("无法读取目标快照：" + cfg.saveTag);
                }
                File target = SaveService.playerPrefsFile(app);
                if (target.isFile()) {
                    File pre = SaveService.snapshot(app, "pre-restore");
                    SaveBridgeProvider.pushSnapshotFromGame(app, pre);
                }
                SaveCrypto.writeAtomicUtf8(target, xml);
                resultMsg = "已恢复快照：" + cfg.saveTag;
            } else if (cfg.saveOp == Store.SAVE_OP_SYNC) {
                File f = SaveService.snapshot(app, "sync");
                SaveBridgeProvider.pushSnapshotFromGame(app, f);
                resultMsg = "已同步当前游戏存档状态";
            } else if (cfg.saveOp == Store.SAVE_OP_CUSTOM) {
                int n = SaveService.applyFullUnlock(app, cfg.toCustomUnlockOptions());
                List<File> snaps = SaveService.listSnapshots(app);
                if (!snaps.isEmpty()) SaveBridgeProvider.pushSnapshotFromGame(app, snaps.get(0));
                resultMsg = "自定义存档配置已写入 " + n + " 项";
            } else {
                return;
            }
            SaveService.Summary liveSummary = null;
            try {
                liveSummary = SaveService.inspect(app);
            } catch (Throwable ignored) {}
            SaveBridgeProvider.pushStatusFromGame(app, liveSummary, cfg.saveRequestId, resultMsg);
            hostPrefs.edit()
                    .putLong("last_save_req_id", cfg.saveRequestId)
                    .putString("last_save_msg", resultMsg)
                    .commit();
            Log.i(TAG, "save task applied req=" + cfg.saveRequestId + " -> " + resultMsg);
        } catch (Throwable error) {
            Log.e(TAG, "pending save task failed", error);
            try {
                Store cfg = Store.load(app);
                app.getSharedPreferences("phigros_next_state", Context.MODE_PRIVATE).edit()
                        .putLong("last_save_req_id", cfg.saveRequestId)
                        .putString("last_save_msg", "失败：" + error.getMessage())
                        .commit();
            } catch (Throwable ignored) {}
        }
    }

    private static void initBackend(Context app) {
        Store startupCfg = Store.load(app);
        if (startupCfg.safeMode) {
            refusal = "安全模式已开启，已跳过原生钩子挂载";
            Log.i(TAG, refusal);
            return;
        }
        String versionErr = Gate.checkVersion(app);
        if (versionErr != null) {
            refusal = versionErr;
            Log.w(TAG, versionErr);
            return;
        }

        Log.i(TAG, "waiting for libil2cpp.so (abi=" + (Gate.arm64Process() ? "arm64" : "translated") + ")");
        if (!waitForIl2cpp()) {
            refusal = "等待 libil2cpp.so 超时";
            Log.w(TAG, refusal);
            return;
        }
        Log.i(TAG, "libil2cpp.so mapped");

        if (Gate.arm64Process()) {
            String hashErr = Gate.verifyLibraryHash(app);
            if (hashErr != null) {
                refusal = hashErr;
                Log.w(TAG, hashErr);
                return;
            }
        }

        try {
            Native.loadAfterIl2cpp();
            // Bind the recovered offset table to the installed build before any
            // patch is attempted; a build without a table keeps the module inert.
            if (!Native.setVersion((int) Gate.installedVersionCode(app))) {
                refusal = "当前游戏版本没有对应的偏移表，已跳过钩子安装";
                Log.w(TAG, refusal);
                return;
            }
            int rc = 1;
            for (int attempt = 0; attempt < 40 && rc == 1; attempt++) {
                rc = Native.installOwn();
                if (rc == 1) Thread.sleep(200L);
            }
            if (rc != 0) {
                refusal = "原生钩子安装失败 (rc=" + rc + ")";
                Log.e(TAG, refusal);
                return;
            }
            if (refusal == null) {
                Store.load(app).push();
                InGameSkinHost.syncAndApplyAsync(app);
                InGameChapterHost.syncAndApplyAsync(app);
            }
            int[] state = Native.status();
            Log.i(TAG, "backend ready=" + (state != null && state.length > 0 ? state[0] : -1)
                    + " guard=" + (state != null && state.length > 1 ? state[1] : -1)
                    + " base=0x" + Long.toHexString(Native.baseAddress()));
        } catch (Throwable error) {
            refusal = "原生库加载异常：" + error.getClass().getSimpleName();
            Log.e(TAG, refusal, error);
        }
    }

    private static boolean waitForIl2cpp() {
        long deadline = System.currentTimeMillis() + 60000L;
        while (System.currentTimeMillis() < deadline) {
            if (isMapped("libil2cpp.so")) return true;
            try {
                Thread.sleep(150L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    private static boolean isMapped(String leaf) {
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.contains(leaf)) return true;
            }
        } catch (Exception ignored) {
            return false;
        }
        return false;
    }
}
