package com.phigros.next;

import android.app.Application;

/**
 * Application entrypoint used by the standalone offline modded edition (com.PigeonGames.Phigros.offline).
 * Enables dual-mode in-process operation so no Xposed/LSPosed framework or root is required.
 */
public final class OfflineApplication extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        Store.EMBEDDED_OFFLINE_MODE = true;
        ModuleAssets.init(getApplicationInfo().sourceDir);
        Host.attach(this, this);
    }
}
