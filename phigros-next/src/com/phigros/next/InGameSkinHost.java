package com.phigros.next;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.media.AudioAttributes;
import android.media.SoundPool;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.util.Log;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * In-game Phira respack skin host running inside com.PigeonGames.Phigros.
 *
 * Pulls the active Phira `.zip` respack from com.phigros.next via Binder ParcelFileDescriptor
 * (zero storage permissions, zero root, zero <queries>), extracts sprites & audio to Phigros's
 * private cache, loads ultra-low-latency SoundPool hit sounds, and uploads bottom-up Unity
 * RGBA32 buffers to the native skin hook engine.
 */
public final class InGameSkinHost {
    private static final String TAG = "PhigrosNext";
    private static final int META_VERSION = 3;

    public static final int SLOT_CLICK = 0;
    public static final int SLOT_CLICK_MH = 1;
    public static final int SLOT_DRAG = 2;
    public static final int SLOT_DRAG_MH = 3;
    public static final int SLOT_FLICK = 4;
    public static final int SLOT_FLICK_MH = 5;
    public static final int SLOT_HOLD = 6;
    public static final int SLOT_HOLD_MH = 7;
    public static final int SLOT_HIT_FX = 8;

    private static final Object SYNC_LOCK = new Object();
    private static volatile String loadedSkinId = "";
    private static volatile String loadedSkinName = "Phigros 原版默认";
    private static volatile boolean audioReady = false;

    private static SoundPool soundPool;
    private static volatile int clickSoundId = 0;
    private static volatile int dragSoundId = 0;
    private static volatile int flickSoundId = 0;
    private static final Set<Integer> readySoundIds = new HashSet<>();

    private static HandlerThread cbThread;
    private static Handler cbHandler;

    private InGameSkinHost() {}

    public static String summary() {
        if ("default".equals(loadedSkinId) || loadedSkinId.isEmpty()) {
            return loadedSkinName;
        }
        int mode = Native.skinAudioMode();
        String tag = mode == 2 ? " · 原生Oboe音效" : mode == 1 ? " · Unity音效" : "";
        return loadedSkinName + tag;
    }

    public static void forceResyncAsync(final Context gameCtx) {
        loadedSkinId = "";
        syncAndApplyAsync(gameCtx);
    }

