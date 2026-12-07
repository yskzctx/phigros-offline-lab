package com.phigros.next;

import android.content.Context;
import android.content.Intent;
import android.view.KeyEvent;
import com.unity3d.player.UnityPlayerActivity;

/**
 * In-process UnityPlayerActivity wrapper for the standalone offline edition.
 * Forwards volume/back key events and notification-bar toggle intents directly to InGameMenuHost.
 */
public final class OfflineUnityActivity extends UnityPlayerActivity {
    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (InGameMenuHost.onDispatchKeyEvent(this, event)) {
            return true;
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        InGameMenuHost.onNewIntent(this, intent);
    }

    public static void launch(Context ctx) {
        if (ctx == null) return;
        Intent i = new Intent(ctx, OfflineUnityActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        ctx.startActivity(i);
    }
}
