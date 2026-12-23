package com.phigros.next;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.provider.DocumentsContract;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * Restricted snapshot & live-save-summary bridge between com.PigeonGames.Phigros
 * and the standalone com.phigros.next Module App.
 *
 * Strictly rejects any caller other than com.PigeonGames.Phigros / com.phigros.next.
 */
public final class SaveBridgeProvider extends ContentProvider {
    public static final String AUTHORITY = "com.phigros.next.savebridge";
    public static final Uri CONTENT_URI = Uri.parse("content://" + AUTHORITY);
    public static final String METHOD_PUSH_SNAPSHOT = "push_snapshot";
    public static final String METHOD_PULL_SNAPSHOT = "pull_snapshot";
    public static final String METHOD_PUSH_STATUS = "push_status";
    public static final String METHOD_SHOW_MENU_NOTIF = "show_menu_notif";
    public static final String METHOD_HIDE_MENU_NOTIF = "hide_menu_notif";
    public static final String METHOD_PULL_CHAPTERS = "pull_chapters";
    private static final String MENU_NOTIF_CHANNEL_ID = "phigros_next_ingame_menu_v2";
    private static final int MENU_NOTIF_ID = 41001;
    private static final String STATUS_PREFS = "save_bridge_status";

    public static final class SnapshotItem {
        public final String fileName;
        public final String displayName;
        public final long lastModified;
        public final long sizeBytes;
        public final float rks;
        public final int chartCount;
        public final int apCount;

        public SnapshotItem(String fileName, String displayName, long lastModified, long sizeBytes,
                            float rks, int chartCount, int apCount) {
            this.fileName = fileName;
            this.displayName = displayName;
            this.lastModified = lastModified;
            this.sizeBytes = sizeBytes;
            this.rks = rks;
            this.chartCount = chartCount;
            this.apCount = apCount;
        }
    }

    public static final class LiveStatus {
        public final boolean hasSynced;
        public final float rks;
        public final int chartCount;
        public final int apCount;
        public final int avatarCount;
        public final long lastReqId;
        public final String lastMessage;
        public final long updatedAt;

