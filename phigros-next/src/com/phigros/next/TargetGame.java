package com.phigros.next;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Build;

/**
 * Resolves the installed target-game build and picks the matching data assets
 * (chart catalog / all-AP template / offset catalog). Works both from inside the
 * game process and from the standalone module app (queries the game package).
 *
 * The module hooks both 4.1.0 (161) and 4.2.0 (163); the save / RKS / catalog
 * features must use the data set that matches the game actually installed.
 */
public final class TargetGame {
    private TargetGame() {}

    /** Installed target-game versionCode (newest known build when undetectable). */
    public static int versionCode(Context context) {
        String[] pkgs = { "com.PigeonGames.Phigros", "com.PigeonGames.Phigros.offline", context.getPackageName() };
        for (String pkg : pkgs) {
            try {
                PackageInfo pi = context.getPackageManager().getPackageInfo(pkg, 0);
                long code = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
                if (code > 0) return (int) code;
            } catch (Throwable ignored) {
                // package not present; try next
            }
        }
        return 163;
    }

    public static boolean is420(Context context) { return versionCode(context) >= 163; }

    public static String chartCatalog(Context context) {
        return is420(context) ? "chart-catalog-420.tsv" : "chart-catalog.tsv";
    }

    public static String allApTemplate(Context context) {
        return is420(context) ? "all-ap-420.xml" : "all-ap-410.xml";
    }

    public static String offsetsCatalog(Context context) {
        return "offsets-" + versionCode(context) + ".tsv";
    }
}
