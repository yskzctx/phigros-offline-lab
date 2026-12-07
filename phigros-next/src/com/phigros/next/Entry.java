package com.phigros.next;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

/** Xposed / Vector entry point for Phigros 4.1.0 (161) backend & in-game menu shell. */
public final class Entry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    public void initZygote(StartupParam startup) {
        if (startup != null) {
            ModuleAssets.init(startup.modulePath);
        }
    }

    public void handleLoadPackage(final XC_LoadPackage.LoadPackageParam pkg) {
        if (!"com.PigeonGames.Phigros".equals(pkg.packageName) || !pkg.packageName.equals(pkg.processName)) {
            return;
        }
        XposedHelpers.findAndHookMethod(Application.class, "attach", Context.class, new XC_MethodHook() {
            protected void afterHookedMethod(MethodHookParam param) {
                Host.attach((Context) param.args[0], (Application) param.thisObject);
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "dispatchKeyEvent", KeyEvent.class, new XC_MethodHook() {
            protected void beforeHookedMethod(MethodHookParam param) {
                Activity act = (Activity) param.thisObject;
                KeyEvent ev = (KeyEvent) param.args[0];
                if (InGameMenuHost.onDispatchKeyEvent(act, ev)) {
                    param.setResult(Boolean.TRUE);
                }
            }
        });
        XposedHelpers.findAndHookMethod(Activity.class, "onNewIntent", Intent.class, new XC_MethodHook() {
            protected void afterHookedMethod(MethodHookParam param) {
                InGameMenuHost.onNewIntent((Activity) param.thisObject, (Intent) param.args[0]);
            }
        });
    }
}
