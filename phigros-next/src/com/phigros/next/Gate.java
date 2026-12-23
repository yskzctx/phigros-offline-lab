package com.phigros.next;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.os.Build;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileReader;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Strict target gate for the Phigros builds this module has recovered offsets for.
 *
 * The list of accepted builds lives in the native offset table
 * (native/version_spec.h) so a new game build is added in one place; this class
 * only mirrors it to give the UI a readable refusal instead of a silent no-op.
 */
public final class Gate {
    /** Default build when the native library cannot be queried. */
    public static final long VERSION = 161L;
    public static final String HASH = "b216f4163d5394aae7be3e4b9fbca48fafdca78a19ed3259eab88dff347d1145";

    /** Builds with a recovered offset table and their libil2cpp.so digest. */
    private static final long[] BUILDS = { 161L, 163L };
    private static final String[] BUILDS_LABEL = { "4.1.0（161）", "4.2.0（163）" };
    private static final String[] BUILDS_HASH = {
        "b216f4163d5394aae7be3e4b9fbca48fafdca78a19ed3259eab88dff347d1145",
        "120a2ae2e5e4d745fe874d81953d20ff1266987edcdf9a046db735e63fbd00d1",
    };

    private Gate() {}

    /** Installed game version code, or -1 when it cannot be read. */
    public static long installedVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception error) {
            return -1L;
        }
    }

    private static int supportedIndex(long version) {
        for (int i = 0; i < BUILDS.length; i++) {
            if (BUILDS[i] == version) return i;
        }
        return -1;
    }

    /** Readable list of accepted builds, e.g. "4.1.0（161）". */
    public static String supportedSummary() {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < BUILDS_LABEL.length; i++) {
            if (i > 0) out.append(" / ");
            out.append(BUILDS_LABEL[i]);
        }
        return out.toString();
    }

    /** Fast metadata-only version check (safe on both real phones and emulators). */
    public static String checkVersion(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            long version = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
            if (supportedIndex(version) < 0) {
                return "需要 Phigros " + supportedSummary() + "，当前是 " + info.versionName
                        + "（" + version + "）· 该版本尚未适配";
            }
            return null;
        } catch (Exception error) {
            return "无法读取游戏版本：" + error.getClass().getSimpleName();
        }
    }

    /**
     * Verify libil2cpp.so SHA-256 on disk or inside the APK/split APK.
     * Never blocks the UI thread; call only from the background init thread.
     */
    public static String verifyLibraryHash(Context context) {
        try {
            int index = supportedIndex(installedVersionCode(context));
            if (index < 0) {
                return "该游戏版本尚未适配，已跳过钩子安装";
            }
            String hash = hashLibrary(context);
            if (hash == null) {
                // On translated emulators the APK/library path may be virtualized;
                // native prologue verification of all 10 hooks still guards memory writes.
                return arm64Process() ? "没有找到可校验的 libil2cpp.so" : null;
            }
            if (!BUILDS_HASH[index].equals(hash)) {
                return "游戏原生库 SHA-256 不匹配，拒绝安装钩子";
            }
            return null;
        } catch (Exception error) {
            return arm64Process() ? ("无法校验原生库：" + error.getClass().getSimpleName()) : null;
        }
    }

    public static boolean arm64Process() {
        return Build.SUPPORTED_ABIS.length > 0 && "arm64-v8a".equals(Build.SUPPORTED_ABIS[0]);
    }

    private static String hashLibrary(Context context) throws Exception {
        // 1. Try extracted native library dir first (fastest direct read).
        ApplicationInfo ai = context.getApplicationInfo();
        if (ai.nativeLibraryDir != null) {
            File extracted = new File(ai.nativeLibraryDir, "libil2cpp.so");
            if (extracted.isFile() && extracted.canRead()) {
                try (InputStream in = new FileInputStream(extracted)) {
                    return digest(in);
                }
            }
        }
        // 2. Try /proc/self/maps direct .so path (skip apk!/ entries).
        try (BufferedReader reader = new BufferedReader(new FileReader("/proc/self/maps"))) {
            String line;
            while ((line = reader.readLine()) != null) {
                int at = line.indexOf('/');
                if (at < 0 || !line.contains("libil2cpp.so")) continue;
                String path = line.substring(at).trim();
                if (!path.contains("!/")) {
                    File f = new File(path);
                    if (f.isFile() && f.canRead()) {
                        try (InputStream in = new FileInputStream(f)) {
                            return digest(in);
                        }
                    }
                }
                break;
            }
        } catch (Exception ignored) {
            // Fall through to APK zip inspection.
        }
        // 3. Modern Android extractNativeLibs=false: hash inside base/split APK.
        List<String> apks = new ArrayList<String>();
        if (ai.sourceDir != null) apks.add(ai.sourceDir);
        if (ai.splitSourceDirs != null) {
            for (String s : ai.splitSourceDirs) {
                if (s != null) apks.add(s);
            }
        }
        for (String apkPath : apks) {
            File f = new File(apkPath);
            if (!f.isFile() || !f.canRead()) continue;
            try (ZipFile zip = new ZipFile(f)) {
                ZipEntry entry = zip.getEntry("lib/arm64-v8a/libil2cpp.so");
                if (entry != null) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        return digest(in);
                    }
                }
            }
        }
        return null;
    }

    private static String digest(InputStream in) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[262144];
        int n;
        while ((n = in.read(buffer)) != -1) {
            digest.update(buffer, 0, n);
        }
        StringBuilder out = new StringBuilder(64);
        for (byte value : digest.digest()) {
            out.append(String.format("%02x", value & 255));
        }
        return out.toString();
    }
}
