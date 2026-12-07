package com.unity3d.player;

import android.app.Activity;
import android.content.Intent;
import android.view.KeyEvent;

/**
 * Compile-only stub for Unity's UnityPlayerActivity.
 * Never compiled into module or offline DEXes (provided at runtime by Phigros classes.dex).
 */
public class UnityPlayerActivity extends Activity {
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
    }
}
