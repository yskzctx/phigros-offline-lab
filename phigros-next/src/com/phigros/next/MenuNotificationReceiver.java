package com.phigros.next;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Explicit-component BroadcastReceiver hosted in com.phigros.next so Phigros (targetSdk=36)
 * can request notifications AND pull active Phira respack / custom chapter archives via
 * Android Binder ParcelFileDescriptor without needing storage permissions or <queries>.
 */
public final class MenuNotificationReceiver extends BroadcastReceiver {
    private static final String TAG = "PhigrosNext";
    public static final String ACTION_SHOW = "com.phigros.next.ACTION_SHOW_MENU_NOTIF";
    public static final String ACTION_HIDE = "com.phigros.next.ACTION_HIDE_MENU_NOTIF";
    public static final String ACTION_PULL_SKIN = "com.phigros.next.ACTION_PULL_SKIN";
    public static final String ACTION_PULL_CHAPTERS = "com.phigros.next.ACTION_PULL_CHAPTERS";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        String action = intent.getAction();
        if (ACTION_SHOW.equals(action)) {
            SaveBridgeProvider.postInGameMenuNotification(context);
        } else if (ACTION_HIDE.equals(action)) {
            SaveBridgeProvider.cancelInGameMenuNotification(context);
        } else if (ACTION_PULL_SKIN.equals(action)) {
            handlePullSkin(context, intent);
        } else if (ACTION_PULL_CHAPTERS.equals(action)) {
            handlePullChapters(context, intent);
        }
    }

    private void handlePullChapters(final Context ctx, Intent intent) {
        final ResultReceiver cb = intent.getParcelableExtra("cb");
        if (cb == null) return;
        if (com.phigros.next.ui.PhiraChartBundleBuilder.isAppliedBundleUpToDateFast(ctx)) {
            sendChaptersBundleReply(ctx, cb);
            return;
        }
        final PendingResult pending = goAsync();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    com.phigros.next.ui.PhiraChartBundleBuilder.rebuildAppliedBundleInPlaceIfOutdated(ctx);
                    sendChaptersBundleReply(ctx, cb);
                } finally {
                    pending.finish();
                }
            }
        }, "phigros-pull-chapters");
        t.setDaemon(true);
        t.start();
    }

    private void sendChaptersBundleReply(Context ctx, ResultReceiver cb) {
        Bundle reply = new Bundle();
        try {
            File bundleZip = new File(new File(ctx.getFilesDir(), "phigros_chapters"), "applied_bundle.zip");
            if (!bundleZip.isFile() || bundleZip.length() <= 32L) {
                reply.putBoolean("ok", false);
                cb.send(0, reply);
                return;
            }
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(bundleZip, ParcelFileDescriptor.MODE_READ_ONLY);
            reply.putBoolean("ok", true);
            reply.putParcelable("pfd", pfd);
            cb.send(1, reply);
            try { pfd.close(); } catch (Throwable ignored) {}
            Log.i(TAG, "sent applied chapters bundle FD to game (" + bundleZip.length() + " bytes)");
        } catch (Throwable t) {
            Log.e(TAG, "handlePullChapters failed", t);
            reply.putBoolean("ok", false);
            cb.send(0, reply);
        }
    }

    private void handlePullSkin(Context ctx, Intent intent) {
        ResultReceiver cb = intent.getParcelableExtra("cb");
        if (cb == null) return;
        String skinId = intent.getStringExtra("skin_id");
        Bundle reply = new Bundle();
        if (skinId == null || skinId.isEmpty() || "default".equals(skinId)) {
            reply.putBoolean("ok", false);
            reply.putBoolean("is_default", true);
            cb.send(0, reply);
            return;
        }
        try {
            File indexFile = new File(new File(ctx.getFilesDir(), "phira_respacks"), "index.json");
            if (!indexFile.isFile()) {
                reply.putBoolean("ok", false);
                cb.send(0, reply);
                return;
            }
            JSONArray arr = new JSONArray(new String(Files.readAllBytes(indexFile.toPath()), StandardCharsets.UTF_8));
            JSONObject found = null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (skinId.equals(o.optString("id"))) {
                    found = o;
                    break;
                }
            }
            if (found == null) {
                reply.putBoolean("ok", false);
                cb.send(0, reply);
                return;
            }
            String dirPath = found.optString("dir", "");
            File packZip = new File(dirPath, "pack.zip");
            if (!packZip.isFile()) {
                reply.putBoolean("ok", false);
                cb.send(0, reply);
                return;
            }
            ParcelFileDescriptor pfd = ParcelFileDescriptor.open(packZip, ParcelFileDescriptor.MODE_READ_ONLY);
            reply.putBoolean("ok", true);
            reply.putString("skin_id", skinId);
            reply.putString("name", found.optString("name", skinId));
            reply.putInt("fx_cols", found.optInt("fxCols", 5));
            reply.putInt("fx_rows", found.optInt("fxRows", 6));
            int holdTail = found.optInt("holdTail", 50);
            int holdHead = found.optInt("holdHead", 50);
            reply.putInt("hold_tail", holdTail);
            reply.putInt("hold_head", holdHead);
            reply.putInt("hold_tail_mh", found.optInt("holdTailMh", holdTail));
            reply.putInt("hold_head_mh", found.optInt("holdHeadMh", holdHead));
            reply.putFloat("hit_fx_scale", (float) found.optDouble("hitFxScale", 1.0));
            reply.putInt("perf_color", found.optInt("perfColor", 0xFFFFE484));
            reply.putParcelable("pfd", pfd);
            cb.send(1, reply);
            try { pfd.close(); } catch (Throwable ignored) {}
            Log.i(TAG, "sent skin pack FD to game: " + skinId);
        } catch (Throwable t) {
            Log.e(TAG, "handlePullSkin failed", t);
            reply.putBoolean("ok", false);
            cb.send(0, reply);
        }
    }
}
