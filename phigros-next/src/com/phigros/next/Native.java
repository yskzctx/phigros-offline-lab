package com.phigros.next;

import android.util.Log;

/** JNI bridge to libphigros_next.so. Safe across LSPosed, Vector, LSPatch, Android 10-17, and emulators. */
public final class Native {
    private static final String TAG = "PhigrosNext";
    static volatile boolean loaded;

    private Native() {}

    /**
     * Unified load path for both arm64 phones (Android 10-17) and x86_64/houdini emulators.
     * Must only be invoked AFTER libil2cpp.so is already mapped by Unity.
     *
     * Falls back to System.load("<moduleApk>!/lib/arm64-v8a/libphigros_next.so") when a
     * host ClassLoader/namespace hides the module's native lib dir (e.g. some LSPosed/LSPatch setups).
     */
    public static synchronized void loadAfterIl2cpp() {
        if (loaded) return;
        try {
            System.loadLibrary("phigros_next");
            loaded = true;
            return;
        } catch (UnsatisfiedLinkError first) {
            String apk = ModuleAssets.modulePath();
            if (apk == null || apk.isEmpty()) throw first;
            String direct = apk + "!/lib/arm64-v8a/libphigros_next.so";
            Log.i(TAG, "loadLibrary fallback -> " + direct);
            System.load(direct);
            loaded = true;
        }
    }

    public static void configure(int kind, int floor) {
        if (loaded) configureNative(kind, floor);
    }

    /**
     * Select the native offset table for the installed game build.
     * Returns false when this build has no recovered offsets yet, in which case
     * the module must stay inert instead of patching stale addresses.
     */
    public static boolean setVersion(int versionCode) {
        return loaded && setVersionNative(versionCode);
    }

    /** Game builds this module can hook; empty when the library is not loaded. */
    public static int[] supportedVersions() {
        int[] codes = loaded ? supportedVersionsNative() : null;
        return codes == null ? new int[0] : codes;
    }

    public static void configureAutoplay(boolean on, int mode, int targetScore, int targetAcc, boolean blockTouch) {
        if (loaded) configureAutoplayNative(on, mode, targetScore, targetAcc, blockTouch);
    }

    public static boolean configureForced(
            boolean on, int score, int accuracy,
            int perfect, int good, int bad, int miss, int combo,
            boolean earlyOn, int early, int late, int symbol) {
        return loaded && configureForcedNative(
                on, score, accuracy, perfect, good, bad, miss, combo, earlyOn, early, late, symbol);
    }

    /** Returns {ready (0/1), guardKind (0..3), rewrittenCount}. */
    public static int[] status() {
        return loaded ? statusNative() : new int[] {0, 0, 0};
    }

    /** 0 installed, 1 libil2cpp not ready yet, negative failed. */
    public static int installOwn() {
        return loaded ? installOwnNative() : 1;
    }

    /** Cleanly disarm protection and restore all patched prologues. */
    public static void unhookAll() {
        if (loaded) unhookAllNative();
    }

    /** Mapped base address of libil2cpp.so, or 0 if not mapped. */
    public static long baseAddress() {
        return loaded ? baseAddressNative() : 0L;
    }

    /** Verify live memory bytes at (il2cppBase + rva) against a cataloged 16-byte prologue. */
    public static boolean probePrologue(long rva, byte[] expectedPrefix) {
        return loaded && expectedPrefix != null && probePrologueNative(rva, expectedPrefix);
    }

    public static void uploadSkinSlot(int slot, byte[] rgba, int w, int h, int rawW, int sampleSize) {
        if (loaded && rgba != null) uploadSkinSlotNative(slot, rgba, w, h, rawW, sampleSize);
    }

    public static void commitSkin(int fxCols, int fxRows, int holdTailPx, int holdHeadPx,
            int holdTailMhPx, int holdHeadMhPx, float hitFxScale, int perfColorArgb, int goodColorArgb) {
        if (loaded) commitSkinNative(fxCols, fxRows, holdTailPx, holdHeadPx, holdTailMhPx, holdHeadMhPx, hitFxScale, perfColorArgb, goodColorArgb);
    }

    public static void setSkinAudioActive(boolean active) {
        if (loaded) setSkinAudioActiveNative(active);
    }

    public static void uploadSkinAudio(int kind, float[] pcm, int sampleRate, int channels) {
        if (loaded && pcm != null && pcm.length > 0) uploadSkinAudioNative(kind, pcm, sampleRate, channels);
    }

    public static void clearSkinAudio() {
        if (loaded) clearSkinAudioNative();
    }

    public static void clearSkin() {
        if (loaded) clearSkinNative();
    }