        public LiveStatus(boolean hasSynced, float rks, int chartCount, int apCount, int avatarCount,
                          long lastReqId, String lastMessage, long updatedAt) {
            this.hasSynced = hasSynced;
            this.rks = rks;
            this.chartCount = chartCount;
            this.apCount = apCount;
            this.avatarCount = avatarCount;
            this.lastReqId = lastReqId;
            this.lastMessage = lastMessage;
            this.updatedAt = updatedAt;
        }
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        String caller = getCallingPackage();
        if (!"com.PigeonGames.Phigros".equals(caller)
                && !"com.PigeonGames.Phigros.offline".equals(caller)
                && !"com.phigros.next".equals(caller)) {
            throw new SecurityException("Unauthorized save bridge caller: " + caller);
        }
        Context ctx = getContext();
        if (ctx == null) return null;
        Bundle reply = new Bundle();
        try {
            if (METHOD_PUSH_SNAPSHOT.equals(method) && extras != null) {
                String name = sanitizeFileName(extras.getString("name", "snapshot.xml"));
                String xml = extras.getString("xml", "");
                if (!xml.contains("</map>")) {
                    reply.putBoolean("ok", false);
                    reply.putString("error", "存档 XML 结构不完整");
                    return reply;
                }
                File saved = saveSnapshotXml(ctx, name, xml);
                // Automatically mirror exported .xml into the user's selected phone directory (SAF tree) if configured.
                String exportedNote = exportToConfiguredTree(ctx, saved.getName(), xml);
                reply.putBoolean("ok", true);
                reply.putString("name", saved.getName());
                if (exportedNote != null) reply.putString("exported", exportedNote);
            } else if (METHOD_PULL_SNAPSHOT.equals(method)) {
                String name = sanitizeFileName(arg == null ? "" : arg);
                File f = new File(snapshotDir(ctx), name);
                if (!f.isFile()) {
                    reply.putBoolean("ok", false);
                    reply.putString("error", "未找到指定快照：" + name);
                } else {
                    reply.putBoolean("ok", true);
                    reply.putString("xml", SaveCrypto.readUtf8(f));
                }
            } else if (METHOD_PUSH_STATUS.equals(method) && extras != null) {
                SharedPreferences sp = ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE);
                sp.edit()
                        .putBoolean("synced", true)
                        .putFloat("rks", extras.getFloat("rks", 0f))
                        .putInt("charts", extras.getInt("charts", 0))
                        .putInt("ap", extras.getInt("ap", 0))
                        .putInt("avatars", extras.getInt("avatars", 0))
                        .putLong("last_req_id", extras.getLong("last_req_id", 0L))
                        .putString("last_msg", extras.getString("last_msg", ""))
                        .putLong("updated_at", System.currentTimeMillis())
                        .commit();
                reply.putBoolean("ok", true);
            } else if (METHOD_SHOW_MENU_NOTIF.equals(method)) {
                boolean shown = postInGameMenuNotification(ctx);
                reply.putBoolean("ok", shown);
            } else if (METHOD_HIDE_MENU_NOTIF.equals(method)) {
                cancelInGameMenuNotification(ctx);
                reply.putBoolean("ok", true);
            } else if (METHOD_PULL_CHAPTERS.equals(method)) {
                if (!com.phigros.next.ui.PhiraChartBundleBuilder.isAppliedBundleUpToDateFast(ctx)) {
                    com.phigros.next.ui.PhiraChartBundleBuilder.rebuildAppliedBundleInPlaceIfOutdated(ctx);
                }
                File bundleZip = new File(new File(ctx.getFilesDir(), "phigros_chapters"), "applied_bundle.zip");
                if (!bundleZip.isFile() || bundleZip.length() <= 32L) {
                    reply.putBoolean("ok", false);
                } else {
                    ParcelFileDescriptor pfd = ParcelFileDescriptor.open(bundleZip, ParcelFileDescriptor.MODE_READ_ONLY);
                    reply.putBoolean("ok", true);
                    reply.putParcelable("pfd", pfd);
                }
            }
        } catch (Throwable t) {
            reply.putBoolean("ok", false);
            reply.putString("error", t.getMessage());
        }
        return reply;
    }

    public static File snapshotDir(Context ctx) {
        File dir = new File(ctx.getFilesDir(), "snapshots");
        if (!dir.isDirectory()) dir.mkdirs();
        return dir;
    }

    public static String sanitizeFileName(String raw) {
        String base = raw == null ? "" : raw.trim();
        int slash = Math.max(base.lastIndexOf('/'), base.lastIndexOf('\\'));
        if (slash >= 0) base = base.substring(slash + 1);
        base = base.replaceAll("[^a-zA-Z0-9._\\u4e00-\\u9fa5-]", "_");
        if (base.isEmpty() || ".".equals(base) || "..".equals(base)) {
            base = "snapshot-" + System.currentTimeMillis();
        }
        if (!base.endsWith(".xml")) base = base + ".xml";
        return base;
    }

    public static File saveSnapshotXml(Context ctx, String rawName, String xml) throws IOException {
        if (xml == null || !xml.contains("</map>")) {
            throw new IOException("不是有效的 Phigros PlayerPrefs XML 存档");
        }
        String name = sanitizeFileName(rawName);
        File target = new File(snapshotDir(ctx), name);
        SaveCrypto.writeAtomicUtf8(target, xml);
        return target;
    }

    public static boolean deleteSnapshot(Context ctx, String fileName) {
        File f = new File(snapshotDir(ctx), sanitizeFileName(fileName));
        return f.isFile() && f.delete();
    }

    public static String getBackupTreeUri(Context ctx) {
        return ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).getString("backup_tree_uri", "");
    }

    public static String getBackupTreeDisplay(Context ctx) {
        String uriStr = getBackupTreeUri(ctx);
        if (uriStr == null || uriStr.isEmpty()) return "";
        try {
            Uri tree = Uri.parse(uriStr);
            String docId = DocumentsContract.getTreeDocumentId(tree);
            if (docId != null && docId.contains(":")) {
                String[] parts = docId.split(":", 2);
                String root = "primary".equalsIgnoreCase(parts[0]) ? "内部存储" : parts[0];
                return parts[1].isEmpty() ? root : (root + "/" + parts[1]);
            }
            return docId != null ? docId : uriStr;
        } catch (Throwable ignored) {
            return uriStr;
        }
    }

    public static void setBackupTreeUri(Context ctx, String uriStr) {
        ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString("backup_tree_uri", uriStr == null ? "" : uriStr)
                .commit();
    }

    /** Export an XML string into the user's persisted SAF folder; returns display path or null if not configured/failed. */
    public static String exportToConfiguredTree(Context ctx, String fileName, String xml) {
        String uriStr = getBackupTreeUri(ctx);
        if (uriStr == null || uriStr.isEmpty() || xml == null) return null;
        try {
            Uri treeUri = Uri.parse(uriStr);
            String docId = DocumentsContract.getTreeDocumentId(treeUri);
            Uri parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
            String safeName = sanitizeFileName(fileName);
            Uri created = DocumentsContract.createDocument(
                    ctx.getContentResolver(),
                    parentDocUri,
                    "text/xml",
                    safeName
            );
            if (created == null) return null;
            try (OutputStream out = ctx.getContentResolver().openOutputStream(created, "wt")) {
                if (out == null) return null;
                out.write(xml.getBytes(StandardCharsets.UTF_8));
            }
            return getBackupTreeDisplay(ctx) + "/" + safeName;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static String readSnapshotXml(Context ctx, String fileName) throws IOException {
        File f = new File(snapshotDir(ctx), sanitizeFileName(fileName));
        return SaveCrypto.readUtf8(f);
    }

    public static LiveStatus readLiveStatus(Context ctx) {
        SharedPreferences sp = ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE);
        return new LiveStatus(
                sp.getBoolean("synced", false),
                sp.getFloat("rks", 0f),
                sp.getInt("charts", 0),
                sp.getInt("ap", 0),
                sp.getInt("avatars", 0),
                sp.getLong("last_req_id", 0L),
                sp.getString("last_msg", ""),
                sp.getLong("updated_at", 0L)
        );
    }

    public static List<SnapshotItem> listSnapshotsWithStats(Context ctx) {
        File dir = snapshotDir(ctx);
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return Collections.emptyList();
        List<RksEngine.Chart> catalog = null;
        try (InputStream in = ModuleAssets.open(ctx, TargetGame.chartCatalog(ctx))) {
            catalog = RksEngine.parseCatalog(in);
        } catch (Throwable ignored) {}

        List<File> xmls = new ArrayList<File>();
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".xml")) xmls.add(f);
        }
        Collections.sort(xmls, new Comparator<File>() {
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });

        List<SnapshotItem> out = new ArrayList<SnapshotItem>(xmls.size());
        for (File f : xmls) {
            float rks = -1f;
            int charts = 0;
            int ap = 0;
            if (catalog != null) {
                try {
                    SaveService.Summary s = SaveService.inspectFile(f, catalog);
                    rks = s.rks;
                    charts = s.chartRecords;
                    ap = s.apRecords;
                } catch (Throwable ignored) {}
            }
            String fn = f.getName();
            String disp = fn.endsWith(".xml") ? fn.substring(0, fn.length() - 4) : fn;
            if (disp.matches("^\\d{13}-.+")) {
                disp = disp.substring(14);
            }
            out.add(new SnapshotItem(fn, disp, f.lastModified(), f.length(), rks, charts, ap));
        }
        return out;
    }

    public static void recordLocalStatus(Context ctx, SaveService.Summary summary, long reqId, String msg) {
        if (ctx == null) return;
        SharedPreferences.Editor ed = ctx.getSharedPreferences(STATUS_PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean("synced", summary != null)
                .putLong("last_req_id", reqId)
                .putString("last_msg", msg == null ? "" : msg)
                .putLong("updated_at", System.currentTimeMillis());
        if (summary != null) {
            ed.putFloat("rks", summary.rks)
                    .putInt("charts", summary.chartRecords)
                    .putInt("ap", summary.apRecords)
                    .putInt("avatars", summary.avatars);
        }
        ed.commit();
    }

    /* ---- Client helpers invoked inside hooked Phigros process ---- */

    static void pushSnapshotFromGame(Context gameCtx, File snapshotFile) {
        if (snapshotFile == null || !snapshotFile.isFile()) return;
        try {
            Bundle b = new Bundle();
            b.putString("name", snapshotFile.getName());
            b.putString("xml", new String(Files.readAllBytes(snapshotFile.toPath()), StandardCharsets.UTF_8));
            gameCtx.getContentResolver().call(CONTENT_URI, METHOD_PUSH_SNAPSHOT, null, b);
        } catch (Throwable ignored) {}
    }

    static String pullSnapshotFromModule(Context gameCtx, String fileName) {
        try {
            Bundle reply = gameCtx.getContentResolver().call(CONTENT_URI, METHOD_PULL_SNAPSHOT, fileName, null);
            if (reply != null && reply.getBoolean("ok", false)) {
                return reply.getString("xml", null);
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static void pushStatusFromGame(Context gameCtx, SaveService.Summary summary, long reqId, String msg) {
        try {
            Bundle b = new Bundle();
            if (summary != null) {
                b.putFloat("rks", summary.rks);
                b.putInt("charts", summary.chartRecords);
                b.putInt("ap", summary.apRecords);
                b.putInt("avatars", summary.avatars);
            }
            b.putLong("last_req_id", reqId);
            b.putString("last_msg", msg == null ? "" : msg);
            gameCtx.getContentResolver().call(CONTENT_URI, METHOD_PUSH_STATUS, null, b);
        } catch (Throwable ignored) {}
    }

    static void showMenuNotificationFromGame(Context gameCtx) {
        if (Store.EMBEDDED_OFFLINE_MODE) {
            postInGameMenuNotification(gameCtx);
            return;
        }
        try {
            Intent i = new Intent(MenuNotificationReceiver.ACTION_SHOW);
            i.setComponent(new ComponentName(Store.MODULE_PKG, MenuNotificationReceiver.class.getName()));
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            gameCtx.sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    static void hideMenuNotificationFromGame(Context gameCtx) {
        if (Store.EMBEDDED_OFFLINE_MODE) {
            cancelInGameMenuNotification(gameCtx);
            return;
        }
        try {
            Intent i = new Intent(MenuNotificationReceiver.ACTION_HIDE);
            i.setComponent(new ComponentName(Store.MODULE_PKG, MenuNotificationReceiver.class.getName()));
            i.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            gameCtx.sendBroadcast(i);
        } catch (Throwable ignored) {}
    }

    static boolean postInGameMenuNotification(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return false;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                // Remove old IMPORTANCE_LOW channel so ColorOS never folds it into unimportant notifications
                try { nm.deleteNotificationChannel("phigros_next_ingame_menu"); } catch (Throwable ignored) {}
                NotificationChannel ch = new NotificationChannel(
                        MENU_NOTIF_CHANNEL_ID,
                        "Phigros 局内菜单呼出",
                        NotificationManager.IMPORTANCE_DEFAULT
                );
                ch.setDescription("在 Phigros 运行时常驻静默通知，点击即可展开或收起局内悬浮窗口");
                ch.setShowBadge(false);
                ch.setSound(null, null);
                ch.enableVibration(false);
                ch.enableLights(false);
                nm.createNotificationChannel(ch);
            }

            Intent launch = new Intent();
            if (Store.EMBEDDED_OFFLINE_MODE) {
                launch.setComponent(new ComponentName(
                        ctx.getPackageName(),
                        OfflineUnityActivity.class.getName()
                ));
            } else {
                launch.setComponent(new ComponentName(
                        "com.PigeonGames.Phigros",
                        "com.unity3d.player.UnityPlayerActivity"
                ));
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP
                    | Intent.FLAG_ACTIVITY_CLEAR_TOP
                    | Intent.FLAG_ACTIVITY_NEW_TASK);
            launch.putExtra(InGameMenuHost.EXTRA_TOGGLE_MENU, true);

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(ctx, MENU_NOTIF_ID, launch, flags);

            Notification.Builder b = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                    ? new Notification.Builder(ctx, MENU_NOTIF_CHANNEL_ID)
                    : new Notification.Builder(ctx);
            b.setSmallIcon(ctx.getApplicationInfo().icon)
                    .setContentTitle(Store.EMBEDDED_OFFLINE_MODE ? "Phigros 离线版 · 局内菜单" : "Phigros Next · 局内菜单")
                    .setContentText("点击展开或收起游戏内悬浮窗口")
                    .setCategory(Notification.CATEGORY_SERVICE)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setOngoing(true)
                    .setAutoCancel(false)
                    .setOnlyAlertOnce(true)
                    .setContentIntent(pi);
            nm.notify(MENU_NOTIF_ID, b.build());
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    static void cancelInGameMenuNotification(Context ctx) {
        try {
            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(MENU_NOTIF_ID);
        } catch (Throwable ignored) {}
    }

    @Override public Cursor query(Uri u, String[] p, String s, String[] sa, String so) { return null; }
    @Override public String getType(Uri u) { return null; }
    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] sa) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] sa) { return 0; }
}
