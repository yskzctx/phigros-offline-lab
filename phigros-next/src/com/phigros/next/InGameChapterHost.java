package com.phigros.next;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.ParcelFileDescriptor;
import android.os.ResultReceiver;
import android.util.Log;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * In-game Custom Chapters & Phira Custom Charts host running inside com.PigeonGames.Phigros.
 *
 * Pulls `applied_bundle.zip` (explicitly committed by the user via "保存并应用") from com.phigros.next
 * via Binder ParcelFileDescriptor, pushes chapters/songs/covers to native chapter_engine.h, and
 * decodes custom song audio (.ogg/.mp3/.wav/.m4a) on-demand to float PCM for Unity AudioClip.
 */
public final class InGameChapterHost {
    private static final String TAG = "PhigrosNext";
    private static final Object SYNC_LOCK = new Object();
    private static volatile boolean syncRunning = false;
    private static int syncRetryCount = 0;
    private static final int MAX_SYNC_RETRIES = 3;

    /**
     * Longest edge for decoded custom covers. Song-select thumbnails are drawn far smaller than
     * this, and every cover is held resident as raw RGBA until its texture is built, so 512 keeps
     * a full library at a quarter of the memory 1024 used (1 MB vs 4 MB per cover) with no visible
     * difference. inSampleSize only halves, so this is the next step below the old value.
     */
    private static final int COVER_MAX_DIM = 512;

    /**
     * Memory budget for pre-decoded song audio kept resident for the session (roughly 6-11 songs).
     * Songs beyond it still work: they fall back to decoding on demand, exactly as before.
     */
    private static final long PREDECODED_AUDIO_BUDGET_BYTES = 256L * 1024L * 1024L;
    private static long predecodedAudioBytes = 0;

    private static volatile int loadedRev = -1;
    private static volatile int loadedCustomChapterCount = 0;
    private static volatile int loadedCustomSongCount = 0;
    private static final Map<String, File> songMusicFiles = new HashMap<>();