    public static int skinAudioMode() {
        try {
            return loaded ? skinAudioModeNative() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static void configureJudgeRules(int[] packed) {
        if (loaded) configureJudgeRulesNative(packed != null ? packed : new int[] {0});
    }

    public static void clearChapters() {
        if (loaded) clearChaptersNative();
    }

    public static void addCustomSong(String id, String songsId, String title, String composer,
            String illustrator, String[] diffLabels, float[] diffValues, String[] diffCharters, String[] diffChartPaths) {
        if (loaded) addCustomSongNative(id, songsId, title, composer, illustrator, diffLabels, diffValues, diffCharters, diffChartPaths);
    }

    public static void addChapterConfig(String code, boolean builtIn, boolean hidden,
            String title, String subTitle, String coverKey, String[] songIds) {
        if (loaded) addChapterConfigNative(code, builtIn, hidden, title, subTitle, coverKey, songIds);
    }

    public static void uploadChapterCover(String key, byte[] rgba, int w, int h) {
        if (loaded && rgba != null) uploadChapterCoverNative(key, rgba, w, h);
    }

    /** Hands pre-decoded song PCM (from a .pnxp file) to native so playback never decodes. */
    public static void publishPredecodedAudio(String key, int sampleRate, int channels, short[] samples) {
        if (loaded && samples != null && samples.length > 0) {
            publishPredecodedAudioNative(key, sampleRate, channels, samples);
        }
    }

    /**
     * Same as {@link #publishPredecodedAudio} but lets native read the .pnxp file directly.
     * A 22 MB .pnxp would otherwise exist twice on the Java heap (byte[] + short[]) at once,
     * which is what pushed the game into the 256 MB heap ceiling.
     * Returns false when native could not take the file.
     */
    public static boolean publishPredecodedAudioFile(String key, String pnxpPath) {
        if (!loaded || key == null || key.isEmpty() || pnxpPath == null || pnxpPath.isEmpty()) {
            return false;
        }
        return publishPredecodedAudioFileNative(key, pnxpPath);
    }

    public static void commitChapters(int rev) {
        if (loaded) commitChaptersNative(rev);
    }

    public static boolean isAudioGenCurrent(int gen) {
        return loaded && isAudioGenCurrentNative(gen);
    }

    public static boolean pcmStageBegin(int gen, int sampleRate, int channels, int expectedSamples) {
        return loaded && pcmStageBeginNative(gen, sampleRate, channels, expectedSamples);
    }

    public static boolean pcmStageAppend(int gen, short[] pcm, int count) {
        return loaded && pcm != null && count > 0 && pcmStageAppendNative(gen, pcm, count);
    }

    public static void pcmStageUpdateMeta(int gen, int sampleRate, int channels) {
        if (loaded) pcmStageUpdateMetaNative(gen, sampleRate, channels);
    }

    public static void pcmStageFinish(int gen, boolean ok, long decodeMs) {
        if (loaded) pcmStageFinishNative(gen, ok, decodeMs);
    }

    public static void setChapterDiagPath(String path) {
        if (loaded) setChapterDiagPathNative(path != null ? path : "");
    }

    public static String chapterDiag() {
        try {
            return loaded ? chapterDiagNative() : "";
        } catch (Throwable ignored) {
            return "";
        }
    }

    private static native void configureNative(int kind, int floor);
    private static native void configureAutoplayNative(boolean on, int mode, int targetScore, int targetAcc, boolean blockTouch);
    private static native boolean configureForcedNative(
            boolean on, int score, int accuracy,
            int perfect, int good, int bad, int miss, int combo,
            boolean earlyOn, int early, int late, int symbol);
    private static native int[] statusNative();
    private static native boolean setVersionNative(int versionCode);
    private static native int[] supportedVersionsNative();
    private static native int installOwnNative();
    private static native void unhookAllNative();
    private static native long baseAddressNative();
    private static native boolean probePrologueNative(long rva, byte[] expectedPrefix);
    private static native void uploadSkinSlotNative(int slot, byte[] rgba, int w, int h, int rawW, int sampleSize);
    private static native void commitSkinNative(int fxCols, int fxRows, int holdTailPx, int holdHeadPx,
            int holdTailMhPx, int holdHeadMhPx, float hitFxScale, int perfColorArgb, int goodColorArgb);
    private static native void setSkinAudioActiveNative(boolean active);
    private static native void uploadSkinAudioNative(int kind, float[] pcm, int sampleRate, int channels);
    private static native void clearSkinAudioNative();
    private static native void clearSkinNative();
    private static native int skinAudioModeNative();
    private static native void configureJudgeRulesNative(int[] packed);
    private static native void clearChaptersNative();
    private static native void addCustomSongNative(String id, String songsId, String title, String composer,
            String illustrator, String[] diffLabels, float[] diffValues, String[] diffCharters, String[] diffChartPaths);
    private static native void addChapterConfigNative(String code, boolean builtIn, boolean hidden,
            String title, String subTitle, String coverKey, String[] songIds);
    private static native void uploadChapterCoverNative(String key, byte[] rgba, int w, int h);
    private static native void publishPredecodedAudioNative(String key, int sampleRate, int channels, short[] samples);
    private static native boolean publishPredecodedAudioFileNative(String key, String pnxpPath);
    private static native void commitChaptersNative(int rev);
    private static native boolean isAudioGenCurrentNative(int gen);
    private static native boolean pcmStageBeginNative(int gen, int sampleRate, int channels, int expectedSamples);
    private static native boolean pcmStageAppendNative(int gen, short[] pcm, int count);
    private static native void pcmStageUpdateMetaNative(int gen, int sampleRate, int channels);
    private static native void pcmStageFinishNative(int gen, boolean ok, long decodeMs);
    private static native void setChapterDiagPathNative(String path);
    private static native String chapterDiagNative();
}