    public static void syncAndApplyAsync(final Context gameCtx) {
        if (gameCtx == null || !Native.loaded) return;
        final Context app = gameCtx.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                syncAndApplyBlocking(app);
            }
        }, "phigros-skin-sync");
        t.setDaemon(true);
        t.start();
    }

    private static void syncAndApplyBlocking(Context gameCtx) {
        synchronized (SYNC_LOCK) {
            try {
                Store cfg = Store.load(gameCtx);
                String wanted = cfg.activeSkinId == null ? "default" : cfg.activeSkinId.trim();
                if (wanted.isEmpty()) wanted = "default";
                if (wanted.equals(loadedSkinId)) return;

                if ("default".equals(wanted)) {
                    clearAudio();
                    Native.clearSkinAudio();
                    Native.setSkinAudioActive(false);
                    Native.clearSkin();
                    loadedSkinId = "default";
                    loadedSkinName = "Phigros 原版默认";
                    Log.i(TAG, "in-game skin reset to Phigros default");
                    return;
                }

                File skinDir = new File(new File(gameCtx.getCacheDir(), "phigros_next_skin"), wanted);
                File metaFile = new File(skinDir, "meta.json");
                boolean needPull = !metaFile.isFile();
                if (!needPull) {
                    try {
                        JSONObject existing = new JSONObject(new String(Files.readAllBytes(metaFile.toPath()), StandardCharsets.UTF_8));
                        if (existing.optInt("meta_ver", 1) < META_VERSION) needPull = true;
                    } catch (Throwable ignored) {
                        needPull = true;
                    }
                }
                if (needPull) {
                    if (!pullSkinArchiveFromModule(gameCtx, wanted, skinDir)) {
                        Log.w(TAG, "failed to pull active skin pack from module: " + wanted);
                        return;
                    }
                }
                if (!metaFile.isFile()) return;

                JSONObject meta = new JSONObject(new String(Files.readAllBytes(metaFile.toPath()), StandardCharsets.UTF_8));
                int fxCols = Math.max(1, Math.min(16, meta.optInt("fx_cols", 5)));
                int fxRows = Math.max(1, Math.min(16, meta.optInt("fx_rows", 6)));
                int holdTail = Math.max(0, meta.optInt("hold_tail", 50));
                int holdHead = Math.max(0, meta.optInt("hold_head", 50));
                int holdTailMh = Math.max(0, meta.optInt("hold_tail_mh", holdTail));
                int holdHeadMh = Math.max(0, meta.optInt("hold_head_mh", holdHead));
                float hitFxScale = (float) meta.optDouble("hit_fx_scale", 1.0);
                int perfColor = meta.optInt("perf_color", 0xFFFFE484);
                int goodColor = meta.optInt("good_color", 0xFFB4E1FF);

                // 1. Decode trimmed PCM for Phigros NativeAudio (<10ms hardware latency) + keep SoundPool fallback
                boolean hasNativeAudio = loadAndUploadNativeAudioFromDir(skinDir);
                boolean hasPoolAudio = loadAudioFromDir(skinDir);
                boolean hasAudio = hasNativeAudio || hasPoolAudio;
                Native.setSkinAudioActive(hasAudio);

                // 2. Decode & upload all available PNG sprites as bottom-up Unity RGBA32
                Native.clearSkin();
                int uploaded = 0;
                int clickRawW = readRawWidth(new File(skinDir, "click.png"));
                if (clickRawW <= 0) clickRawW = 989;
                if (uploadPng(SLOT_CLICK, new File(skinDir, "click.png"), 1600)) uploaded++;
                if (uploadPng(SLOT_CLICK_MH, new File(skinDir, "click_mh.png"), 1600)) uploaded++;
                if (uploadPng(SLOT_DRAG, new File(skinDir, "drag.png"), 1600)) uploaded++;
                if (uploadPng(SLOT_DRAG_MH, new File(skinDir, "drag_mh.png"), 1600)) uploaded++;
                if (uploadPng(SLOT_FLICK, new File(skinDir, "flick.png"), 1600)) uploaded++;
                if (uploadPng(SLOT_FLICK_MH, new File(skinDir, "flick_mh.png"), 1600)) uploaded++;

                int[] holdCapOut = uploadHoldPng(SLOT_HOLD, new File(skinDir, "hold.png"), holdTail, holdHead, clickRawW, 1024);
                if (holdCapOut != null) {
                    holdTail = holdCapOut[0];
                    holdHead = holdCapOut[1];
                    uploaded++;
                }
                int[] holdMhCapOut = uploadHoldPng(SLOT_HOLD_MH, new File(skinDir, "hold_mh.png"), holdTailMh, holdHeadMh, clickRawW, 1024);
                if (holdMhCapOut != null) {
                    holdTailMh = holdMhCapOut[0];
                    holdHeadMh = holdMhCapOut[1];
                    uploaded++;
                }
                if (uploadPng(SLOT_HIT_FX, new File(skinDir, "hit_fx.png"), 2048)) uploaded++;

                if (uploaded > 0) {
                    Native.commitSkin(fxCols, fxRows, holdTail, holdHead, holdTailMh, holdHeadMh, hitFxScale, perfColor, goodColor);
                    loadedSkinId = wanted;
                    loadedSkinName = meta.optString("name", wanted);
                    Log.i(TAG, "in-game skin loaded: " + loadedSkinName
                            + " sprites=" + uploaded + " audio=" + hasAudio
                            + " hitFx=" + fxCols + "x" + fxRows
                            + " holdCap=[" + holdTail + "," + holdHead + "]"
                            + " mhCap=[" + holdTailMh + "," + holdHeadMh + "]"
                            + " perf=0x" + Integer.toHexString(perfColor)
                            + " good=0x" + Integer.toHexString(goodColor));
                }
            } catch (Throwable t) {
                Log.e(TAG, "in-game skin sync failed", t);
            }
        }
    }

    private static synchronized Handler ensureCbHandler() {
        if (cbHandler == null) {
            cbThread = new HandlerThread("phigros-skin-cb");
            cbThread.start();
            cbHandler = new Handler(cbThread.getLooper());
        }
        return cbHandler;
    }

    private static boolean pullSkinArchiveFromModule(Context gameCtx, String skinId, File destDir) {
        String skinName = skinId;
        int fxCols = 5;
        int fxRows = 6;
        int holdTail = 50;
        int holdHead = 50;
        int holdTailMh = 50;
        int holdHeadMh = 50;
        float hitFxScale = 1.0f;
        int perfColor = 0xFFFFE484;
        ParcelFileDescriptor pfd = null;

        if (Store.EMBEDDED_OFFLINE_MODE) {
            try {
                File indexFile = new File(new File(gameCtx.getFilesDir(), "phira_respacks"), "index.json");
                if (!indexFile.isFile()) return false;
                org.json.JSONArray arr = new org.json.JSONArray(
                        new String(Files.readAllBytes(indexFile.toPath()), StandardCharsets.UTF_8));
                JSONObject found = null;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject o = arr.getJSONObject(i);
                    if (skinId.equals(o.optString("id"))) {
                        found = o;
                        break;
                    }
                }
                if (found == null) return false;
                File packZip = new File(found.optString("dir", ""), "pack.zip");
                if (!packZip.isFile()) return false;
                skinName = found.optString("name", skinId);
                fxCols = found.optInt("fxCols", 5);
                fxRows = found.optInt("fxRows", 6);
                holdTail = found.optInt("holdTail", 50);
                holdHead = found.optInt("holdHead", 50);
                holdTailMh = found.optInt("holdTailMh", holdTail);
                holdHeadMh = found.optInt("holdHeadMh", holdHead);
                hitFxScale = (float) found.optDouble("hitFxScale", 1.0);
                perfColor = found.optInt("perfColor", 0xFFFFE484);
                pfd = ParcelFileDescriptor.open(packZip, ParcelFileDescriptor.MODE_READ_ONLY);
            } catch (Throwable t) {
                Log.w(TAG, "local embedded skin lookup failed: " + skinId, t);
                return false;
            }
        } else {
            final CountDownLatch latch = new CountDownLatch(1);
            final AtomicReference<Bundle> replyRef = new AtomicReference<>(null);
            ResultReceiver rr = new ResultReceiver(ensureCbHandler()) {
                @Override
                protected void onReceiveResult(int resultCode, Bundle resultData) {
                    replyRef.set(resultData);
                    latch.countDown();
                }
            };

            Intent req = new Intent(MenuNotificationReceiver.ACTION_PULL_SKIN);
            req.setComponent(new ComponentName(Store.MODULE_PKG, MenuNotificationReceiver.class.getName()));
            req.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            req.putExtra("skin_id", skinId);
            req.putExtra("cb", rr);
            gameCtx.sendBroadcast(req);

            try {
                if (!latch.await(4500L, TimeUnit.MILLISECONDS)) {
                    Log.w(TAG, "timeout waiting for skin pack FD from module");
                    return false;
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }

            Bundle data = replyRef.get();
            if (data == null || !data.getBoolean("ok", false)) return false;
            pfd = data.getParcelable("pfd");
            if (pfd == null) return false;

            skinName = data.getString("name", skinId);
            fxCols = data.getInt("fx_cols", 5);
            fxRows = data.getInt("fx_rows", 6);
            holdTail = data.getInt("hold_tail", 50);
            holdHead = data.getInt("hold_head", 50);
            holdTailMh = data.getInt("hold_tail_mh", holdTail);
            holdHeadMh = data.getInt("hold_head_mh", holdHead);
            hitFxScale = data.getFloat("hit_fx_scale", 1.0f);
            perfColor = data.getInt("perf_color", 0xFFFFE484);
        }

        try {
            if (destDir.exists()) deleteRecursive(destDir);
            destDir.mkdirs();

            int goodColor = 0xFFB4E1FF;
            String infoYmlText = null;

            byte[] buf = new byte[16384];
            try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
                 ZipInputStream zis = new ZipInputStream(fis)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (!entry.isDirectory()) {
                        String leaf = entry.getName();
                        int slash = leaf.lastIndexOf('/');
                        if (slash >= 0) leaf = leaf.substring(slash + 1);
                        leaf = leaf.toLowerCase(Locale.US);
                        if (leaf.equals("info.yml") || leaf.equals("info.yaml")) {
                            ByteArrayOutputStream bos = new ByteArrayOutputStream();
                            int n;
                            while ((n = zis.read(buf)) > 0) bos.write(buf, 0, n);
                            infoYmlText = new String(bos.toByteArray(), StandardCharsets.UTF_8);
                        } else if (isNeededSkinFile(leaf)) {
                            File out = new File(destDir, leaf);
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                int n;
                                while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                            }
                        }
                    }
                    zis.closeEntry();
                }
            }

            if (infoYmlText != null) {
                for (String rawLine : infoYmlText.split("\\r?\\n")) {
                    String line = rawLine.trim();
                    if (line.isEmpty() || line.startsWith("#")) continue;
                    int colon = line.indexOf(':');
                    if (colon <= 0) continue;
                    String k = line.substring(0, colon).trim().toLowerCase(Locale.US);
                    String v = line.substring(colon + 1).trim();
                    if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) v = v.substring(1, v.length() - 1);
                    if (k.equals("hitfx")) {
                        int[] pair = parseIntPair(v);
                        if (pair != null) { fxCols = Math.max(1, Math.min(16, pair[0])); fxRows = Math.max(1, Math.min(16, pair[1])); }
                    } else if (k.equals("holdatlas")) {
                        int[] pair = parseIntPair(v);
                        if (pair != null) { holdTail = Math.max(0, pair[0]); holdHead = Math.max(0, pair[1]); }
                    } else if (k.equals("holdatlasmh")) {
                        int[] pair = parseIntPair(v);
                        if (pair != null) { holdTailMh = Math.max(0, pair[0]); holdHeadMh = Math.max(0, pair[1]); }
                    } else if (k.equals("hitfxscale")) {
                        try { hitFxScale = Math.max(0.2f, Math.min(3.0f, Float.parseFloat(v))); } catch (Throwable ignored) {}
                    } else if (k.equals("colorperfect")) {
                        Integer c = parseHexColor(v);
                        if (c != null) perfColor = c;
                    } else if (k.equals("colorgood")) {
                        Integer c = parseHexColor(v);
                        if (c != null) goodColor = c;
                    }
                }
            }

            JSONObject meta = new JSONObject();
            meta.put("meta_ver", META_VERSION);
            meta.put("skin_id", skinId);
            meta.put("name", skinName);
            meta.put("fx_cols", fxCols);
            meta.put("fx_rows", fxRows);
            meta.put("hold_tail", holdTail);
            meta.put("hold_head", holdHead);
            meta.put("hold_tail_mh", holdTailMh);
            meta.put("hold_head_mh", holdHeadMh);
            meta.put("hit_fx_scale", hitFxScale);
            meta.put("perf_color", perfColor);
            meta.put("good_color", goodColor);
            try (FileOutputStream fos = new FileOutputStream(new File(destDir, "meta.json"))) {
                fos.write(meta.toString().getBytes(StandardCharsets.UTF_8));
            }
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "unpack skin FD failed", t);
            return false;
        } finally {
            try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean isNeededSkinFile(String leaf) {
        return leaf.equals("click.png") || leaf.equals("click_mh.png")
                || leaf.equals("drag.png") || leaf.equals("drag_mh.png")
                || leaf.equals("flick.png") || leaf.equals("flick_mh.png")
                || leaf.equals("hold.png") || leaf.equals("hold_mh.png")
                || leaf.equals("hit_fx.png")
                || leaf.equals("click.ogg") || leaf.equals("click.wav") || leaf.equals("click.mp3")
                || leaf.equals("drag.ogg") || leaf.equals("drag.wav") || leaf.equals("drag.mp3")
                || leaf.equals("flick.ogg") || leaf.equals("flick.wav") || leaf.equals("flick.mp3");
    }

    private static int readRawWidth(File file) {
        if (!file.isFile() || file.length() <= 64L) return 0;
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), b);
        return b.outWidth;
    }

    private static void uploadBitmapBottomUp(int slot, Bitmap bmp, int rawW, int sample) {
        int w = bmp.getWidth();
        int h = bmp.getHeight();
        int[] argb = new int[w * h];
        bmp.getPixels(argb, 0, w, 0, 0, w, h);
        byte[] rgba = new byte[w * h * 4];
        int dst = 0;
        for (int y = h - 1; y >= 0; y--) {
            int row = y * w;
            for (int x = 0; x < w; x++) {
                int px = argb[row + x];
                rgba[dst++] = (byte) ((px >>> 16) & 0xFF);
                rgba[dst++] = (byte) ((px >>> 8) & 0xFF);
                rgba[dst++] = (byte) (px & 0xFF);
                rgba[dst++] = (byte) ((px >>> 24) & 0xFF);
            }
        }
        Native.uploadSkinSlot(slot, rgba, w, h, rawW, sample);
    }

    /**
     * Phigros 4.1.0 Hold prefab has HoldEnd fixed at y = 18.99 world units (official Hold body is 1900px / 100ppu = 19.00).
     * Resamples ONLY the middle body strip vertically so its Unity world height equals 19.000 units while keeping
     * Head & End caps at their exact original aspect ratio -> ZERO gap, ZERO stretching bug on any Phira respack!
     * Returns {outTailPx, outHeadPx} in uploaded texture pixel coordinates.
     */
    private static int[] uploadHoldPng(int slot, File file, int holdTailRaw, int holdHeadRaw, int clickRawW, int maxWidth) {
        if (!file.isFile() || file.length() <= 64L) return null;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int rawW = bounds.outWidth;
        int rawH = bounds.outHeight;
        if (rawW <= 0 || rawH < 8) return null;

        int sample = 1;
        while (rawW / sample > maxWidth && sample < 8) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap src = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (src == null) return null;

        Bitmap out = null;
        try {
            int sw = src.getWidth();
            int sh = src.getHeight();
            int srcTail = Math.max(1, Math.min(sh / 3, Math.round(holdTailRaw / (float) sample)));
            int srcHead = Math.max(1, Math.min(sh / 3, Math.round(holdHeadRaw / (float) sample)));
            int srcBodyTop = srcTail;
            int srcBodyBottom = Math.max(srcBodyTop + 1, sh - srcHead);

            double targetWorldW = 9.89 * ((double) rawW / (double) Math.max(1, clickRawW));
            if (targetWorldW < 1.0) targetWorldW = 9.89;
            // Choose crisp output width <= 768 so total resampled Hold height (~1500px) stays fast & sharp
            int outW = Math.min(sw, 768);
            double scaleX = (double) outW / (double) sw;
            int outTail = Math.max(2, (int) Math.round(srcTail * scaleX));
            int outHead = Math.max(2, (int) Math.round(srcHead * scaleX));
            // Exact body pixel height so bodyH / (outW / targetWorldW) == 19.000 world units!
            int outBody = Math.max(16, (int) Math.round(outW * 19.0 / targetWorldW));
            int outH = outTail + outBody + outHead;

            out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(out);
            Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
            // Top cap (Hold_End)
            canvas.drawBitmap(src, new Rect(0, 0, sw, srcTail), new Rect(0, 0, outW, outTail), paint);
            // Middle body resampled to exact 19.00 world units
            canvas.drawBitmap(src, new Rect(0, srcBodyTop, sw, srcBodyBottom), new Rect(0, outTail, outW, outTail + outBody), paint);
            // Bottom cap (Hold_Head)
            canvas.drawBitmap(src, new Rect(0, srcBodyBottom, sw, sh), new Rect(0, outTail + outBody, outW, outH), paint);

            uploadBitmapBottomUp(slot, out, rawW, 1);
            return new int[] { outTail, outHead };
        } finally {
            src.recycle();
            if (out != null) out.recycle();
        }
    }

    private static boolean uploadPng(int slot, File file, int maxDim) {
        if (!file.isFile() || file.length() <= 64L) return false;
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        int rawW = bounds.outWidth;
        int rawH = bounds.outHeight;
        if (rawW <= 0 || rawH <= 0) return false;

        int sample = 1;
        while (Math.max(rawW / sample, rawH / sample) > maxDim && sample < 16) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) return false;

        try {
            uploadBitmapBottomUp(slot, bmp, rawW, sample);
            return true;
        } finally {
            bmp.recycle();
        }
    }

    private static int[] parseIntPair(String raw) {
        if (raw == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(raw);
        int a = -1, b = -1;
        if (m.find()) a = Integer.parseInt(m.group());
        if (m.find()) b = Integer.parseInt(m.group());
        return (a >= 0 && b >= 0) ? new int[] { a, b } : null;
    }

    private static Integer parseHexColor(String raw) {
        if (raw == null) return null;
        String clean = raw.trim().toLowerCase(Locale.US);
        if (clean.startsWith("0x")) clean = clean.substring(2);
        else if (clean.startsWith("#")) clean = clean.substring(1);
        try {
            long v = Long.parseLong(clean, 16);
            if (clean.length() <= 6) return (int) (0xFF000000L | v);
            return (int) v;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static float[] trimLeadingSilence(float[] pcm, int rate, int channels) {
        if (pcm == null || pcm.length == 0 || rate <= 0 || channels <= 0) return pcm;
        int totalFrames = pcm.length / channels;
        if (totalFrames <= 16) return pcm;
        int maxTrimFrames = Math.min(totalFrames - 8, (int) (0.080f * rate));
        int leadInFrames = Math.max(1, rate / 2000);
        int firstActive = -1;
        for (int f = 0; f < maxTrimFrames; f++) {
            int base = f * channels;
            for (int c = 0; c < channels; c++) {
                if (Math.abs(pcm[base + c]) > 0.006f) {
                    firstActive = f;
                    break;
                }
            }
            if (firstActive >= 0) break;
        }
        if (firstActive <= leadInFrames) return pcm;
        int cutFrame = firstActive - leadInFrames;
        return Arrays.copyOfRange(pcm, cutFrame * channels, pcm.length);
    }

    private static boolean loadAndUploadNativeAudioFromDir(File dir) {
        Native.clearSkinAudio();
        String[] stems = new String[] { "click", "drag", "flick" };
        boolean any = false;
        for (int kind = 0; kind < stems.length; kind++) {
            File f = findAudio(dir, stems[kind]);
            if (f == null) continue;
            int[] meta = new int[] { 44100, 2 };
            float[] raw = InGameChapterHost.decodeAudioFileToPcm(f, meta, 4 * 1024 * 1024);
            if (raw == null || raw.length == 0) continue;
            float[] trimmed = trimLeadingSilence(raw, meta[0], meta[1]);
            Native.uploadSkinAudio(kind, trimmed, meta[0], meta[1]);
            any = true;
            Log.i(TAG, "uploaded native skin hit PCM kind=" + kind + " rawSamples=" + raw.length
                    + " trimmedSamples=" + trimmed.length + " rate=" + meta[0] + " ch=" + meta[1]);
        }
        return any;
    }

    private static File findAudio(File dir, String stem) {
        for (String ext : new String[] { "ogg", "wav", "mp3", "m4a" }) {
            File f = new File(dir, stem + "." + ext);
            if (f.isFile() && f.length() > 64L) return f;
        }
        return null;
    }

    private static boolean loadAudioFromDir(File dir) {
        File clickF = findAudio(dir, "click");
        File dragF = findAudio(dir, "drag");
        File flickF = findAudio(dir, "flick");
        if (clickF == null && dragF == null && flickF == null) {
            clearAudio();
            return false;
        }
        synchronized (readySoundIds) {
            if (soundPool == null) {
                soundPool = new SoundPool.Builder()
                        .setMaxStreams(16)
                        .setAudioAttributes(new AudioAttributes.Builder()
                                .setUsage(AudioAttributes.USAGE_GAME)
                                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                .build())
                        .build();
                soundPool.setOnLoadCompleteListener(new SoundPool.OnLoadCompleteListener() {
                    @Override
                    public void onLoadComplete(SoundPool sp, int sampleId, int status) {
                        if (status == 0) {
                            synchronized (readySoundIds) {
                                readySoundIds.add(sampleId);
                            }
                        }
                    }
                });
            }
            if (clickSoundId != 0) soundPool.unload(clickSoundId);
            if (dragSoundId != 0) soundPool.unload(dragSoundId);
            if (flickSoundId != 0) soundPool.unload(flickSoundId);
            readySoundIds.clear();

            clickSoundId = clickF != null ? soundPool.load(clickF.getAbsolutePath(), 1) : 0;
            dragSoundId = dragF != null ? soundPool.load(dragF.getAbsolutePath(), 1) : 0;
            flickSoundId = flickF != null ? soundPool.load(flickF.getAbsolutePath(), 1) : 0;
            audioReady = (clickSoundId != 0 || dragSoundId != 0 || flickSoundId != 0);
            return audioReady;
        }
    }

    private static void clearAudio() {
        synchronized (readySoundIds) {
            audioReady = false;
            if (soundPool != null) {
                if (clickSoundId != 0) soundPool.unload(clickSoundId);
                if (dragSoundId != 0) soundPool.unload(dragSoundId);
                if (flickSoundId != 0) soundPool.unload(flickSoundId);
            }
            clickSoundId = 0;
            dragSoundId = 0;
            flickSoundId = 0;
            readySoundIds.clear();
        }
    }

    /** Called directly from native SEPlayer.PlayHit / PlayUnityFx hook on Unity gameplay thread!
     *  Phigros 4.1.0 hit sound indices: 7 = Click/Hold, 8 = Drag, 9 = Flick. */
    public static boolean playHitSoundFromNative(int idx) {
        if (!audioReady || soundPool == null) return false;
        int sid;
        if (idx == 7 || idx == 0) sid = clickSoundId;
        else if (idx == 8 || idx == 1) sid = dragSoundId != 0 ? dragSoundId : clickSoundId;
        else if (idx == 9 || idx == 2) sid = flickSoundId != 0 ? flickSoundId : clickSoundId;
        else return false;
        if (sid == 0) return false;
        synchronized (readySoundIds) {
            if (!readySoundIds.contains(sid)) return false;
        }
        soundPool.play(sid, 0.95f, 0.95f, 1, 0, 1.0f);
        return true;
    }

    private static void deleteRecursive(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) deleteRecursive(k);
            }
        }
        f.delete();
    }
}
