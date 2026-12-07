package com.phigros.next;

import android.content.Context;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Reads assets packaged inside this module's own APK.
 *
 * Inside an Xposed/LSPosed hook, the host app's Context.getAssets() opens the
 * host game's APK, not the module APK. Keeping modulePath from initZygote lets
 * Catalog and SaveService read offsets-161.tsv, chart-catalog.tsv, and
 * all-ap-410.xml reliably from the module itself.
 */
public final class ModuleAssets {
    private static volatile String modulePath;

    private ModuleAssets() {}

    public static void init(String apkPath) {
        if (apkPath != null && !apkPath.isEmpty()) {
            modulePath = apkPath;
        }
    }

    public static String modulePath() {
        return modulePath;
    }

    /** Open an asset by relative path under assets/ (e.g. "offsets-161.tsv"). */
    public static InputStream open(Context context, String name) throws IOException {
        if (Store.EMBEDDED_OFFLINE_MODE && context != null) {
            try {
                return context.getAssets().open(name);
            } catch (Exception ignored) {
                // Fall through to modulePath lookup.
            }
        }
        String path = modulePath;
        if (path != null && new File(path).isFile()) {
            return openFromApk(path, name);
        }
        if (context != null) {
            try {
                Context mod = context.createPackageContext("com.phigros.next", Context.CONTEXT_IGNORE_SECURITY);
                String src = mod.getApplicationInfo().sourceDir;
                if (src != null && new File(src).isFile()) {
                    modulePath = src;
                    return openFromApk(src, name);
                }
            } catch (Exception ignored) {
                // Fall through to direct AssetManager (standalone app or unit test).
            }
            return context.getAssets().open(name);
        }
        throw new IOException("Module APK path unavailable for asset: " + name);
    }

    private static InputStream openFromApk(String apkPath, String name) throws IOException {
        String entryName = name.startsWith("assets/") ? name : "assets/" + name;
        try (ZipFile zip = new ZipFile(apkPath)) {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null) {
                throw new IOException("Asset not found in module APK: " + entryName);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(4096, Math.min(entry.getSize(), 4 * 1024 * 1024)));
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            }
            return new ByteArrayInputStream(out.toByteArray());
        }
    }
}