    private static HandlerThread cbThread;
    private static Handler cbHandler;
    private static final ExecutorService AUDIO_DECODE_EXEC = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "phigros-audio-decode");
            t.setDaemon(true);
            return t;
        }
    });

    private static final Object DECODE_FUTURE_LOCK = new Object();
    private static java.util.concurrent.Future<?> activeDecodeFuture = null;
    private static String activeDecodeKey = "";

    private InGameChapterHost() {}

    public static String summary() {
        if (loadedRev <= 0) return "未同步自制章节";
        return "已应用 " + loadedCustomChapterCount + " 个自制章节 · " + loadedCustomSongCount + " 首自制谱";
    }

    public static void forceResyncAsync(final Context gameCtx) {
        loadedRev = -1;
        syncAndApplyAsync(gameCtx);
    }

    public static void syncAndApplyAsync(final Context gameCtx) {
        if (gameCtx == null || !Native.loaded) return;
        /*
         * Coalesce: onActivityResumed and backend-ready can both fire while an earlier sync is
         * still pulling/unpacking. Starting another thread would only repeat the unpack work.
         * The in-flight sync re-reads the wanted revision under the lock, so nothing is missed.
         */
        if (syncRunning) return;
        syncRunning = true;
        final Context app = gameCtx.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    syncAndApplyBlocking(app);
                } finally {
                    syncRunning = false;
                }
            }
        }, "phigros-chapter-sync");
        t.setDaemon(true);
        t.start();
    }

    /**
     * If the bundle could not be pulled this time (module app not ready, provider cold), try again
     * a few times with backoff instead of waiting for the user to leave and re-enter the game.
     * Bounded so a missing/uninstalled module app can never cause an endless retry loop.
     */
    private static void scheduleRetry(final Context gameCtx) {
        final int attempt;
        synchronized (SYNC_LOCK) {
            if (syncRetryCount >= MAX_SYNC_RETRIES) return;
            attempt = ++syncRetryCount;
        }
        final long delayMs = 1500L * attempt;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(delayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                }
                if (!syncRunning) syncAndApplyAsync(gameCtx);
            }
        }, "phigros-chapter-retry");
        t.setDaemon(true);
        t.start();
    }

    private static void syncAndApplyBlocking(Context gameCtx) {
        synchronized (SYNC_LOCK) {
            try {
                Store cfg = Store.load(gameCtx);
                int wantedRev = cfg.chaptersRev;
                if (wantedRev <= 0) {
                    if (loadedRev != 0) {
                        Native.clearChapters();
                        loadedRev = 0;
                        loadedCustomChapterCount = 0;
                        loadedCustomSongCount = 0;
                    }
                    return;
                }
                if (wantedRev == loadedRev) return;

                File rootDir = new File(gameCtx.getCacheDir(), "phigros_next_chapters");
                File revFile = new File(rootDir, "rev.txt");
                File manifestFile = new File(rootDir, "manifest.json");
                int diskRev = 0;
                if (revFile.isFile()) {
                    try {
                        diskRev = Integer.parseInt(new String(Files.readAllBytes(revFile.toPath()), StandardCharsets.UTF_8).trim());
                    } catch (Throwable ignored) {}
                }

                int manifestVer = 0;
                if (manifestFile.isFile()) {
                    try {
                        JSONObject existingManifest = new JSONObject(
                                new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8));
                        manifestVer = existingManifest.optInt("version", 1);
                    } catch (Throwable ignored) {}
                }

                boolean pulledOk = true;
                if (diskRev != wantedRev || !manifestFile.isFile() || manifestVer < 3) {
                    pulledOk = pullBundleFromModule(gameCtx, rootDir, wantedRev);
                    if (!pulledOk) {
                        Log.w(TAG, "pull chapters bundle failed rev=" + wantedRev
                                + (manifestFile.isFile() ? "; keeping cached manifest" : "; no cached manifest"));
                        if (!manifestFile.isFile()) {
                            scheduleRetry(gameCtx);
                            return;
                        }
                        /* Cached data stays fully usable; just remember to retry for the newer rev. */
                        scheduleRetry(gameCtx);
                    } else {
                        synchronized (SYNC_LOCK) { syncRetryCount = 0; }
                    }
                }
                if (!manifestFile.isFile()) return;

                JSONObject manifest = new JSONObject(new String(Files.readAllBytes(manifestFile.toPath()), StandardCharsets.UTF_8));
                JSONArray chapters = manifest.optJSONArray("chapters");
                JSONArray songs = manifest.optJSONArray("songs");

                Native.clearChapters();
                songMusicFiles.clear();
                predecodedAudioBytes = 0;

                int customSongCount = 0;
                if (songs != null) {
                    for (int i = 0; i < songs.length(); i++) {
                        JSONObject so = songs.optJSONObject(i);
                        if (so == null) continue;
                        String id = so.optString("id", "");
                        String songsId = so.optString("songsId", "");
                        if (songsId.isEmpty()) continue;

                        JSONArray diffsArr = so.optJSONArray("difficulties");
                        int dCount = (diffsArr != null && diffsArr.length() > 0) ? Math.min(4, diffsArr.length()) : 1;
                        String[] dLabels = new String[dCount];
                        float[] dValues = new float[dCount];
                        String[] dCharters = new String[dCount];
                        String[] dPaths = new String[dCount];
                        if (diffsArr != null && diffsArr.length() > 0) {
                            for (int di = 0; di < dCount; di++) {
                                JSONObject doObj = diffsArr.optJSONObject(di);
                                dLabels[di] = doObj != null ? doObj.optString("label", "IN") : "IN";
                                dValues[di] = doObj != null ? (float) doObj.optDouble("difficulty", 15.0) : 15.0f;
                                dCharters[di] = doObj != null ? doObj.optString("charter", "Phira Charter") : "Phira Charter";
                                String ce = doObj != null ? doObj.optString("chartEntry", "") : "";
                                dPaths[di] = !ce.isEmpty() ? new File(rootDir, ce).getAbsolutePath() : "";
                            }
                        } else {
                            String ce = so.optString("chartEntry", "");
                            dLabels[0] = "IN";
                            dValues[0] = (float) so.optDouble("difficulty", 15.0);
                            dCharters[0] = so.optString("charter", "Phira Charter");
                            dPaths[0] = !ce.isEmpty() ? new File(rootDir, ce).getAbsolutePath() : "";
                        }

                        String musicEntry = so.optString("musicEntry", "");
                        if (!musicEntry.isEmpty()) {
                            File mf = new File(rootDir, musicEntry);
                            if (mf.isFile() && mf.length() > 128L) {
                                if (musicEntry.endsWith(".pnxp")) {
                                    /* Pre-decoded at apply time: publish the samples so playback never decodes. */
                                    publishPnxpToNative(songsId, mf);
                                } else {
                                    songMusicFiles.put(songsId, mf);
                                    songMusicFiles.put("PNX_MUSIC_" + id, mf);
                                }
                            }
                        }

                        String coverEntry = so.optString("coverEntry", "");
                        if (!coverEntry.isEmpty()) {
                            uploadCoverFile("PNX_COVER_SONG_" + id, new File(rootDir, coverEntry), COVER_MAX_DIM);
                        }

                        Native.addCustomSong(
                                id,
                                songsId,
                                so.optString("title", "Custom Chart"),
                                so.optString("composer", "Unknown"),
                                so.optString("illustrator", "Phira Illustrator"),
                                dLabels,
                                dValues,
                                dCharters,
                                dPaths
                        );
                        customSongCount++;
                    }
                }

                int customChapterCount = 0;
                int editedBuiltInCount = 0;
                if (chapters != null) {
                    for (int i = 0; i < chapters.length(); i++) {
                        JSONObject co = chapters.optJSONObject(i);
                        if (co == null) continue;
                        boolean builtIn = co.optBoolean("builtIn", true);
                        boolean edited = co.optBoolean("edited", false);
                        if (builtIn && !edited) continue;

                        String id = co.optString("id", "");
                        String code = co.optString("code", "");
                        if (code.isEmpty()) continue;

                        String coverEntry = co.optString("coverEntry", "");
                        String coverKey = "";
                        if (!coverEntry.isEmpty()) {
                            coverKey = "PNX_COVER_CH_" + id;
                            if (!uploadCoverFile(coverKey, new File(rootDir, coverEntry), COVER_MAX_DIM)) {
                                coverKey = "";
                            }
                        }

                        JSONArray sArr = co.optJSONArray("songIds");
                        String[] songIds = new String[sArr != null ? sArr.length() : 0];
                        for (int j = 0; j < songIds.length; j++) {
                            songIds[j] = sArr.optString(j, "");
                        }

                        Native.addChapterConfig(
                                code,
                                builtIn,
                                co.optBoolean("hidden", false),
                                co.optString("title", code),
                                co.optString("subTitle", ""),
                                coverKey,
                                songIds
                        );
                        if (!builtIn) customChapterCount++;
                        else editedBuiltInCount++;
                    }
                }

                Native.commitChapters(wantedRev);
                loadedRev = pulledOk ? wantedRev : -1;
                loadedCustomChapterCount = customChapterCount;
                loadedCustomSongCount = customSongCount;
                Log.i(TAG, "in-game chapters loaded rev=" + wantedRev
                        + " customChapters=" + customChapterCount
                        + " editedBuiltIn=" + editedBuiltInCount
                        + " customSongs=" + customSongCount);
            } catch (Throwable t) {
                Log.e(TAG, "in-game chapter sync failed", t);
            }
        }
    }

    private static synchronized Handler ensureCbHandler() {
        if (cbHandler == null) {
            cbThread = new HandlerThread("phigros-chapter-cb");
            cbThread.start();
            cbHandler = new Handler(cbThread.getLooper());
        }
        return cbHandler;
    }

    private static boolean pullBundleFromModule(Context gameCtx, File destDir, int rev) {
        ParcelFileDescriptor pfd = null;
        if (Store.EMBEDDED_OFFLINE_MODE) {
            try {
                if (!com.phigros.next.ui.PhiraChartBundleBuilder.isAppliedBundleUpToDateFast(gameCtx)) {
                    com.phigros.next.ui.PhiraChartBundleBuilder.rebuildAppliedBundleInPlaceIfOutdated(gameCtx);
                }
                File bundleZip = new File(new File(gameCtx.getFilesDir(), "phigros_chapters"), "applied_bundle.zip");
                if (!bundleZip.isFile() || bundleZip.length() <= 32L) {
                    return false;
                }
                pfd = ParcelFileDescriptor.open(bundleZip, ParcelFileDescriptor.MODE_READ_ONLY);
            } catch (Throwable t) {
                Log.w(TAG, "local embedded bundle open failed", t);
                return false;
            }
        } else {
            try {
                Bundle b = gameCtx.getContentResolver().call(
                        SaveBridgeProvider.CONTENT_URI,
                        SaveBridgeProvider.METHOD_PULL_CHAPTERS,
                        null,
                        null);
                if (b != null && b.getBoolean("ok", false)) {
                    pfd = b.getParcelable("pfd");
                }
            } catch (Throwable t) {
                Log.w(TAG, "ContentProvider pull_chapters failed, falling back to broadcast: " + t.getMessage());
            }

            if (pfd == null) {
                final CountDownLatch latch = new CountDownLatch(1);
                final AtomicReference<Bundle> replyRef = new AtomicReference<>(null);
                ResultReceiver rr = new ResultReceiver(ensureCbHandler()) {
                    @Override
                    protected void onReceiveResult(int resultCode, Bundle resultData) {
                        replyRef.set(resultData);
                        latch.countDown();
                    }
                };

                Intent req = new Intent(MenuNotificationReceiver.ACTION_PULL_CHAPTERS);
                req.setComponent(new ComponentName(Store.MODULE_PKG, MenuNotificationReceiver.class.getName()));
                req.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
                req.putExtra("cb", rr);
                gameCtx.sendBroadcast(req);

                try {
                    if (!latch.await(25000L, TimeUnit.MILLISECONDS)) {
                        Log.w(TAG, "timeout waiting for chapters bundle FD");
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
            }
        }

        /*
         * Atomic unpack: extract into a sibling temp dir first, validate manifest.json is parseable,
         * then swap it in. A failure midway (interrupted FD, disk full) therefore never destroys the
         * previously working data, which used to cause "custom chapters vanished after a bad sync".
         */
        File staging = new File(destDir.getParentFile(), destDir.getName() + ".staging");
        File backup = new File(destDir.getParentFile(), destDir.getName() + ".backup");
        try {
            deleteRecursive(staging);
            if (!staging.mkdirs()) {
                Log.e(TAG, "cannot create chapter staging dir");
                return false;
            }

            byte[] buf = new byte[65536];
            int extracted = 0;
            try (FileInputStream fis = new FileInputStream(pfd.getFileDescriptor());
                 ZipInputStream zis = new ZipInputStream(fis)) {
                ZipEntry entry;
                while ((entry = zis.getNextEntry()) != null) {
                    if (!entry.isDirectory()) {
                        String leaf = entry.getName();
                        int slash = leaf.lastIndexOf('/');
                        if (slash >= 0) leaf = leaf.substring(slash + 1);
                        if (!leaf.isEmpty() && !leaf.contains("..") && leaf.indexOf('/') < 0 && leaf.indexOf('\\') < 0) {
                            File out = new File(staging, leaf);
                            try (FileOutputStream fos = new FileOutputStream(out)) {
                                int n;
                                while ((n = zis.read(buf)) > 0) fos.write(buf, 0, n);
                            }
                            extracted++;
                        }
                    }
                    zis.closeEntry();
                }
            }
            if (extracted == 0) {
                Log.w(TAG, "chapters bundle contained no files");
                deleteRecursive(staging);
                return false;
            }
            File stagedManifest = new File(staging, "manifest.json");
            if (!stagedManifest.isFile()) {
                Log.w(TAG, "chapters bundle has no manifest.json");
                deleteRecursive(staging);
                return false;
            }
            try {
                new JSONObject(new String(Files.readAllBytes(stagedManifest.toPath()), StandardCharsets.UTF_8));
            } catch (Throwable t) {
                Log.w(TAG, "chapters bundle manifest.json is corrupt", t);
                deleteRecursive(staging);
                return false;
            }
            try (FileOutputStream fos = new FileOutputStream(new File(staging, "rev.txt"))) {
                fos.write(Integer.toString(rev).getBytes(StandardCharsets.UTF_8));
            }

            /* Swap: current -> backup, staging -> current, then drop backup. */
            deleteRecursive(backup);
            if (destDir.exists() && !destDir.renameTo(backup)) {
                Log.w(TAG, "cannot move current chapter dir aside; replacing in place");
                deleteRecursive(destDir);
            }
            if (!staging.renameTo(destDir)) {
                Log.e(TAG, "cannot promote chapter staging dir");
                deleteRecursive(staging);
                if (backup.exists() && !destDir.exists()) backup.renameTo(destDir);
                return false;
            }
            deleteRecursive(backup);
            return true;
        } catch (Throwable t) {
            Log.e(TAG, "unpack chapters bundle failed", t);
            deleteRecursive(staging);
            if (backup.exists() && !destDir.exists()) backup.renameTo(destDir);
            return false;
        } finally {
            try { pfd.close(); } catch (Throwable ignored) {}
        }
    }

    /**
     * Parses a .pnxp file (see PhiraChartBundleBuilder) and hands its PCM to native under the
     * PNX_MUSIC_ lookup key that the set_Clip hook uses for both preview and play. Runs on the sync
     * thread; the file is read once and never touched again at play time.
     */
    private static void publishPnxpToNative(String songsId, File pnxp) {
        try {
            if (!pnxp.isFile()) return;
            long fileLen = pnxp.length();
            if (fileLen <= 16L) return;
            /* Read the 16-byte header only; the PCM body stays out of the Java heap. */
            byte[] head = new byte[16];
            try (java.io.InputStream in = new java.io.FileInputStream(pnxp)) {
                if (in.read(head) != 16) return;
                if (head[0] != 'P' || head[1] != 'N' || head[2] != 'X' || head[3] != 'P') return;
            }
            ByteBuffer bb = ByteBuffer.wrap(head).order(ByteOrder.LITTLE_ENDIAN);
            int rate = bb.getInt(4);
            int ch = bb.getInt(8);
            int total = bb.getInt(12);
            if (rate <= 0 || ch <= 0 || total <= 0) return;
            long bytes = (long) total * 2L;
            if (16L + bytes > fileLen) return;
            if (predecodedAudioBytes + bytes > PREDECODED_AUDIO_BUDGET_BYTES) {
                Log.i(TAG, "pre-decoded audio budget reached; " + songsId + " will decode on demand");
                return;
            }
            String musicKey = "PNX_MUSIC_" + songsId.substring("PNX_SONG_".length());
            /*
             * Let native read the file. The old path materialised the whole .pnxp as byte[]
             * and then as short[], so a 22 MB file was on the Java heap twice at once and
             * pushed the game past the 256 MB heap ceiling.
             */
            if (Native.publishPredecodedAudioFile(musicKey, pnxp.getAbsolutePath())) {
                predecodedAudioBytes += bytes;
            } else {
                Log.w(TAG, "publish pre-decoded audio failed for " + songsId);
            }
        } catch (Throwable t) {
            Log.w(TAG, "publish pre-decoded audio failed for " + songsId + ": " + t.getMessage());
        }
    }

    private static boolean uploadCoverFile(String coverKey, File file, int maxDim) {
        if (!file.isFile() || file.length() <= 64L) return false;
        BitmapFactory.Options b = new BitmapFactory.Options();
        b.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), b);
        if (b.outWidth <= 0 || b.outHeight <= 0) return false;
        int sample = 1;
        while (Math.max(b.outWidth / sample, b.outHeight / sample) > maxDim && sample < 16) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        if (bmp == null) return false;
        try {
            int w = bmp.getWidth();
            int h = bmp.getHeight();
            /*
             * Android packs ARGB_8888 as a little-endian int in native memory, so the raw bytes are
             * R,G,B,A in order - exactly the layout the native side wants. copyPixelsToBuffer writes
             * those raw bytes, letting us skip the int[] pass entirely. On a (hypothetical) big-endian
             * device fall back to the portable per-pixel path so colours can never come out swapped.
             * Rows are flipped to match Unity's bottom-left origin either way.
             */
            int rowBytes = w * 4;
            byte[] rgba = new byte[rowBytes * h];
            if (ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN) {
                ByteBuffer src = ByteBuffer.allocateDirect(rowBytes * h).order(ByteOrder.LITTLE_ENDIAN);
                bmp.copyPixelsToBuffer(src);
                src.rewind();
                byte[] row = new byte[rowBytes];
                for (int y = 0; y < h; y++) {
                    src.position((h - 1 - y) * rowBytes);
                    src.get(row);
                    System.arraycopy(row, 0, rgba, y * rowBytes, rowBytes);
                }
            } else {
                int[] argb = new int[w * h];
                bmp.getPixels(argb, 0, w, 0, 0, w, h);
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
            }
            Native.uploadChapterCover(coverKey, rgba, w, h);
            return true;
        } finally {
            bmp.recycle();
        }
    }

    /**
     * Called directly from native AddressableAudioSource.set_Clip hook when playing/previewing
     * a custom Phira song (`PNX_MUSIC_<id>` or `PNX_SONG_<id>`).
     * Launches asynchronous decode on background thread so the Unity main thread never freezes.
     */
    public static void requestDecodeAudioAsync(final String key, final int gen) {
        if (key == null || key.isEmpty()) {
            Native.pcmStageFinish(gen, false, 0L);
            return;
        }
        synchronized (DECODE_FUTURE_LOCK) {
            activeDecodeKey = key;
            activeDecodeFuture = AUDIO_DECODE_EXEC.submit(new Runnable() {
                @Override
                public void run() {
                    decodeAudioWorker(key, gen);
                }
            });
        }
    }

    public static boolean decodeAudioSyncToNative(String key, int gen) {
        if (key == null || key.isEmpty()) return false;
        java.util.concurrent.Future<?> joinFuture = null;
        synchronized (DECODE_FUTURE_LOCK) {
            if (key.equals(activeDecodeKey) && activeDecodeFuture != null && !activeDecodeFuture.isDone()) {
                joinFuture = activeDecodeFuture;
            }
        }
        if (joinFuture != null) {
            try {
                joinFuture.get();
            } catch (Throwable t) {
                Log.w(TAG, "join in-flight audio decode failed: " + t.getMessage());
            }
        } else {
            decodeAudioWorker(key, gen);
        }
        return Native.isAudioGenCurrent(gen);
    }

    private static void decodeAudioWorker(String key, int gen) {
        long t0 = android.os.SystemClock.elapsedRealtime();
        boolean ok = false;
        File audioFile = null;
        synchronized (SYNC_LOCK) {
            audioFile = songMusicFiles.get(key);
            if (audioFile == null && key.startsWith("PNX_MUSIC_")) {
                audioFile = songMusicFiles.get("PNX_SONG_" + key.substring("PNX_MUSIC_".length()));
            }
        }
        if (audioFile == null || !audioFile.isFile()) {
            Native.pcmStageFinish(gen, false, android.os.SystemClock.elapsedRealtime() - t0);
            return;
        }

        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            if (!Native.isAudioGenCurrent(gen)) return;

            extractor.setDataSource(audioFile.getAbsolutePath());
            int trackIdx = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIdx = i;
                    format = f;
                    break;
                }
            }
            if (trackIdx < 0 || format == null) return;
            extractor.selectTrack(trackIdx);

            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            long durUs = format.containsKey(MediaFormat.KEY_DURATION)
                    ? format.getLong(MediaFormat.KEY_DURATION) : 0L;
            int expectedSamples = durUs > 0L
                    ? (int) Math.min(80_000_000L, (durUs * sampleRate / 1_000_000L) * channels + 65536L)
                    : 262144;
            if (!Native.pcmStageBegin(gen, sampleRate, channels, expectedSamples)) return;

            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            short[] chunk = new short[16384];
            long totalSamples = 0L;
            final long capShorts = 80_000_000L;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;

            while (!outputDone && totalSamples < capShorts && Native.isAudioGenCurrent(gen)) {
                boolean progressed = false;
                while (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(0L);
                    if (inIdx < 0) break;
                    progressed = true;
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    int read = extractor.readSampleData(inBuf, 0);
                    if (read < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        codec.queueInputBuffer(inIdx, 0, read, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }

                int outIdx = codec.dequeueOutputBuffer(info, 0L);
                while (true) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        Native.pcmStageUpdateMeta(gen, sampleRate, channels);
                        progressed = true;
                        outIdx = codec.dequeueOutputBuffer(info, 0L);
                        continue;
                    }
                    if (outIdx >= 0) {
                        progressed = true;
                        if (info.size > 0) {
                            ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            int shortsCount = info.size / 2;
                            if (shortsCount > 0) {
                                if (shortsCount > chunk.length) chunk = new short[shortsCount];
                                outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(chunk, 0, shortsCount);
                                if (!Native.pcmStageAppend(gen, chunk, shortsCount)) {
                                    totalSamples = capShorts;
                                    codec.releaseOutputBuffer(outIdx, false);
                                    break;
                                }
                                totalSamples += shortsCount;
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true;
                            break;
                        }
                        if (totalSamples >= capShorts) break;
                        outIdx = codec.dequeueOutputBuffer(info, 0L);
                        continue;
                    }
                    break;
                }

                if (!progressed && !outputDone && totalSamples < capShorts && Native.isAudioGenCurrent(gen)) {
                    int waitOut = codec.dequeueOutputBuffer(info, 2000L);
                    if (waitOut == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        Native.pcmStageUpdateMeta(gen, sampleRate, channels);
                    } else if (waitOut >= 0) {
                        if (info.size > 0) {
                            ByteBuffer outBuf = codec.getOutputBuffer(waitOut);
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            int shortsCount = info.size / 2;
                            if (shortsCount > 0) {
                                if (shortsCount > chunk.length) chunk = new short[shortsCount];
                                outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(chunk, 0, shortsCount);
                                if (!Native.pcmStageAppend(gen, chunk, shortsCount)) {
                                    totalSamples = capShorts;
                                } else {
                                    totalSamples += shortsCount;
                                }
                            }
                        }
                        codec.releaseOutputBuffer(waitOut, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) outputDone = true;
                    }
                }
            }
            ok = (totalSamples > 0L) && Native.isAudioGenCurrent(gen);
            long elapsed = android.os.SystemClock.elapsedRealtime() - t0;
            Log.i(TAG, "async audio worker key=" + key + " gen=" + gen + " ok=" + ok
                    + " samples=" + totalSamples + " elapsed=" + elapsed + "ms");
        } catch (Throwable t) {
            Log.e(TAG, "decodeAudioWorker failed for " + audioFile.getName(), t);
            ok = false;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) {}
            try { extractor.release(); } catch (Throwable ignored) {}
            Native.pcmStageFinish(gen, ok, android.os.SystemClock.elapsedRealtime() - t0);
        }
    }

    /**
     * Shared MediaExtractor + MediaCodec decoder turning any `.ogg/.mp3/.wav/.m4a` into float[] PCM.
     * Used by both custom chart playback (`InGameChapterHost`) and low-latency NativeAudio hit sounds (`InGameSkinHost`).
     */
    public static float[] decodeAudioFileToPcm(File audioFile, int[] outMeta, int maxBytes) {
        if (audioFile == null || !audioFile.isFile()) return null;
        int cap = maxBytes > 0 ? maxBytes : (68 * 1024 * 1024);
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            extractor.setDataSource(audioFile.getAbsolutePath());
            int trackIdx = -1;
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat f = extractor.getTrackFormat(i);
                String mime = f.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    trackIdx = i;
                    format = f;
                    break;
                }
            }
            if (trackIdx < 0 || format == null) return null;
            extractor.selectTrack(trackIdx);

            int sampleRate = format.containsKey(MediaFormat.KEY_SAMPLE_RATE)
                    ? format.getInteger(MediaFormat.KEY_SAMPLE_RATE) : 44100;
            int channels = format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)
                    ? format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) : 2;
            String mime = format.getString(MediaFormat.KEY_MIME);
            codec = MediaCodec.createDecoderByType(mime);
            codec.configure(format, null, null, 0);
            codec.start();

            int capShorts = Math.max(1, cap / 2);
            java.util.ArrayList<short[]> chunks = new java.util.ArrayList<>(128);
            int totalSamples = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean inputDone = false;
            boolean outputDone = false;

            while (!outputDone && totalSamples < capShorts) {
                boolean progressed = false;
                while (!inputDone) {
                    int inIdx = codec.dequeueInputBuffer(0L);
                    if (inIdx < 0) break;
                    progressed = true;
                    ByteBuffer inBuf = codec.getInputBuffer(inIdx);
                    int read = extractor.readSampleData(inBuf, 0);
                    if (read < 0) {
                        codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        codec.queueInputBuffer(inIdx, 0, read, extractor.getSampleTime(), 0);
                        extractor.advance();
                    }
                }
                long drainWait = progressed ? 0L : 2000L;
                int outIdx = codec.dequeueOutputBuffer(info, drainWait);
                while (true) {
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        MediaFormat of = codec.getOutputFormat();
                        if (of.containsKey(MediaFormat.KEY_SAMPLE_RATE)) sampleRate = of.getInteger(MediaFormat.KEY_SAMPLE_RATE);
                        if (of.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) channels = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT);
                        outIdx = codec.dequeueOutputBuffer(info, 0L);
                        continue;
                    }
                    if (outIdx >= 0) {
                        if (info.size > 0) {
                            ByteBuffer outBuf = codec.getOutputBuffer(outIdx);
                            outBuf.position(info.offset);
                            outBuf.limit(info.offset + info.size);
                            int shortsCount = info.size / 2;
                            if (shortsCount > 0) {
                                short[] chunk = new short[shortsCount];
                                outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(chunk);
                                chunks.add(chunk);
                                totalSamples += shortsCount;
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false);
                        if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true;
                            break;
                        }
                        if (totalSamples >= capShorts) break;
                        outIdx = codec.dequeueOutputBuffer(info, 0L);
                        continue;
                    }
                    break;
                }
            }

            if (totalSamples <= 0) return null;
            float[] floats = new float[totalSamples];
            int dst = 0;
            for (int c = 0; c < chunks.size(); c++) {
                short[] chunk = chunks.get(c);
                for (int s = 0; s < chunk.length; s++) {
                    floats[dst++] = chunk[s] / 32768.0f;
                }
            }
            if (outMeta != null && outMeta.length >= 2) {
                outMeta[0] = sampleRate;
                outMeta[1] = channels;
            }
            return floats;
        } catch (Throwable t) {
            Log.e(TAG, "decodeAudioFileToPcm failed for " + audioFile.getName(), t);
            return null;
        } finally {
            try { if (codec != null) { codec.stop(); codec.release(); } } catch (Throwable ignored) {}
            try { extractor.release(); } catch (Throwable ignored) {}
        }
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
