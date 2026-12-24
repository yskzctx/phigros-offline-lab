package com.phigros.next;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.TypedValue;
import android.view.DisplayCutout;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.lang.ref.WeakReference;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Brand-new landscape-first HyperOS/MIUIX-style floating HUD controller for Phigros 4.1.0.
 *
 * Guarantees:
 *  1. 100% freshly authored pure native views + Canvas custom widgets (zero legacy code or WebView).
 *  2. Autoplay, Judgment Guard, Forced Result, and Floating Alpha remain strictly decoupled.
 *  3. Strict Draft -> Committed state diffing: nothing mutates Store or Native until user explicitly
 *     taps "保存并应用". Reverting edits back to committed automatically clears dirty indicator.
 *  4. In-place tab updates (sync closures) so ScrollView never jumps and EditText focus is preserved.
 */
public final class InGameMenuHost {
    private static final String TAG = "PhigrosNext";
    public static final String EXTRA_TOGGLE_MENU = "phigros_next_toggle_menu";

    private static final String[] TAB_TITLES = new String[] { "自动游玩", "判定保护", "强制结算", "状态与设置" };
    private static final int[] TAB_ICONS = new int[] {
            InGameMenuWidgets.ICON_AUTO,
            InGameMenuWidgets.ICON_GUARD,
            InGameMenuWidgets.ICON_FORCE,
            InGameMenuWidgets.ICON_STATUS
    };

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static WeakReference<Activity> activityRef = new WeakReference<>(null);

    /* Root & Window views */
    private static FrameLayout overlayRoot;
    private static FrameLayout floatBtnWrap;
    private static ImageView floatIconView;
    private static View floatDirtyDot;
    private static View edgeGripBar;

    private static FrameLayout windowBackdrop;
    private static LinearLayout menuWindow;
    private static TextView topCommittedBadge;
    private static TextView sidebarTriggerBadge;
    private static NavRowHolder[] navRows;

    private static ScrollView rightScroll;
    private static LinearLayout rightContentContainer;
    private static TextView dirtyStatusView;
    private static TextView resetBtn;
    private static TextView saveApplyBtn;

    /* Display & trigger runtime state */
    private static volatile int currentTrigger = Store.TRIGGER_FLOATING;
    private static volatile int currentAlphaPct = 85;
    private static boolean menuOpen = false;
    private static boolean dockedLeft = true;
    private static boolean edgeShrunk = false;
    private static int selectedTab = 0;

    /* Safe-area insets (for punch-hole / notch / gesture bar) */
    private static int safeLeftPx = 0;
    private static int safeTopPx = 0;
    private static int safeRightPx = 0;
    private static int safeBottomPx = 0;

    /* Committed vs Draft configuration state */
    private static DraftState committed = new DraftState();
    private static DraftState draft = new DraftState();
    private static boolean bindingUi = false;
    private static Runnable currentTabSync = null;

    private static final Runnable AUTO_SHRINK_RUNNABLE = new Runnable() {
        @Override
        public void run() {
            if (!menuOpen && currentTrigger == Store.TRIGGER_FLOATING && floatBtnWrap != null) {
                shrinkFloatToSide(true);
            }
        }
    };

    private InGameMenuHost() {}

    /* ========================================================================
     * Public Lifecycle & Trigger Entrypoints (Signatures Preserved)
     * ======================================================================== */

    private static boolean isTargetActivity(Activity activity) {
        return Host.isGameActivity(activity);
    }

    public static void onActivityResumed(final Activity activity) {
        if (!isTargetActivity(activity)) return;
        final Store cfg = Store.load(activity);
        currentTrigger = cfg.menuTrigger;
        currentAlphaPct = cfg.floatingAlpha;

        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                boolean hadPending = committed.countDiff(draft) > 0;
                DraftState latest = DraftState.fromStore(cfg);
                committed = latest.copy();
                if (!hadPending || overlayRoot == null) {
                    draft = latest.copy();
                }
                ensureAttached(activity);
                applyTriggerMode(activity);
                updateChromeState();
                consumeToggleIntentIfPresent(activity, activity.getIntent());
            }
        });
    }

    public static void onActivityPaused(final Activity activity) {
        if (!isTargetActivity(activity)) return;
        MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
    }

    public static void onActivityStopped(final Activity activity) {
        if (!isTargetActivity(activity)) return;
        SaveBridgeProvider.hideMenuNotificationFromGame(activity);
    }

    public static void onActivityDestroyed(final Activity activity) {
        if (!isTargetActivity(activity)) return;
        SaveBridgeProvider.hideMenuNotificationFromGame(activity);
        if (activityRef.get() == activity) {
            detachInternal();
        }
    }

    public static void onNewIntent(final Activity activity, final Intent intent) {
        if (!isTargetActivity(activity) || intent == null) return;
        if (!intent.getBooleanExtra(EXTRA_TOGGLE_MENU, false)) return;
        intent.removeExtra(EXTRA_TOGGLE_MENU);
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) return;
                ensureAttached(activity);
                toggleMenu(activity);
            }
        });
    }

    public static boolean onDispatchKeyEvent(final Activity activity, final KeyEvent event) {
        if (!isTargetActivity(activity) || event == null) return false;
        int code = event.getKeyCode();

        if (code == KeyEvent.KEYCODE_BACK && menuOpen) {
            if (event.getAction() == KeyEvent.ACTION_UP) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() { setMenuOpen(activity, false); }
                });
            }
            return true;
        }

        if (currentTrigger == Store.TRIGGER_VOLUME
                && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0) {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (activity.isFinishing() || activity.isDestroyed()) return;
                        ensureAttached(activity);
                        toggleMenu(activity);
                    }
                });
            }
            return true;
        }
        return false;
    }

    public static void toggleMenu(Activity activity) {
        setMenuOpen(activity, !menuOpen);
    }

    private static void consumeToggleIntentIfPresent(Activity activity, Intent intent) {
        if (intent != null && intent.getBooleanExtra(EXTRA_TOGGLE_MENU, false)) {
            intent.removeExtra(EXTRA_TOGGLE_MENU);
            toggleMenu(activity);
        }
    }

    /* ========================================================================
     * Draft State Model & Commit Pipeline
     * ======================================================================== */

    private static final class DraftState {
        boolean autoEnabled = false;
        int autoMode = 0; // 0=All AP, 1=Target Score, 2=Target Acc
        String autoTargetScore = "1000000";
        String autoTargetAcc = "100.00";
        boolean autoBlockTouch = true;
        String judgeRules = "";

        int guardKind = 0; // 0=off, 1=AP, 2=FC, 3=score floor
        String guardFloor = "900000";

        boolean forceOn = false;
        String forceScore = "1000000";
        String forceAcc = "100.00";
        String forcePerf = "0";
        String forceGood = "0";
        String forceBad = "0";
        String forceMiss = "0";
        String forceCombo = "0";
        boolean forceEarlyOn = false;
        String forceEarly = "0";
        String forceLate = "0";
        int forceSymbol = 0;

        int floatingAlpha = 85;

        DraftState copy() {
            DraftState c = new DraftState();
            c.autoEnabled = autoEnabled;
            c.autoMode = autoMode;
            c.autoTargetScore = autoTargetScore;
            c.autoTargetAcc = autoTargetAcc;
            c.autoBlockTouch = autoBlockTouch;
            c.judgeRules = judgeRules;
            c.guardKind = guardKind;
            c.guardFloor = guardFloor;
            c.forceOn = forceOn;
            c.forceScore = forceScore;
            c.forceAcc = forceAcc;
            c.forcePerf = forcePerf;
            c.forceGood = forceGood;
            c.forceBad = forceBad;
            c.forceMiss = forceMiss;
            c.forceCombo = forceCombo;
            c.forceEarlyOn = forceEarlyOn;
            c.forceEarly = forceEarly;
            c.forceLate = forceLate;
            c.forceSymbol = forceSymbol;
            c.floatingAlpha = floatingAlpha;
            return c;
        }

        static DraftState fromStore(Store s) {
            DraftState d = new DraftState();
            d.autoEnabled = s.autoEnabled;
            d.autoMode = s.autoMode;
            d.autoTargetScore = Integer.toString(s.autoTargetScore);
            d.autoTargetAcc = formatAcc(s.autoTargetAcc);
            d.autoBlockTouch = s.autoBlockTouch;
            d.judgeRules = s.judgeRules == null ? "" : s.judgeRules;

            d.guardKind = s.kind;
            d.guardFloor = Integer.toString(s.floor);

            d.forceOn = s.forceOn;
            d.forceScore = Integer.toString(s.score);
            d.forceAcc = formatAcc(s.accuracy);
            d.forcePerf = Integer.toString(s.perfect);
            d.forceGood = Integer.toString(s.good);
            d.forceBad = Integer.toString(s.bad);
            d.forceMiss = Integer.toString(s.miss);
            d.forceCombo = Integer.toString(s.combo);
            d.forceEarlyOn = s.earlyOn;
            d.forceEarly = Integer.toString(s.early);
            d.forceLate = Integer.toString(s.late);
            d.forceSymbol = s.symbol;
            d.floatingAlpha = InGameMenuWidgets.clamp(s.floatingAlpha, 30, 100);
            return d;
        }

        int countDiff(DraftState o) {
            if (o == null) return 1;
            int n = 0;
            if (autoEnabled != o.autoEnabled) n++;
            if (autoMode != o.autoMode) n++;
            if (!trimEq(autoTargetScore, o.autoTargetScore)) n++;
            if (!trimEq(autoTargetAcc, o.autoTargetAcc)) n++;
            if (autoBlockTouch != o.autoBlockTouch) n++;
            if (!trimEq(judgeRules, o.judgeRules)) n++;
            if (guardKind != o.guardKind) n++;
            if (!trimEq(guardFloor, o.guardFloor)) n++;
            if (forceOn != o.forceOn) n++;
            if (!trimEq(forceScore, o.forceScore)) n++;
            if (!trimEq(forceAcc, o.forceAcc)) n++;
            if (!trimEq(forcePerf, o.forcePerf)) n++;
            if (!trimEq(forceGood, o.forceGood)) n++;
            if (!trimEq(forceBad, o.forceBad)) n++;
            if (!trimEq(forceMiss, o.forceMiss)) n++;
            if (!trimEq(forceCombo, o.forceCombo)) n++;
            if (forceEarlyOn != o.forceEarlyOn) n++;
            if (!trimEq(forceEarly, o.forceEarly)) n++;
            if (!trimEq(forceLate, o.forceLate)) n++;
            if (forceSymbol != o.forceSymbol) n++;
            if (floatingAlpha != o.floatingAlpha) n++;
            return n;
        }

        private static boolean trimEq(String a, String b) {
            String sa = a == null ? "" : a.trim();
            String sb = b == null ? "" : b.trim();
            return Objects.equals(sa, sb);
        }
    }

    private static void commitDraftAndApply(Activity act) {
        try {
            int autoScore = parseIntBounded(draft.autoTargetScore, 0, 1000000, "自动游玩目标分数", 1000000);
            int autoAcc = parseAccBounded(draft.autoTargetAcc, "自动游玩目标准确率");
            int guardFloor = parseIntBounded(draft.guardFloor, 1, 1000000, "保底分数", 900000);

            int fScore = parseIntBounded(draft.forceScore, 0, 99999999, "强制结算分数", 1000000);
            int fAcc = parseAccBounded(draft.forceAcc, "强制结算准确率");
            int fPerf = parseIntBounded(draft.forcePerf, 0, 999999, "Perfect 数量", 0);
            int fGood = parseIntBounded(draft.forceGood, 0, 999999, "Good 数量", 0);
            int fBad = parseIntBounded(draft.forceBad, 0, 999999, "Bad 数量", 0);
            int fMiss = parseIntBounded(draft.forceMiss, 0, 999999, "Miss 数量", 0);
            int fCombo = parseIntBounded(draft.forceCombo, 0, 999999, "最大连击", 0);
            int fEarly = parseIntBounded(draft.forceEarly, 0, 999999, "Early 数量", 0);
            int fLate = parseIntBounded(draft.forceLate, 0, 999999, "Late 数量", 0);

            // Normalize formatted draft strings before saving
            draft.autoTargetScore = Integer.toString(autoScore);
            draft.autoTargetAcc = formatAcc(autoAcc);
            draft.guardFloor = Integer.toString(guardFloor);
            draft.forceScore = Integer.toString(fScore);
            draft.forceAcc = formatAcc(fAcc);
            draft.forcePerf = Integer.toString(fPerf);
            draft.forceGood = Integer.toString(fGood);
            draft.forceBad = Integer.toString(fBad);
            draft.forceMiss = Integer.toString(fMiss);
            draft.forceCombo = Integer.toString(fCombo);
            draft.forceEarly = Integer.toString(fEarly);
            draft.forceLate = Integer.toString(fLate);

            Store s = Store.load(act);
            s.floatingAlpha = InGameMenuWidgets.clamp(draft.floatingAlpha, 30, 100);
            s.autoEnabled = draft.autoEnabled;
            s.autoMode = draft.autoMode;
            s.autoTargetScore = autoScore;
            s.autoTargetAcc = autoAcc;
            s.autoBlockTouch = draft.autoBlockTouch;
            s.judgeRules = draft.judgeRules == null ? "" : draft.judgeRules.trim();

            s.kind = draft.guardKind;
            s.floor = guardFloor;

            s.forceOn = draft.forceOn;
            s.score = fScore;
            s.accuracy = fAcc;
            s.perfect = fPerf;
            s.good = fGood;
            s.bad = fBad;
            s.miss = fMiss;
            s.combo = fCombo;
            s.earlyOn = draft.forceEarlyOn;
            s.early = fEarly;
            s.late = fLate;
            s.symbol = draft.forceSymbol;

            s.save(act); // Persists to private ingame prefs + pushes to Native C++ engine
            currentAlphaPct = s.floatingAlpha;
            committed = draft.copy();

            if (floatBtnWrap != null && !edgeShrunk) {
                floatBtnWrap.setAlpha(baseFloatAlpha());
            }
            if (currentTabSync != null) {
                bindingUi = true;
                currentTabSync.run();
                bindingUi = false;
            }
            updateChromeState();
            Toast.makeText(act, "已保存并应用到当前游戏！", Toast.LENGTH_SHORT).show();
        } catch (IllegalArgumentException e) {
            Toast.makeText(act, e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void revertDraftToCommitted(Activity act) {
        InGameMenuWidgets.hideKeyboard(menuWindow);
        draft = committed.copy();
        currentAlphaPct = committed.floatingAlpha;
        if (floatBtnWrap != null && !edgeShrunk) {
            floatBtnWrap.setAlpha(baseFloatAlpha());
        }
        rebuildCurrentTab(act);
        updateChromeState();
        Toast.makeText(act, "已还原为当前游戏生效配置", Toast.LENGTH_SHORT).show();
    }

    /* ========================================================================
     * Attach, Safe Area Insets & Trigger Management
     * ======================================================================== */

    private static void ensureAttached(final Activity activity) {
        Activity existing = activityRef.get();
        if (existing == activity && overlayRoot != null && overlayRoot.getParent() != null) {
            return;
        }
        detachInternal();
        View decor = activity.getWindow() != null ? activity.getWindow().getDecorView() : null;
        if (!(decor instanceof ViewGroup)) return;
        ViewGroup root = (ViewGroup) decor;

        activityRef = new WeakReference<>(activity);
        overlayRoot = new FrameLayout(activity);
        overlayRoot.setClickable(false);
        overlayRoot.setFocusable(false);
        overlayRoot.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override
            public WindowInsets onApplyWindowInsets(View v, WindowInsets insets) {
                updateSafeInsets(activity, insets);
                return insets;
            }
        });
        root.addView(overlayRoot, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        updateSafeInsets(activity, decor.getRootWindowInsets());
        buildFloatingButton(activity);
        buildMenuWindow(activity);
        Log.i(TAG, "in-game HUD v2 attached (trigger=" + currentTrigger + ")");
    }

    private static void detachInternal() {
        MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
        if (overlayRoot != null && overlayRoot.getParent() instanceof ViewGroup) {
            ((ViewGroup) overlayRoot.getParent()).removeView(overlayRoot);
        }
        overlayRoot = null;
        floatBtnWrap = null;
        floatIconView = null;
        floatDirtyDot = null;
        edgeGripBar = null;
        windowBackdrop = null;
        menuWindow = null;
        topCommittedBadge = null;
        sidebarTriggerBadge = null;
        navRows = null;
        rightScroll = null;
        rightContentContainer = null;
        dirtyStatusView = null;
        resetBtn = null;
        saveApplyBtn = null;
        currentTabSync = null;
        menuOpen = false;
        edgeShrunk = false;
        activityRef = new WeakReference<>(null);
    }

    private static void updateSafeInsets(Context ctx, WindowInsets insets) {
        int minTop = InGameMenuWidgets.dp(ctx, 8);
        int minSide = InGameMenuWidgets.dp(ctx, 6);
        int minBottom = InGameMenuWidgets.dp(ctx, 8);
        int l = minSide, t = minTop, r = minSide, b = minBottom;
        if (insets != null && Build.VERSION.SDK_INT >= 28) {
            DisplayCutout dc = insets.getDisplayCutout();
            if (dc != null) {
                l = Math.max(l, dc.getSafeInsetLeft());
                t = Math.max(t, dc.getSafeInsetTop());
                r = Math.max(r, dc.getSafeInsetRight());
                b = Math.max(b, dc.getSafeInsetBottom());
                List<Rect> rects = dc.getBoundingRects();
                if (rects != null && !rects.isEmpty() && l == minSide && r == minSide) {
                    int w = ctx.getResources().getDisplayMetrics().widthPixels;
                    for (Rect rect : rects) {
                        if (rect.left <= InGameMenuWidgets.dp(ctx, 16) && rect.right < w / 3) {
                            l = Math.max(l, rect.right);
                        } else if (rect.right >= w - InGameMenuWidgets.dp(ctx, 16) && rect.left > (w * 2) / 3) {
                            r = Math.max(r, w - rect.left);
                        }
                    }
                }
            }
        }
        safeLeftPx = l;
        safeTopPx = t;
        safeRightPx = r;
        safeBottomPx = b;

        if (floatBtnWrap != null && !menuOpen) {
            clampFloatingButtonPosition(ctx);
        }
    }

    private static void applyTriggerMode(Activity activity) {
        if (sidebarTriggerBadge != null) {
            sidebarTriggerBadge.setText(triggerLabel(currentTrigger));
        }
        if (currentTrigger == Store.TRIGGER_FLOATING) {
            SaveBridgeProvider.hideMenuNotificationFromGame(activity);
            if (floatBtnWrap != null) {
                floatBtnWrap.setVisibility(menuOpen ? View.GONE : View.VISIBLE);
                if (!edgeShrunk) {
                    floatBtnWrap.setAlpha(baseFloatAlpha());
                }
                scheduleAutoShrink();
            }
        } else if (currentTrigger == Store.TRIGGER_NOTIFICATION) {
            MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
            if (floatBtnWrap != null) floatBtnWrap.setVisibility(View.GONE);
            SaveBridgeProvider.showMenuNotificationFromGame(activity);
        } else {
            MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
            if (floatBtnWrap != null) floatBtnWrap.setVisibility(View.GONE);
            SaveBridgeProvider.hideMenuNotificationFromGame(activity);
        }
    }

    private static String triggerLabel(int mode) {
        if (mode == Store.TRIGGER_VOLUME) return "呼出：音量键";
        if (mode == Store.TRIGGER_NOTIFICATION) return "呼出：通知栏";
        return "呼出：悬浮球";
    }

    private static float baseFloatAlpha() {
        return Math.max(0.30f, Math.min(1.0f, currentAlphaPct / 100f));
    }

    /* ========================================================================
     * 1. Floating Button (Safe-Area Aware + Drag & Edge Snap + Quiet Grip)
     * ======================================================================== */

    @SuppressLint("ClickableViewAccessibility")
    private static void buildFloatingButton(final Activity act) {
        final int btnSize = InGameMenuWidgets.dp(act, 44);
        floatBtnWrap = new FrameLayout(act);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(btnSize, btnSize);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = safeLeftPx + InGameMenuWidgets.dp(act, 6);
        lp.topMargin = Math.max(safeTopPx + InGameMenuWidgets.dp(act, 24),
                act.getResources().getDisplayMetrics().heightPixels / 3);

        floatIconView = new ImageView(act);
        floatIconView.setImageDrawable(new BitmapDrawable(
                act.getResources(), InGameMenuWidgets.renderAppIconBitmap(InGameMenuWidgets.dp(act, 42))));
        floatIconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        floatIconView.setElevation(InGameMenuWidgets.dp(act, 6));
        floatBtnWrap.addView(floatIconView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Tiny amber dot indicating unapplied draft edits when panel is closed
        int dotSz = InGameMenuWidgets.dp(act, 9);
        floatDirtyDot = new View(act);
        floatDirtyDot.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.AMBER, 0xFF0E1420, 5));
        floatDirtyDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dotLp = new FrameLayout.LayoutParams(dotSz, dotSz);
        dotLp.gravity = Gravity.TOP | Gravity.END;
        dotLp.topMargin = InGameMenuWidgets.dp(act, 1);
        dotLp.rightMargin = InGameMenuWidgets.dp(act, 1);
        floatBtnWrap.addView(floatDirtyDot, dotLp);

        // Minimal translucent edge capsule shown when docked idle
        edgeGripBar = new View(act);
        edgeGripBar.setBackground(InGameMenuWidgets.roundRect(act, 0xCC4E7BFF, 0x99FFFFFF, 6));
        edgeGripBar.setVisibility(View.GONE);
        FrameLayout.LayoutParams gripLp = new FrameLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 44));
        gripLp.gravity = Gravity.CENTER;
        floatBtnWrap.addView(edgeGripBar, gripLp);

        final float touchSlop = InGameMenuWidgets.dp(act, 7);
        floatBtnWrap.setOnTouchListener(new View.OnTouchListener() {
            private float downRawX, downRawY;
            private int startLeft, startTop;
            private boolean dragging = false;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                int parentW = overlayRoot != null ? overlayRoot.getWidth() : act.getResources().getDisplayMetrics().widthPixels;
                int parentH = overlayRoot != null ? overlayRoot.getHeight() : act.getResources().getDisplayMetrics().heightPixels;
                int w = v.getWidth() > 0 ? v.getWidth() : btnSize;
                int h = v.getHeight() > 0 ? v.getHeight() : btnSize;
                int minX = safeLeftPx;
                int maxX = Math.max(minX, parentW - w - safeRightPx);
                int minY = safeTopPx;
                int maxY = Math.max(minY, parentH - h - safeBottomPx);

                FrameLayout.LayoutParams cur = (FrameLayout.LayoutParams) v.getLayoutParams();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startLeft = cur.leftMargin;
                        startTop = cur.topMargin;
                        dragging = false;
                        if (edgeShrunk) expandFloatFromSide();
                        v.animate().scaleX(0.93f).scaleY(0.93f).setDuration(90).start();
                        return true;

                    case MotionEvent.ACTION_MOVE:
                        float dx = e.getRawX() - downRawX;
                        float dy = e.getRawY() - downRawY;
                        if (!dragging && (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop)) {
                            dragging = true;
                        }
                        if (dragging) {
                            cur.leftMargin = InGameMenuWidgets.clamp((int) (startLeft + dx), minX, maxX);
                            cur.topMargin = InGameMenuWidgets.clamp((int) (startTop + dy), minY, maxY);
                            v.setLayoutParams(cur);
                        }
                        return true;

                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                        if (!dragging) {
                            toggleMenu(act);
                        } else {
                            int center = cur.leftMargin + w / 2;
                            dockedLeft = center < parentW / 2;
                            int targetX = dockedLeft ? minX : maxX;
                            snapFloatToX(targetX);
                            scheduleAutoShrink();
                        }
                        return true;
                }
                return false;
            }
        });

        overlayRoot.addView(floatBtnWrap, lp);
        floatBtnWrap.setVisibility(currentTrigger == Store.TRIGGER_FLOATING ? View.VISIBLE : View.GONE);
    }

    private static void clampFloatingButtonPosition(Context ctx) {
        if (floatBtnWrap == null || overlayRoot == null) return;
        int parentW = overlayRoot.getWidth();
        int parentH = overlayRoot.getHeight();
        if (parentW <= 0 || parentH <= 0) return;
        int w = floatBtnWrap.getWidth() > 0 ? floatBtnWrap.getWidth() : InGameMenuWidgets.dp(ctx, 44);
        int h = floatBtnWrap.getHeight() > 0 ? floatBtnWrap.getHeight() : InGameMenuWidgets.dp(ctx, 44);
        FrameLayout.LayoutParams cur = (FrameLayout.LayoutParams) floatBtnWrap.getLayoutParams();
        int minX = safeLeftPx;
        int maxX = Math.max(minX, parentW - w - safeRightPx);
        cur.leftMargin = dockedLeft ? minX : maxX;
        cur.topMargin = InGameMenuWidgets.clamp(cur.topMargin, safeTopPx, Math.max(safeTopPx, parentH - h - safeBottomPx));
        floatBtnWrap.setLayoutParams(cur);
    }

    private static void snapFloatToX(final int targetLeft) {
        if (floatBtnWrap == null) return;
        final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) floatBtnWrap.getLayoutParams();
        final int fromLeft = lp.leftMargin;
        floatBtnWrap.setTranslationX(fromLeft - targetLeft);
        lp.leftMargin = targetLeft;
        floatBtnWrap.setLayoutParams(lp);
        floatBtnWrap.animate().translationX(0f).setDuration(220).setInterpolator(new DecelerateInterpolator()).start();
    }

    private static void scheduleAutoShrink() {
        MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
        MAIN.postDelayed(AUTO_SHRINK_RUNNABLE, 2500L);
    }

    private static void shrinkFloatToSide(boolean animate) {
        if (floatBtnWrap == null || floatIconView == null || edgeGripBar == null) return;
        edgeShrunk = true;
        int w = floatBtnWrap.getWidth();
        if (w <= 0) w = InGameMenuWidgets.dp(floatBtnWrap.getContext(), 44);
        float shift = dockedLeft ? -(w * 0.42f) : (w * 0.42f);
        float targetAlpha = Math.max(0.32f, baseFloatAlpha() * 0.72f);

        edgeGripBar.setVisibility(View.VISIBLE);
        if (animate) {
            floatIconView.animate().alpha(0.08f).scaleX(0.68f).scaleY(0.68f).setDuration(200).start();
            floatBtnWrap.animate().translationX(shift).alpha(targetAlpha).setDuration(240)
                    .setInterpolator(new DecelerateInterpolator()).start();
        } else {
            floatIconView.setAlpha(0.08f);
            floatIconView.setScaleX(0.68f);
            floatIconView.setScaleY(0.68f);
            floatBtnWrap.setTranslationX(shift);
            floatBtnWrap.setAlpha(targetAlpha);
        }
    }

    private static void expandFloatFromSide() {
        if (floatBtnWrap == null || floatIconView == null || edgeGripBar == null) return;
        edgeShrunk = false;
        edgeGripBar.setVisibility(View.GONE);
        floatIconView.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150).start();
        floatBtnWrap.animate().translationX(0f).alpha(baseFloatAlpha()).setDuration(180)
                .setInterpolator(new DecelerateInterpolator()).start();
    }

    /* ========================================================================
     * 2. Landscape-First Dark Glass HUD Shell (Top Bar + Left Nav + Scrollable Content + Sticky Footer)
     * ======================================================================== */

    private static final class NavRowHolder {
        LinearLayout row;
        View indicator;
        InGameMenuWidgets.NavIconView icon;
        TextView label;
        View activeDot;
    }

    @SuppressLint("ClickableViewAccessibility")
    private static void buildMenuWindow(final Activity act) {
        DisplayMetrics dm = act.getResources().getDisplayMetrics();
        int landW = Math.max(dm.widthPixels, dm.heightPixels);
        int landH = Math.min(dm.widthPixels, dm.heightPixels);
        int usableW = Math.max(InGameMenuWidgets.dp(act, 440), landW - safeLeftPx - safeRightPx - InGameMenuWidgets.dp(act, 24));
        int winW = InGameMenuWidgets.clamp((int) (landW * 0.76f), InGameMenuWidgets.dp(act, 440),
                Math.min(InGameMenuWidgets.dp(act, 740), usableW));
        int winH = InGameMenuWidgets.clamp((int) (landH * 0.86f), InGameMenuWidgets.dp(act, 300),
                InGameMenuWidgets.dp(act, 490));

        windowBackdrop = new FrameLayout(act);
        windowBackdrop.setBackgroundColor(0x66060912);
        windowBackdrop.setVisibility(View.GONE);
        windowBackdrop.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(v);
                setMenuOpen(act, false);
            }
        });

        menuWindow = new LinearLayout(act);
        menuWindow.setOrientation(LinearLayout.VERTICAL);
        menuWindow.setClickable(true);
        menuWindow.setBackground(InGameMenuWidgets.roundRect(
                act, InGameMenuWidgets.BG_WINDOW, InGameMenuWidgets.BORDER_SUBTLE, 20));
        menuWindow.setElevation(InGameMenuWidgets.dp(act, 18));

        /* ---- Top Bar (42dp, Draggable within Viewport) ---- */
        LinearLayout topBar = new LinearLayout(act);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 8),
                InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 8));

        ImageView miniIcon = new ImageView(act);
        miniIcon.setImageDrawable(new BitmapDrawable(
                act.getResources(), InGameMenuWidgets.renderAppIconBitmap(InGameMenuWidgets.dp(act, 24))));
        LinearLayout.LayoutParams miniLp = new LinearLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 22), InGameMenuWidgets.dp(act, 22));
        miniLp.rightMargin = InGameMenuWidgets.dp(act, 8);
        topBar.addView(miniIcon, miniLp);

        TextView brand = new TextView(act);
        brand.setText("Phigros Next");
        brand.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        brand.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        topBar.addView(brand);

        TextView verBadge = new TextView(act);
        verBadge.setText("4.2.0 · 离线版 2.0.6");
        verBadge.setTextColor(InGameMenuWidgets.TEXT_SEC);
        verBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        verBadge.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 8));
        verBadge.setPadding(InGameMenuWidgets.dp(act, 7), InGameMenuWidgets.dp(act, 2),
                InGameMenuWidgets.dp(act, 7), InGameMenuWidgets.dp(act, 2));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.leftMargin = InGameMenuWidgets.dp(act, 7);
        topBar.addView(verBadge, verLp);

        topCommittedBadge = new TextView(act);
        topCommittedBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        topCommittedBadge.setSingleLine(true);
        topCommittedBadge.setEllipsize(TextUtils.TruncateAt.END);
        topCommittedBadge.setPadding(InGameMenuWidgets.dp(act, 9), InGameMenuWidgets.dp(act, 3),
                InGameMenuWidgets.dp(act, 9), InGameMenuWidgets.dp(act, 3));
        LinearLayout.LayoutParams stateLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stateLp.leftMargin = InGameMenuWidgets.dp(act, 8);
        topBar.addView(topCommittedBadge, stateLp);

        topBar.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));

        FrameLayout closeBtn = new FrameLayout(act);
        closeBtn.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 14));
        InGameMenuWidgets.NavIconView closeIcon = new InGameMenuWidgets.NavIconView(act, InGameMenuWidgets.ICON_CLOSE);
        closeIcon.setIconColor(InGameMenuWidgets.TEXT_SEC);
        FrameLayout.LayoutParams ciLp = new FrameLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 14));
        ciLp.gravity = Gravity.CENTER;
        closeBtn.addView(closeIcon, ciLp);
        InGameMenuWidgets.attachPressFeedback(closeBtn);
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(v);
                setMenuOpen(act, false);
            }
        });
        topBar.addView(closeBtn, new LinearLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 28), InGameMenuWidgets.dp(act, 28)));

        // Viewport-clamped header drag
        topBar.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY, baseTx, baseTy;
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                if (menuWindow == null || windowBackdrop == null) return false;
                if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                    downX = e.getRawX();
                    downY = e.getRawY();
                    baseTx = menuWindow.getTranslationX();
                    baseTy = menuWindow.getTranslationY();
                    return true;
                } else if (e.getActionMasked() == MotionEvent.ACTION_MOVE) {
                    int maxDx = Math.max(0, (windowBackdrop.getWidth() - menuWindow.getWidth()) / 2 - safeRightPx);
                    int minDx = -Math.max(0, (windowBackdrop.getWidth() - menuWindow.getWidth()) / 2 - safeLeftPx);
                    int maxDy = Math.max(0, (windowBackdrop.getHeight() - menuWindow.getHeight()) / 2 - safeBottomPx);
                    int minDy = -Math.max(0, (windowBackdrop.getHeight() - menuWindow.getHeight()) / 2 - safeTopPx);
                    float nx = Math.max(minDx, Math.min(maxDx, baseTx + (e.getRawX() - downX)));
                    float ny = Math.max(minDy, Math.min(maxDy, baseTy + (e.getRawY() - downY)));
                    menuWindow.setTranslationX(nx);
                    menuWindow.setTranslationY(ny);
                    return true;
                }
                return false;
            }
        });
        menuWindow.addView(topBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, InGameMenuWidgets.dp(act, 42)));

        View topDiv = new View(act);
        topDiv.setBackgroundColor(InGameMenuWidgets.DIVIDER);
        menuWindow.addView(topDiv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, InGameMenuWidgets.dp(act, 1))));

        /* ---- Middle Split Body (Left Sidebar 116dp + Right Pane) ---- */
        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.HORIZONTAL);

        LinearLayout sidebar = new LinearLayout(act);
        sidebar.setOrientation(LinearLayout.VERTICAL);
        sidebar.setBackgroundColor(InGameMenuWidgets.BG_SIDEBAR);
        sidebar.setPadding(InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 10),
                InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 10));

        navRows = new NavRowHolder[TAB_TITLES.length];
        for (int i = 0; i < TAB_TITLES.length; i++) {
            final int idx = i;
            NavRowHolder h = new NavRowHolder();
            h.row = new LinearLayout(act);
            h.row.setOrientation(LinearLayout.HORIZONTAL);
            h.row.setGravity(Gravity.CENTER_VERTICAL);
            h.row.setPadding(InGameMenuWidgets.dp(act, 6), InGameMenuWidgets.dp(act, 10),
                    InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 10));

            h.indicator = new View(act);
            h.indicator.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.ACCENT, 0, 2));
            LinearLayout.LayoutParams indLp = new LinearLayout.LayoutParams(
                    InGameMenuWidgets.dp(act, 3), InGameMenuWidgets.dp(act, 16));
            indLp.rightMargin = InGameMenuWidgets.dp(act, 6);
            h.row.addView(h.indicator, indLp);

            h.icon = new InGameMenuWidgets.NavIconView(act, TAB_ICONS[i]);
            LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                    InGameMenuWidgets.dp(act, 16), InGameMenuWidgets.dp(act, 16));
            iconLp.rightMargin = InGameMenuWidgets.dp(act, 7);
            h.row.addView(h.icon, iconLp);

            h.label = new TextView(act);
            h.label.setText(TAB_TITLES[i]);
            h.label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            h.label.setSingleLine(true);
            h.row.addView(h.label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            h.activeDot = new View(act);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                    InGameMenuWidgets.dp(act, 6), InGameMenuWidgets.dp(act, 6));
            h.row.addView(h.activeDot, dotLp);

            h.row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (selectedTab != idx) {
                        InGameMenuWidgets.hideKeyboard(v);
                        selectedTab = idx;
                        rebuildCurrentTab(act);
                        updateChromeState();
                    }
                }
            });

            LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rLp.bottomMargin = InGameMenuWidgets.dp(act, 4);
            sidebar.addView(h.row, rLp);
            navRows[i] = h;
        }

        sidebar.addView(new View(act), new LinearLayout.LayoutParams(1, 0, 1f));

        sidebarTriggerBadge = new TextView(act);
        sidebarTriggerBadge.setText(triggerLabel(currentTrigger));
        sidebarTriggerBadge.setTextColor(InGameMenuWidgets.TEXT_MUTED);
        sidebarTriggerBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        sidebarTriggerBadge.setGravity(Gravity.CENTER);
        sidebarTriggerBadge.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_CARD, 0, 8));
        sidebarTriggerBadge.setPadding(InGameMenuWidgets.dp(act, 6), InGameMenuWidgets.dp(act, 5),
                InGameMenuWidgets.dp(act, 6), InGameMenuWidgets.dp(act, 5));
        sidebar.addView(sidebarTriggerBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body.addView(sidebar, new LinearLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 118), ViewGroup.LayoutParams.MATCH_PARENT));

        View sideDiv = new View(act);
        sideDiv.setBackgroundColor(InGameMenuWidgets.DIVIDER);
        body.addView(sideDiv, new LinearLayout.LayoutParams(
                Math.max(1, InGameMenuWidgets.dp(act, 1)), ViewGroup.LayoutParams.MATCH_PARENT));

        /* ---- Right Content Column + Sticky Bottom Save Bar ---- */
        LinearLayout rightColumn = new LinearLayout(act);
        rightColumn.setOrientation(LinearLayout.VERTICAL);

        rightScroll = new ScrollView(act);
        rightScroll.setVerticalScrollBarEnabled(false);
        rightScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        rightContentContainer = new LinearLayout(act);
        rightContentContainer.setOrientation(LinearLayout.VERTICAL);
        rightContentContainer.setPadding(InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 10),
                InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 10));
        rightScroll.addView(rightContentContainer, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        rightColumn.addView(rightScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View footDiv = new View(act);
        footDiv.setBackgroundColor(InGameMenuWidgets.DIVIDER);
        rightColumn.addView(footDiv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, InGameMenuWidgets.dp(act, 1))));

        LinearLayout footer = new LinearLayout(act);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setBackgroundColor(0xFF131926);
        footer.setPadding(InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 8),
                InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 8));

        dirtyStatusView = new TextView(act);
        dirtyStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        footer.addView(dirtyStatusView, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        resetBtn = new TextView(act);
        resetBtn.setText("还原");
        resetBtn.setTextColor(InGameMenuWidgets.TEXT_SEC);
        resetBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        resetBtn.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 10));
        resetBtn.setPadding(InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 7),
                InGameMenuWidgets.dp(act, 14), InGameMenuWidgets.dp(act, 7));
        InGameMenuWidgets.attachPressFeedback(resetBtn);
        resetBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) { revertDraftToCommitted(act); }
        });
        LinearLayout.LayoutParams rLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rLp.rightMargin = InGameMenuWidgets.dp(act, 8);
        footer.addView(resetBtn, rLp);

        saveApplyBtn = new TextView(act);
        saveApplyBtn.setText("保存并应用");
        saveApplyBtn.setTextColor(Color.WHITE);
        saveApplyBtn.setTypeface(Typeface.DEFAULT_BOLD);
        saveApplyBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        saveApplyBtn.setPadding(InGameMenuWidgets.dp(act, 18), InGameMenuWidgets.dp(act, 7),
                InGameMenuWidgets.dp(act, 18), InGameMenuWidgets.dp(act, 7));
        InGameMenuWidgets.attachPressFeedback(saveApplyBtn);
        saveApplyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(v);
                commitDraftAndApply(act);
            }
        });
        footer.addView(saveApplyBtn);

        rightColumn.addView(footer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        body.addView(rightColumn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        menuWindow.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        FrameLayout.LayoutParams winLp = new FrameLayout.LayoutParams(winW, winH);
        winLp.gravity = Gravity.CENTER;
        windowBackdrop.addView(menuWindow, winLp);
        overlayRoot.addView(windowBackdrop, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rebuildCurrentTab(act);
        updateChromeState();
    }

    private static void rebuildCurrentTab(Activity act) {
        if (rightContentContainer == null) return;
        bindingUi = true;
        currentTabSync = null;
        rightContentContainer.removeAllViews();
        if (selectedTab == 0) buildAutoplayTab(act, rightContentContainer);
        else if (selectedTab == 1) buildGuardTab(act, rightContentContainer);
        else if (selectedTab == 2) buildForcedResultTab(act, rightContentContainer);
        else buildStatusTab(act, rightContentContainer);
        bindingUi = false;
        if (currentTabSync != null) {
            bindingUi = true;
            currentTabSync.run();
            bindingUi = false;
        }
        if (rightScroll != null) {
            rightScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (rightScroll != null) rightScroll.scrollTo(0, 0);
                }
            });
        }
    }

    private static void onDraftEdited() {
        if (bindingUi) return;
        if (currentTabSync != null) {
            bindingUi = true;
            currentTabSync.run();
            bindingUi = false;
        }
        updateChromeState();
    }

    private static void updateChromeState() {
        Context ctx = overlayRoot != null ? overlayRoot.getContext() : null;
        if (ctx == null) return;

        int diff = committed.countDiff(draft);
        boolean dirty = diff > 0;

        if (floatDirtyDot != null) {
            floatDirtyDot.setVisibility(dirty ? View.VISIBLE : View.GONE);
        }

        // Top committed status pill (shows what is LIVE in game right now)
        if (topCommittedBadge != null) {
            StringBuilder sb = new StringBuilder();
            if (committed.autoEnabled) {
                sb.append(committed.autoMode == 0 ? "自动 AP" : committed.autoMode == 1 ? "自动定分" : "自动定ACC");
            }
            if (committed.guardKind > 0) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append(committed.guardKind == 1 ? "保护 AP" : committed.guardKind == 2 ? "保护 FC" : "分数保底");
            }
            if (committed.forceOn) {
                if (sb.length() > 0) sb.append(" · ");
                sb.append("强结开");
            }
            boolean hasActive = sb.length() > 0;
            topCommittedBadge.setText(hasActive ? "生效中：" + sb : "当前：纯净手打");
            topCommittedBadge.setTextColor(hasActive ? InGameMenuWidgets.GREEN : InGameMenuWidgets.TEXT_SEC);
            topCommittedBadge.setBackground(InGameMenuWidgets.roundRect(
                    ctx, hasActive ? 0x2234D399 : InGameMenuWidgets.BG_PILL, 0, 8));
        }

        // Left sidebar highlights & live draft status dots
        if (navRows != null) {
            boolean[] tabActive = new boolean[] {
                    draft.autoEnabled,
                    draft.guardKind > 0,
                    draft.forceOn,
                    false
            };
            int[] tabDotColors = new int[] {
                    InGameMenuWidgets.GREEN,
                    InGameMenuWidgets.SKY,
                    InGameMenuWidgets.AMBER,
                    0
            };
            for (int i = 0; i < navRows.length; i++) {
                NavRowHolder h = navRows[i];
                boolean sel = (i == selectedTab);
                h.row.setBackground(InGameMenuWidgets.roundRect(
                        ctx, sel ? InGameMenuWidgets.BG_SELECTED : 0x00000000,
                        sel ? InGameMenuWidgets.BORDER_ACTIVE : 0, 10));
                h.indicator.setVisibility(sel ? View.VISIBLE : View.INVISIBLE);
                h.icon.setIconColor(sel ? InGameMenuWidgets.ACCENT_CYAN : InGameMenuWidgets.TEXT_SEC);
                h.label.setTextColor(sel ? InGameMenuWidgets.TEXT_PRIMARY : InGameMenuWidgets.TEXT_SEC);
                h.label.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

                if (tabActive[i]) {
                    h.activeDot.setVisibility(View.VISIBLE);
                    h.activeDot.setBackground(InGameMenuWidgets.roundRect(ctx, tabDotColors[i], 0, 3));
                } else {
                    h.activeDot.setVisibility(View.GONE);
                }
            }
        }

        // Sticky footer bar
        if (dirtyStatusView != null) {
            if (dirty) {
                dirtyStatusView.setText("● 有 " + diff + " 项未保存更改（尚未生效）");
                dirtyStatusView.setTextColor(InGameMenuWidgets.AMBER);
            } else {
                dirtyStatusView.setText("✓ 已同步生效（与游戏一致）");
                dirtyStatusView.setTextColor(InGameMenuWidgets.GREEN);
            }
        }
        if (resetBtn != null) {
            resetBtn.setAlpha(dirty ? 1f : 0.45f);
            resetBtn.setEnabled(dirty);
        }
        if (saveApplyBtn != null) {
            if (dirty) {
                saveApplyBtn.setText("保存并应用*");
                saveApplyBtn.setTextColor(Color.WHITE);
                saveApplyBtn.setBackground(InGameMenuWidgets.gradientRect(
                        ctx, InGameMenuWidgets.ACCENT_START, InGameMenuWidgets.ACCENT_END, 0, 10));
            } else {
                saveApplyBtn.setText("保存并应用");
                saveApplyBtn.setTextColor(InGameMenuWidgets.TEXT_SEC);
                saveApplyBtn.setBackground(InGameMenuWidgets.roundRect(
                        ctx, InGameMenuWidgets.BG_PILL, InGameMenuWidgets.BORDER_SUBTLE, 10));
            }
        }
    }

    /* ========================================================================
     * Tab 0: Autoplay (Clean Independent Switches + 3 Mode Cards + Dynamic Slider/Input)
     * ======================================================================== */

    private static void buildAutoplayTab(final Activity act, LinearLayout root) {
        LinearLayout swCard = buildCard(act);
        final InGameMenuWidgets.SmoothToggleView swAuto = addToggleItem(
                act, swCard, "启用自动游玩", "自动代打音符，与判定保护和强制结算完全独立", draft.autoEnabled,
                new InGameMenuWidgets.OnToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        draft.autoEnabled = checked;
                        onDraftEdited();
                    }
                });
        addCardDivider(act, swCard);
        final InGameMenuWidgets.SmoothToggleView swTouch = addToggleItem(
                act, swCard, "屏蔽真实手触", "自动游玩期间忽略手指触摸，防止误触打乱判定", draft.autoBlockTouch,
                new InGameMenuWidgets.OnToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        draft.autoBlockTouch = checked;
                        onDraftEdited();
                    }
                });
        root.addView(swCard, marginBottomLp(act, 10));

        addSectionLabel(act, root, "游玩目标模式");

        LinearLayout modeRow = new LinearLayout(act);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        final OptionCardHolder[] modeCards = new OptionCardHolder[3];
        String[] modeTitles = { "全 AP (Φ)", "目标分数", "目标准确率" };
        String[] modeSubs   = { "稳定收割",   "动态控分", "动态控准" };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            OptionCardHolder oc = buildOptionCard(act, modeTitles[i], modeSubs[i], new Runnable() {
                @Override public void run() {
                    InGameMenuWidgets.hideKeyboard(menuWindow);
                    draft.autoMode = idx;
                    onDraftEdited();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = InGameMenuWidgets.dp(act, 8);
            modeRow.addView(oc.root, lp);
            modeCards[i] = oc;
        }
        root.addView(modeRow, marginBottomLp(act, 10));

        // AP Info banner
        final TextView apBanner = buildHintText(act,
                "全 AP 模式：所有音符均按精确理论时机击打，常规曲目稳定达成 1,000,000 (100.00% Φ)。");
        root.addView(apBanner, marginBottomLp(act, 8));

        // Dynamic Target Card (Shared smoothly for Mode 1 Score & Mode 2 Accuracy)
        final LinearLayout targetCard = buildCard(act);
        LinearLayout topLine = new LinearLayout(act);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);

        final TextView targetTitle = new TextView(act);
        targetTitle.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        targetTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        targetTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topLine.addView(targetTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView gradeBadge = new TextView(act);
        gradeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        gradeBadge.setTypeface(Typeface.DEFAULT_BOLD);
        gradeBadge.setPadding(InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 3),
                InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 3));
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gbLp.rightMargin = InGameMenuWidgets.dp(act, 8);
        topLine.addView(gradeBadge, gbLp);

        final EditText targetInput = buildCompactEditText(act, true, 8);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 106), ViewGroup.LayoutParams.WRAP_CONTENT);
        topLine.addView(targetInput, tiLp);
        targetCard.addView(topLine, marginBottomLp(act, 6));

        // Slider + - / + stepper
        LinearLayout sliderRow = new LinearLayout(act);
        sliderRow.setOrientation(LinearLayout.HORIZONTAL);
        sliderRow.setGravity(Gravity.CENTER_VERTICAL);

        final TextView minusBtn = buildStepperBtn(act, "－");
        final InGameMenuWidgets.AccentSliderView slider = new InGameMenuWidgets.AccentSliderView(act);
        final TextView plusBtn = buildStepperBtn(act, "＋");
        sliderRow.addView(minusBtn);
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slLp.leftMargin = InGameMenuWidgets.dp(act, 6);
        slLp.rightMargin = InGameMenuWidgets.dp(act, 6);
        sliderRow.addView(slider, slLp);
        sliderRow.addView(plusBtn);
        targetCard.addView(sliderRow, marginBottomLp(act, 8));

        // Presets row
        final LinearLayout presetsRow = new LinearLayout(act);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        targetCard.addView(presetsRow);
        root.addView(targetCard, marginBottomLp(act, 8));

        // 4. Custom Judge Rules Card (inside Autoplay tab, strictly Draft -> Save & Apply)
        final LinearLayout rulesCard = buildCard(act);
        LinearLayout rHead = new LinearLayout(act);
        rHead.setOrientation(LinearLayout.HORIZONTAL);
        rHead.setGravity(Gravity.CENTER_VERTICAL);

        final TextView rTitle = new TextView(act);
        rTitle.setText("自定义判定规则 (仅自动游玩时生效)");
        rTitle.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        rTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        rTitle.setTypeface(Typeface.DEFAULT_BOLD);
        rHead.addView(rTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView rClearBtn = buildStepperBtn(act, "清空");
        rClearBtn.setTextColor(InGameMenuWidgets.RED);
        LinearLayout.LayoutParams rcp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rcp.rightMargin = InGameMenuWidgets.dp(act, 6);
        rHead.addView(rClearBtn, rcp);

        final TextView rAddToggleBtn = buildStepperBtn(act, "+ 添加规则");
        rAddToggleBtn.setTextColor(InGameMenuWidgets.ACCENT_CYAN);
        rHead.addView(rAddToggleBtn);
        rulesCard.addView(rHead, marginBottomLp(act, 6));

        final TextView rEmptyHint = new TextView(act);
        rEmptyHint.setText("暂无自定义规则（可按序号/区间/随机/按键类型指定 Good、早晚 Good、Bad 或 Miss）");
        rEmptyHint.setTextColor(InGameMenuWidgets.TEXT_MUTED);
        rEmptyHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        rulesCard.addView(rEmptyHint, marginBottomLp(act, 4));

        final LinearLayout rulesListBox = new LinearLayout(act);
        rulesListBox.setOrientation(LinearLayout.VERTICAL);
        rulesCard.addView(rulesListBox);

        // Inline rule builder drawer (collapsed by default)
        final LinearLayout builderBox = new LinearLayout(act);
        builderBox.setOrientation(LinearLayout.VERTICAL);
        builderBox.setBackground(InGameMenuWidgets.roundRect(
                act, InGameMenuWidgets.BG_CARD_ALT, InGameMenuWidgets.BORDER_SUBTLE, 10));
        builderBox.setPadding(InGameMenuWidgets.dp(act, 10), InGameMenuWidgets.dp(act, 8),
                InGameMenuWidgets.dp(act, 10), InGameMenuWidgets.dp(act, 8));
        builderBox.setVisibility(View.GONE);

        final int[] selJudge = { 4 }; // default Early Good
        final int[] selType  = { 0 }; // default All
        final int[] selPos   = { 2 }; // default Range (1=single..6=all)

        final String[] jLabels = { "Perfect", "Miss", "Good", "Bad", "早Good", "晚Good" };
        final String[] tLabels = { "全部", "Tap", "Drag", "Hold", "Flick" };
        final String[] pLabels = { "单个", "区间", "列表", "随机", "连续", "全部" };

        TextView bJLab = new TextView(act);
        bJLab.setText("判定结果");
        bJLab.setTextColor(InGameMenuWidgets.TEXT_SEC);
        bJLab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        builderBox.addView(bJLab, marginBottomLp(act, 3));
        LinearLayout jRow = new LinearLayout(act);
        jRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] jPills = new TextView[6];
        builderBox.addView(jRow, marginBottomLp(act, 6));

        TextView bTLab = new TextView(act);
        bTLab.setText("按键种类");
        bTLab.setTextColor(InGameMenuWidgets.TEXT_SEC);
        bTLab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        builderBox.addView(bTLab, marginBottomLp(act, 3));
        LinearLayout tRow = new LinearLayout(act);
        tRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] tPills = new TextView[5];
        builderBox.addView(tRow, marginBottomLp(act, 6));

        TextView bPLab = new TextView(act);
        bPLab.setText("匹配位置");
        bPLab.setTextColor(InGameMenuWidgets.TEXT_SEC);
        bPLab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        builderBox.addView(bPLab, marginBottomLp(act, 3));
        LinearLayout pRow = new LinearLayout(act);
        pRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] pPills = new TextView[6];
        builderBox.addView(pRow, marginBottomLp(act, 6));

        final LinearLayout paramRow = new LinearLayout(act);
        paramRow.setOrientation(LinearLayout.HORIZONTAL);
        final EditText startEd = addLabeledFieldInRow(act, paramRow, "起始/序号", false, 6, true);
        startEd.setText("1");
        final EditText endEd = addLabeledFieldInRow(act, paramRow, "结束/数量", false, 6, false);
        endEd.setText("20");
        builderBox.addView(paramRow, marginBottomLp(act, 6));

        final LinearLayout idxBox = new LinearLayout(act);
        idxBox.setOrientation(LinearLayout.VERTICAL);
        TextView idxLab = new TextView(act);
        idxLab.setText("编号列表（逗号分隔，从 1 开始）");
        idxLab.setTextColor(InGameMenuWidgets.TEXT_SEC);
        idxLab.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        idxBox.addView(idxLab, marginBottomLp(act, 3));
        final EditText idxEd = buildCompactEditText(act, false, 160);
        idxEd.setInputType(InputType.TYPE_CLASS_TEXT);
        idxEd.setHint("例如 5,12,28");
        idxBox.addView(idxEd);
        builderBox.addView(idxBox, marginBottomLp(act, 6));

        final Runnable refreshBuilderPills = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < jPills.length; i++) styleSegmentedPill(act, jPills[i], selJudge[0] == i);
                for (int i = 0; i < tPills.length; i++) styleSegmentedPill(act, tPills[i], selType[0] == i);
                for (int i = 0; i < pPills.length; i++) styleSegmentedPill(act, pPills[i], selPos[0] == i + 1);
                int pos = selPos[0];
                boolean needStart = (pos == 1 || pos == 2 || pos == 5);
                boolean needEndOrCount = (pos == 2 || pos == 4 || pos == 5);
                boolean needList = (pos == 3);
                paramRow.setVisibility((needStart || needEndOrCount) ? View.VISIBLE : View.GONE);
                ((View) startEd.getParent()).setVisibility(needStart ? View.VISIBLE : View.GONE);
                ((View) endEd.getParent()).setVisibility(needEndOrCount ? View.VISIBLE : View.GONE);
                idxBox.setVisibility(needList ? View.VISIBLE : View.GONE);
            }
        };

        for (int i = 0; i < jPills.length; i++) {
            final int v = i;
            jPills[i] = buildSegmentedPill(act, jLabels[i], new Runnable() {
                @Override public void run() { selJudge[0] = v; refreshBuilderPills.run(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < jPills.length - 1) lp.rightMargin = InGameMenuWidgets.dp(act, 4);
            jRow.addView(jPills[i], lp);
        }
        for (int i = 0; i < tPills.length; i++) {
            final int v = i;
            tPills[i] = buildSegmentedPill(act, tLabels[i], new Runnable() {
                @Override public void run() { selType[0] = v; refreshBuilderPills.run(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < tPills.length - 1) lp.rightMargin = InGameMenuWidgets.dp(act, 4);
            tRow.addView(tPills[i], lp);
        }
        for (int i = 0; i < pPills.length; i++) {
            final int v = i + 1;
            pPills[i] = buildSegmentedPill(act, pLabels[i], new Runnable() {
                @Override public void run() { selPos[0] = v; refreshBuilderPills.run(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < pPills.length - 1) lp.rightMargin = InGameMenuWidgets.dp(act, 4);
            pRow.addView(pPills[i], lp);
        }
        refreshBuilderPills.run();

        LinearLayout bActions = new LinearLayout(act);
        bActions.setOrientation(LinearLayout.HORIZONTAL);
        bActions.setGravity(Gravity.END);
        TextView cancelRuleBtn = buildStepperBtn(act, "收起");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.rightMargin = InGameMenuWidgets.dp(act, 6);
        bActions.addView(cancelRuleBtn, clp);
        TextView confirmRuleBtn = buildSegmentedPill(act, "加入规则列表", new Runnable() {
            @Override public void run() {
                InGameMenuWidgets.hideKeyboard(startEd);
                int pos = selPos[0];
                int s = InGameMenuWidgets.clamp(safeParseInt(startEd.getText().toString(), 1), 1, 20000);
                int e = InGameMenuWidgets.clamp(safeParseInt(endEd.getText().toString(), 20), 1, 20000);
                int c = e;
                String idList = idxEd.getText().toString().trim().replace('，', ',');
                if (pos == 2 && e < s) e = s;
                if (pos == 3 && idList.isEmpty()) {
                    Toast.makeText(act, "请填写音符编号列表", Toast.LENGTH_SHORT).show();
                    return;
                }
                String[] existing = parseJudgeRuleRows(draft.judgeRules);
                if (existing.length >= 16) {
                    Toast.makeText(act, "最多添加 16 条规则", Toast.LENGTH_SHORT).show();
                    return;
                }
                String row = selJudge[0] + ":" + pos + ":" + s + ":" + e + ":" + c + ":" + selType[0]
                        + (idList.isEmpty() ? "" : ":" + idList);
                draft.judgeRules = draft.judgeRules.trim().isEmpty() ? row : (draft.judgeRules.trim() + ";" + row);
                builderBox.setVisibility(View.GONE);
                rAddToggleBtn.setText("+ 添加规则");
                onDraftEdited();
            }
        });
        styleSegmentedPill(act, confirmRuleBtn, true);
        bActions.addView(confirmRuleBtn);
        builderBox.addView(bActions);
        LinearLayout.LayoutParams bblp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bblp.topMargin = InGameMenuWidgets.dp(act, 6);
        rulesCard.addView(builderBox, bblp);

        rAddToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean opening = builderBox.getVisibility() != View.VISIBLE;
                builderBox.setVisibility(opening ? View.VISIBLE : View.GONE);
                rAddToggleBtn.setText(opening ? "收起编辑" : "+ 添加规则");
            }
        });
        cancelRuleBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(startEd);
                builderBox.setVisibility(View.GONE);
                rAddToggleBtn.setText("+ 添加规则");
            }
        });
        rClearBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                draft.judgeRules = "";
                onDraftEdited();
            }
        });
        root.addView(rulesCard, marginBottomLp(act, 8));

        final int[] boundMode = new int[] { -1 };

        targetInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (bindingUi) return;
                String v = s == null ? "" : s.toString();
                if (draft.autoMode == 1) draft.autoTargetScore = v;
                else if (draft.autoMode == 2) draft.autoTargetAcc = v;
                onDraftEdited();
            }
        });

        slider.setOnSliderListener(new InGameMenuWidgets.OnSliderListener() {
            @Override public void onValueChanged(int value, boolean fromUser) {
                if (!fromUser || bindingUi) return;
                InGameMenuWidgets.hideKeyboard(targetInput);
                if (draft.autoMode == 1) draft.autoTargetScore = Integer.toString(value);
                else if (draft.autoMode == 2) draft.autoTargetAcc = formatAcc(value);
                onDraftEdited();
            }
        });

        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(targetInput);
                if (draft.autoMode == 1) {
                    int cur = safeParseInt(draft.autoTargetScore, 1000000);
                    draft.autoTargetScore = Integer.toString(InGameMenuWidgets.clamp(cur - 10000, 0, 1000000));
                } else {
                    int cur = safeParseAcc(draft.autoTargetAcc, 10000);
                    draft.autoTargetAcc = formatAcc(InGameMenuWidgets.clamp(cur - 50, 0, 10000));
                }
                onDraftEdited();
            }
        });
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(targetInput);
                if (draft.autoMode == 1) {
                    int cur = safeParseInt(draft.autoTargetScore, 1000000);
                    draft.autoTargetScore = Integer.toString(InGameMenuWidgets.clamp(cur + 10000, 0, 1000000));
                } else {
                    int cur = safeParseAcc(draft.autoTargetAcc, 10000);
                    draft.autoTargetAcc = formatAcc(InGameMenuWidgets.clamp(cur + 50, 0, 10000));
                }
                onDraftEdited();
            }
        });

        currentTabSync = new Runnable() {
            @Override public void run() {
                swAuto.setChecked(draft.autoEnabled, false);
                swTouch.setChecked(draft.autoBlockTouch, false);
                for (int i = 0; i < 3; i++) {
                    styleOptionCard(act, modeCards[i], i == draft.autoMode);
                }

                if (draft.autoMode == 0) {
                    apBanner.setVisibility(View.VISIBLE);
                    targetCard.setVisibility(View.GONE);
                } else {
                    apBanner.setVisibility(View.GONE);
                    targetCard.setVisibility(View.VISIBLE);

                    boolean isScore = (draft.autoMode == 1);
                    if (boundMode[0] != draft.autoMode) {
                        boundMode[0] = draft.autoMode;
                        presetsRow.removeAllViews();
                        if (isScore) {
                            targetTitle.setText("目标分数 (0 ~ 1000000)");
                            targetInput.setInputType(InputType.TYPE_CLASS_NUMBER);
                            slider.configure(0, 1000000, 5000);
                            String[] labels = { "100W Φ", "98W V", "96W V", "92W S", "88W A" };
                            final String[] vals = { "1000000", "980000", "960000", "920000", "880000" };
                            populatePresetChips(act, presetsRow, labels, new IntCallback() {
                                @Override public void onSelect(int idx) {
                                    InGameMenuWidgets.hideKeyboard(targetInput);
                                    draft.autoTargetScore = vals[idx];
                                    onDraftEdited();
                                }
                            });
                        } else {
                            targetTitle.setText("目标准确率 % (0.00 ~ 100.00)");
                            targetInput.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                            slider.configure(0, 10000, 25);
                            String[] labels = { "100%", "99.5%", "98.5%", "95.0%" };
                            final String[] vals = { "100.00", "99.50", "98.50", "95.00" };
                            populatePresetChips(act, presetsRow, labels, new IntCallback() {
                                @Override public void onSelect(int idx) {
                                    InGameMenuWidgets.hideKeyboard(targetInput);
                                    draft.autoTargetAcc = vals[idx];
                                    onDraftEdited();
                                }
                            });
                        }
                    }

                    if (isScore) {
                        int v = safeParseInt(draft.autoTargetScore, 1000000);
                        String grade = InGameMenuWidgets.gradeForScore(v);
                        gradeBadge.setText("评级 " + grade);
                        gradeBadge.setTextColor(gradeColor(grade));
                        gradeBadge.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 8));
                        slider.setValue(v, false);
                        syncInputIfNotFocused(targetInput, draft.autoTargetScore);
                    } else {
                        int bp = safeParseAcc(draft.autoTargetAcc, 10000);
                        gradeBadge.setText(formatAcc(bp) + "%");
                        gradeBadge.setTextColor(InGameMenuWidgets.SKY);
                        gradeBadge.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 8));
                        slider.setValue(bp, false);
                        syncInputIfNotFocused(targetInput, draft.autoTargetAcc);
                    }
                }

                final String[] rows = parseJudgeRuleRows(draft.judgeRules);
                rTitle.setText("自定义判定规则 (" + rows.length + "/16 · 仅自动游玩生效)");
                rEmptyHint.setVisibility(rows.length == 0 ? View.VISIBLE : View.GONE);
                rClearBtn.setVisibility(rows.length == 0 ? View.GONE : View.VISIBLE);
                rulesListBox.removeAllViews();
                for (int ri = 0; ri < rows.length; ri++) {
                    final int rmIdx = ri;
                    LinearLayout rowCard = new LinearLayout(act);
                    rowCard.setOrientation(LinearLayout.HORIZONTAL);
                    rowCard.setGravity(Gravity.CENTER_VERTICAL);
                    rowCard.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_INPUT, InGameMenuWidgets.BORDER_SUBTLE, 8));
                    rowCard.setPadding(InGameMenuWidgets.dp(act, 9), InGameMenuWidgets.dp(act, 6),
                            InGameMenuWidgets.dp(act, 9), InGameMenuWidgets.dp(act, 6));

                    TextView rowTv = new TextView(act);
                    rowTv.setText(describeJudgeRuleRow(rows[ri]));
                    rowTv.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
                    rowTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    rowCard.addView(rowTv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView delBtn = new TextView(act);
                    delBtn.setText("删除");
                    delBtn.setTextColor(InGameMenuWidgets.RED);
                    delBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                    delBtn.setPadding(InGameMenuWidgets.dp(act, 6), InGameMenuWidgets.dp(act, 2),
                            InGameMenuWidgets.dp(act, 4), InGameMenuWidgets.dp(act, 2));
                    InGameMenuWidgets.attachPressFeedback(delBtn);
                    delBtn.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            StringBuilder sb = new StringBuilder();
                            for (int k = 0; k < rows.length; k++) {
                                if (k == rmIdx) continue;
                                if (sb.length() > 0) sb.append(';');
                                sb.append(rows[k]);
                            }
                            draft.judgeRules = sb.toString();
                            onDraftEdited();
                        }
                    });
                    rowCard.addView(delBtn);
                    rulesListBox.addView(rowCard, marginBottomLp(act, 4));
                }
            }
        };
    }

    private static String[] parseJudgeRuleRows(String encoded) {
        if (encoded == null || encoded.trim().isEmpty()) return new String[0];
        String[] raw = encoded.trim().split(";");
        java.util.ArrayList<String> list = new java.util.ArrayList<>();
        for (String r : raw) {
            String t = r.trim();
            if (!t.isEmpty()) list.add(t);
        }
        return list.toArray(new String[0]);
    }

    private static String describeJudgeRuleRow(String row) {
        String[] p = row.split(":", -1);
        if (p.length < 6) return row;
        String[] jNames = { "Perfect", "Miss", "Good", "Bad", "早 Good", "晚 Good" };
        String[] tNames = { "全部按键", "Tap", "Drag", "Hold", "Flick" };
        int j = InGameMenuWidgets.clamp(safeParseInt(p[0], 0), 0, 5);
        int pos = InGameMenuWidgets.clamp(safeParseInt(p[1], 1), 1, 6);
        int s = safeParseInt(p[2], 1);
        int e = safeParseInt(p[3], 1);
        int c = safeParseInt(p[4], 1);
        int t = InGameMenuWidgets.clamp(safeParseInt(p[5], 0), 0, 4);
        String idx = p.length >= 7 ? p[6].trim() : "";
        String where;
        if (pos == 1) where = "第 " + s + " 键";
        else if (pos == 2) where = "第 " + s + "~" + e + " 键";
        else if (pos == 3) where = "序号[" + idx + "]";
        else if (pos == 4) where = "随机 " + c + " 键";
        else if (pos == 5) where = "自第 " + s + " 键起连续 " + c + " 键";
        else where = "全谱面";
        return tNames[t] + " · " + where + " → " + jNames[j];
    }

    /* ========================================================================
     * Tab 1: Judgment Guard (2x2 Grid Fits One Screen + Floor Score Slider)
     * ======================================================================== */

    private static void buildGuardTab(final Activity act, LinearLayout root) {
        addSectionLabel(act, root, "判定保护策略（手打救判，与自动游玩完全解耦）");

        String[] titles = { "关闭保护", "保护 AP", "保护 FC", "分数保底" };
        String[] subs   = { "纯净真实判定", "Bad/Good/Miss → P", "Bad/Miss → Good", "低于下限触发救判" };
        final OptionCardHolder[] gridCards = new OptionCardHolder[4];

        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < 2; c++) {
                final int idx = r * 2 + c;
                OptionCardHolder oc = buildOptionCard(act, titles[idx], subs[idx], new Runnable() {
                    @Override public void run() {
                        InGameMenuWidgets.hideKeyboard(menuWindow);
                        draft.guardKind = idx;
                        onDraftEdited();
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                if (c == 0) lp.rightMargin = InGameMenuWidgets.dp(act, 8);
                row.addView(oc.root, lp);
                gridCards[idx] = oc;
            }
            root.addView(row, marginBottomLp(act, 8));
        }

        final TextView hintBox = buildHintText(act, "");
        root.addView(hintBox, marginBottomLp(act, 8));

        // Dynamic floor score card
        final LinearLayout floorCard = buildCard(act);
        LinearLayout topLine = new LinearLayout(act);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView floorTitle = new TextView(act);
        floorTitle.setText("保底分数下限 (1 ~ 1000000)");
        floorTitle.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        floorTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        floorTitle.setTypeface(Typeface.DEFAULT_BOLD);
        topLine.addView(floorTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView gradeBadge = new TextView(act);
        gradeBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        gradeBadge.setTypeface(Typeface.DEFAULT_BOLD);
        gradeBadge.setPadding(InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 3),
                InGameMenuWidgets.dp(act, 8), InGameMenuWidgets.dp(act, 3));
        LinearLayout.LayoutParams gbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        gbLp.rightMargin = InGameMenuWidgets.dp(act, 8);
        topLine.addView(gradeBadge, gbLp);

        final EditText floorInput = buildCompactEditText(act, false, 7);
        topLine.addView(floorInput, new LinearLayout.LayoutParams(
                InGameMenuWidgets.dp(act, 102), ViewGroup.LayoutParams.WRAP_CONTENT));
        floorCard.addView(topLine, marginBottomLp(act, 6));

        LinearLayout sliderRow = new LinearLayout(act);
        sliderRow.setOrientation(LinearLayout.HORIZONTAL);
        sliderRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView minusBtn = buildStepperBtn(act, "－10k");
        final InGameMenuWidgets.AccentSliderView slider = new InGameMenuWidgets.AccentSliderView(act);
        slider.configure(0, 1000000, 5000);
        TextView plusBtn = buildStepperBtn(act, "＋10k");
        sliderRow.addView(minusBtn);
        LinearLayout.LayoutParams slLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        slLp.leftMargin = InGameMenuWidgets.dp(act, 6);
        slLp.rightMargin = InGameMenuWidgets.dp(act, 6);
        sliderRow.addView(slider, slLp);
        sliderRow.addView(plusBtn);
        floorCard.addView(sliderRow, marginBottomLp(act, 8));

        LinearLayout presetsRow = new LinearLayout(act);
        presetsRow.setOrientation(LinearLayout.HORIZONTAL);
        String[] labels = { "96W (V)", "92W (S)", "90W", "88W (A)" };
        final String[] vals = { "960000", "920000", "900000", "880000" };
        populatePresetChips(act, presetsRow, labels, new IntCallback() {
            @Override public void onSelect(int idx) {
                InGameMenuWidgets.hideKeyboard(floorInput);
                draft.guardFloor = vals[idx];
                onDraftEdited();
            }
        });
        floorCard.addView(presetsRow);
        root.addView(floorCard);

        floorInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (bindingUi) return;
                draft.guardFloor = s == null ? "" : s.toString();
                onDraftEdited();
            }
        });

        slider.setOnSliderListener(new InGameMenuWidgets.OnSliderListener() {
            @Override public void onValueChanged(int value, boolean fromUser) {
                if (!fromUser || bindingUi) return;
                InGameMenuWidgets.hideKeyboard(floorInput);
                draft.guardFloor = Integer.toString(value);
                onDraftEdited();
            }
        });

        minusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(floorInput);
                int cur = safeParseInt(draft.guardFloor, 900000);
                draft.guardFloor = Integer.toString(InGameMenuWidgets.clamp(cur - 10000, 1, 1000000));
                onDraftEdited();
            }
        });
        plusBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                InGameMenuWidgets.hideKeyboard(floorInput);
                int cur = safeParseInt(draft.guardFloor, 900000);
                draft.guardFloor = Integer.toString(InGameMenuWidgets.clamp(cur + 10000, 1, 1000000));
                onDraftEdited();
            }
        });

        currentTabSync = new Runnable() {
            @Override public void run() {
                for (int i = 0; i < 4; i++) {
                    styleOptionCard(act, gridCards[i], i == draft.guardKind);
                }
                if (draft.guardKind == 1) {
                    hintBox.setText("保护 AP：手打出现 Good / Bad / Miss 时实时救判为 Perfect，全程保收割。");
                } else if (draft.guardKind == 2) {
                    hintBox.setText("保护 FC：漏键出现 Bad / Miss 时实时改判为 Good 保全连（不改为 Perfect），保留真实 Good 手感判定。");
                } else if (draft.guardKind == 3) {
                    hintBox.setText("分数保底：余量充足时不干预（不强保 FC）；临近目标分时按余量逐步提高救判比例，即将跌破时全面接管。");
                } else {
                    hintBox.setText("当前未开启判定保护，所有判定均按原版真实手打结算。");
                }

                if (draft.guardKind == 3) {
                    floorCard.setVisibility(View.VISIBLE);
                    int v = safeParseInt(draft.guardFloor, 900000);
                    String grade = InGameMenuWidgets.gradeForScore(v);
                    gradeBadge.setText("保底 " + grade);
                    gradeBadge.setTextColor(gradeColor(grade));
                    gradeBadge.setBackground(InGameMenuWidgets.roundRect(act, InGameMenuWidgets.BG_PILL, 0, 8));
                    slider.setValue(InGameMenuWidgets.clamp(v, 0, 1000000), false);
                    syncInputIfNotFocused(floorInput, draft.guardFloor);
                } else {
                    floorCard.setVisibility(View.GONE);
                }
            }
        };
    }

    /* ========================================================================
     * Tab 2: Forced Result (Live Preview Bar + Presets + 4-Col Judge Grid)
     * ======================================================================== */

    private static void buildForcedResultTab(final Activity act, LinearLayout root) {
        LinearLayout headCard = buildCard(act);
        final InGameMenuWidgets.SmoothToggleView swForce = addToggleItem(
                act, headCard, "启用强制结算覆写", "不干扰打歌过程，仅覆写最终结算画面", draft.forceOn,
                new InGameMenuWidgets.OnToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        draft.forceOn = checked;
                        onDraftEdited();
                    }
                });
        addCardDivider(act, headCard);

        LinearLayout presetRow = new LinearLayout(act);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setPadding(0, InGameMenuWidgets.dp(act, 6), 0, InGameMenuWidgets.dp(act, 2));
        populatePresetChips(act, presetRow, new String[] { "一键 100W Φ", "一键 98W FC", "清空归零" }, new IntCallback() {
            @Override public void onSelect(int idx) {
                InGameMenuWidgets.hideKeyboard(menuWindow);
                if (idx == 0) {
                    draft.forceOn = true; draft.forceScore = "1000000"; draft.forceAcc = "100.00";
                    draft.forcePerf = "1000"; draft.forceGood = "0"; draft.forceBad = "0";
                    draft.forceMiss = "0"; draft.forceCombo = "1000"; draft.forceSymbol = 1;
                } else if (idx == 1) {
                    draft.forceOn = true; draft.forceScore = "980000"; draft.forceAcc = "98.00";
                    draft.forcePerf = "940"; draft.forceGood = "60"; draft.forceBad = "0";
                    draft.forceMiss = "0"; draft.forceCombo = "1000"; draft.forceSymbol = 2;
                } else {
                    draft.forceOn = false; draft.forceScore = "0"; draft.forceAcc = "0.00";
                    draft.forcePerf = "0"; draft.forceGood = "0"; draft.forceBad = "0";
                    draft.forceMiss = "0"; draft.forceCombo = "0";
                    draft.forceEarlyOn = false; draft.forceEarly = "0"; draft.forceLate = "0";
                    draft.forceSymbol = 0;
                }
                onDraftEdited();
            }
        });
        headCard.addView(presetRow);
        root.addView(headCard, marginBottomLp(act, 8));

        // Live Single-Line Preview Banner
        final TextView previewBar = new TextView(act);
        previewBar.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        previewBar.setSingleLine(true);
        previewBar.setEllipsize(TextUtils.TruncateAt.END);
        previewBar.setPadding(InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 8),
                InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 8));
        previewBar.setBackground(InGameMenuWidgets.roundRect(
                act, InGameMenuWidgets.BG_CARD_ALT, InGameMenuWidgets.BORDER_SUBTLE, 10));
        root.addView(previewBar, marginBottomLp(act, 8));

        // Score + ACC + Symbol card
        LinearLayout scoreCard = buildCard(act);
        LinearLayout row1 = new LinearLayout(act);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        final EditText etScore = addLabeledFieldInRow(act, row1, "结算分数", false, 8, true);
        final EditText etAcc   = addLabeledFieldInRow(act, row1, "准确率 %", true, 6, false);
        scoreCard.addView(row1, marginBottomLp(act, 8));

        addSubCardLabel(act, scoreCard, "结算评级徽章");
        LinearLayout symRow = new LinearLayout(act);
        symRow.setOrientation(LinearLayout.HORIZONTAL);
        final TextView[] symPills = new TextView[3];
        String[] symLabels = { "按数值自然显示", "强制 Φ", "强制 FC" };
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            TextView pill = buildSegmentedPill(act, symLabels[i], new Runnable() {
                @Override public void run() {
                    InGameMenuWidgets.hideKeyboard(menuWindow);
                    draft.forceSymbol = idx;
                    onDraftEdited();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < 2) lp.rightMargin = InGameMenuWidgets.dp(act, 6);
            symRow.addView(pill, lp);
            symPills[i] = pill;
        }
        scoreCard.addView(symRow);
        root.addView(scoreCard, marginBottomLp(act, 8));

        // Compact 4-Column Judge Grid + Max Combo
        LinearLayout judgeCard = buildCard(act);
        LinearLayout row4 = new LinearLayout(act);
        row4.setOrientation(LinearLayout.HORIZONTAL);
        final EditText etPerf  = addLabeledFieldInRow(act, row4, "Perfect", false, 6, true);
        final EditText etGood  = addLabeledFieldInRow(act, row4, "Good",    false, 6, true);
        final EditText etBad   = addLabeledFieldInRow(act, row4, "Bad",     false, 6, true);
        final EditText etMiss  = addLabeledFieldInRow(act, row4, "Miss",    false, 6, false);
        judgeCard.addView(row4, marginBottomLp(act, 8));

        LinearLayout comboRow = new LinearLayout(act);
        comboRow.setOrientation(LinearLayout.HORIZONTAL);
        final EditText etCombo = addLabeledFieldInRow(act, comboRow, "最大连击 (Max Combo)", false, 6, false);
        judgeCard.addView(comboRow);
        root.addView(judgeCard, marginBottomLp(act, 8));

        // Early / Late Card
        LinearLayout earlyCard = buildCard(act);
        final InGameMenuWidgets.SmoothToggleView swEarly = addToggleItem(
                act, earlyCard, "自定义 Early / Late", "开启后强制覆写 Good 早/晚分布", draft.forceEarlyOn,
                new InGameMenuWidgets.OnToggleListener() {
                    @Override public void onToggle(boolean checked) {
                        draft.forceEarlyOn = checked;
                        onDraftEdited();
                    }
                });
        final LinearLayout earlyRow = new LinearLayout(act);
        earlyRow.setOrientation(LinearLayout.HORIZONTAL);
        earlyRow.setPadding(0, InGameMenuWidgets.dp(act, 8), 0, 0);
        final EditText etEarly = addLabeledFieldInRow(act, earlyRow, "Early", false, 6, true);
        final EditText etLate  = addLabeledFieldInRow(act, earlyRow, "Late",  false, 6, false);
        earlyCard.addView(earlyRow);
        root.addView(earlyCard);

        bindTextWatcher(etScore, new StrCallback() { @Override public void onText(String s) { draft.forceScore = s; onDraftEdited(); } });
        bindTextWatcher(etAcc,   new StrCallback() { @Override public void onText(String s) { draft.forceAcc = s; onDraftEdited(); } });
        bindTextWatcher(etPerf,  new StrCallback() { @Override public void onText(String s) { draft.forcePerf = s; onDraftEdited(); } });
        bindTextWatcher(etGood,  new StrCallback() { @Override public void onText(String s) { draft.forceGood = s; onDraftEdited(); } });
        bindTextWatcher(etBad,   new StrCallback() { @Override public void onText(String s) { draft.forceBad = s; onDraftEdited(); } });
        bindTextWatcher(etMiss,  new StrCallback() { @Override public void onText(String s) { draft.forceMiss = s; onDraftEdited(); } });
        bindTextWatcher(etCombo, new StrCallback() { @Override public void onText(String s) { draft.forceCombo = s; onDraftEdited(); } });
        bindTextWatcher(etEarly, new StrCallback() { @Override public void onText(String s) { draft.forceEarly = s; onDraftEdited(); } });
        bindTextWatcher(etLate,  new StrCallback() { @Override public void onText(String s) { draft.forceLate = s; onDraftEdited(); } });

        currentTabSync = new Runnable() {
            @Override public void run() {
                swForce.setChecked(draft.forceOn, false);
                swEarly.setChecked(draft.forceEarlyOn, false);
                earlyRow.setVisibility(draft.forceEarlyOn ? View.VISIBLE : View.GONE);

                for (int i = 0; i < 3; i++) {
                    styleSegmentedPill(act, symPills[i], i == draft.forceSymbol);
                }

                syncInputIfNotFocused(etScore, draft.forceScore);
                syncInputIfNotFocused(etAcc, draft.forceAcc);
                syncInputIfNotFocused(etPerf, draft.forcePerf);
                syncInputIfNotFocused(etGood, draft.forceGood);
                syncInputIfNotFocused(etBad, draft.forceBad);
                syncInputIfNotFocused(etMiss, draft.forceMiss);
                syncInputIfNotFocused(etCombo, draft.forceCombo);
                syncInputIfNotFocused(etEarly, draft.forceEarly);
                syncInputIfNotFocused(etLate, draft.forceLate);

                int sc = safeParseInt(draft.forceScore, 1000000);
                String grade = draft.forceSymbol == 1 ? "Φ"
                        : (draft.forceSymbol == 2 ? InGameMenuWidgets.gradeForScore(sc) + " (FC)"
                        : InGameMenuWidgets.gradeForScore(sc));
                String prefix = draft.forceOn ? "预览：" : "预览（未启用）：";
                previewBar.setText(prefix + sc + "  ·  " + draft.forceAcc + "%  ·  " + grade
                        + "  ·  P:" + emptyZero(draft.forcePerf)
                        + " G:" + emptyZero(draft.forceGood)
                        + " B:" + emptyZero(draft.forceBad)
                        + " M:" + emptyZero(draft.forceMiss)
                        + "  ·  Max " + emptyZero(draft.forceCombo));
                previewBar.setTextColor(draft.forceOn ? InGameMenuWidgets.TEXT_PRIMARY : InGameMenuWidgets.TEXT_MUTED);
            }
        };
    }

    /* ========================================================================
     * Tab 3: Status, Sync & HUD Floating Alpha + One-Tap Panic Reset
     * ======================================================================== */

    private static String formatChapterStatusText() {
        String s = InGameChapterHost.summary();
        String d = Native.chapterDiag();
        if (d != null && !d.isEmpty()) {
            return s + "\n" + d;
        }
        return s;
    }

    private static void buildStatusTab(final Activity act, LinearLayout root) {
        addSectionLabel(act, root, "运行状态与资源同步");

        int[] st = Native.status();
        boolean ready = st != null && st.length > 0 && st[0] == 1;
        int guardHits = st != null && st.length > 2 ? st[2] : 0;

        // 2x2 Status Grid
        LinearLayout r1 = new LinearLayout(act);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        final TextView engineVal = addStatusCardInRow(act, r1, "引擎 4.2.0 · 离线版 2.0.6",
                ready ? "● 已就绪 (Hooks Active)" : "● 未就绪",
                ready ? InGameMenuWidgets.GREEN : InGameMenuWidgets.RED, true, null, null);
        final TextView guardVal = addStatusCardInRow(act, r1, "判定保护累计触发",
                guardHits + " 次", InGameMenuWidgets.SKY, false, "刷新", new Runnable() {
                    @Override public void run() {
                        if (currentTabSync != null) currentTabSync.run();
                        Toast.makeText(act, "状态已刷新", Toast.LENGTH_SHORT).show();
                    }
                });
        root.addView(r1, marginBottomLp(act, 8));

        LinearLayout r2 = new LinearLayout(act);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        final TextView skinVal = addStatusCardInRow(act, r2, "音符皮肤同步",
                InGameSkinHost.summary(), InGameMenuWidgets.TEXT_PRIMARY, true, "重同步", new Runnable() {
                    @Override public void run() {
                        InGameSkinHost.forceResyncAsync(act);
                        Toast.makeText(act, "已请求重新拉取音符皮肤（下一局生效）", Toast.LENGTH_SHORT).show();
                    }
                });
        final TextView chVal = addStatusCardInRow(act, r2, "自制章节与谱面",
                formatChapterStatusText(), InGameMenuWidgets.TEXT_PRIMARY, false, "重同步", new Runnable() {
                    @Override public void run() {
                        InGameChapterHost.forceResyncAsync(act);
                        Toast.makeText(act, "已请求重新拉取自制章节（重进选章生效）", Toast.LENGTH_SHORT).show();
                    }
                });
        chVal.setMaxLines(4);
        chVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        root.addView(r2, marginBottomLp(act, 8));

        // Floating Button Opacity Card
        LinearLayout alphaCard = buildCard(act);
        LinearLayout aTop = new LinearLayout(act);
        aTop.setOrientation(LinearLayout.HORIZONTAL);
        aTop.setGravity(Gravity.CENTER_VERTICAL);

        TextView aTitle = new TextView(act);
        aTitle.setText("悬浮球待机不透明度");
        aTitle.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        aTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aTitle.setTypeface(Typeface.DEFAULT_BOLD);
        aTop.addView(aTitle, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final TextView aVal = new TextView(act);
        aVal.setTextColor(InGameMenuWidgets.ACCENT_CYAN);
        aVal.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        aVal.setTypeface(Typeface.DEFAULT_BOLD);
        aTop.addView(aVal);
        alphaCard.addView(aTop, marginBottomLp(act, 4));

        final InGameMenuWidgets.AccentSliderView aSlider = new InGameMenuWidgets.AccentSliderView(act);
        aSlider.configure(30, 100, 5);
        alphaCard.addView(aSlider);
        aSlider.setOnSliderListener(new InGameMenuWidgets.OnSliderListener() {
            @Override public void onValueChanged(int value, boolean fromUser) {
                if (!fromUser || bindingUi) return;
                draft.floatingAlpha = value;
                currentAlphaPct = value;
                onDraftEdited();
            }
        });
        root.addView(alphaCard, marginBottomLp(act, 8));

        if (Store.EMBEDDED_OFFLINE_MODE) {
            TextView consoleBtn = new TextView(act);
            consoleBtn.setText("返回独立控制台（存档 / 皮肤 / 自制谱）");
            consoleBtn.setGravity(Gravity.CENTER);
            consoleBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
            consoleBtn.setTypeface(Typeface.DEFAULT_BOLD);
            consoleBtn.setTextColor(InGameMenuWidgets.ACCENT_CYAN);
            consoleBtn.setBackground(InGameMenuWidgets.roundRect(act, 0x1A38BDF8, 0x4438BDF8, 10));
            consoleBtn.setPadding(InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 10),
                    InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 10));
            InGameMenuWidgets.attachPressFeedback(consoleBtn);
            consoleBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    setMenuOpen(act, false);
                    Intent i = new Intent(act, HomeActivity.class);
                    i.putExtra(HomeActivity.EXTRA_FORCE_CONSOLE, true);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                    act.startActivity(i);
                }
            });
            root.addView(consoleBtn, marginBottomLp(act, 8));
        }

        // One-tap Reset All Assists to Draft
        TextView panicBtn = new TextView(act);
        panicBtn.setText("一键关闭全部辅助功能（写入草稿，点「保存并应用」提交）");
        panicBtn.setGravity(Gravity.CENTER);
        panicBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        panicBtn.setTypeface(Typeface.DEFAULT_BOLD);
        panicBtn.setTextColor(InGameMenuWidgets.RED);
        panicBtn.setBackground(InGameMenuWidgets.roundRect(act, 0x1AF87171, 0x44F87171, 10));
        panicBtn.setPadding(InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 10),
                InGameMenuWidgets.dp(act, 12), InGameMenuWidgets.dp(act, 10));
        InGameMenuWidgets.attachPressFeedback(panicBtn);
        panicBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                draft.autoEnabled = false;
                draft.guardKind = 0;
                draft.forceOn = false;
                onDraftEdited();
                Toast.makeText(act, "已将所有辅助开关在草稿中关闭，请点击「保存并应用」使其生效", Toast.LENGTH_SHORT).show();
            }
        });
        root.addView(panicBtn, marginBottomLp(act, 6));

        currentTabSync = new Runnable() {
            @Override public void run() {
                int[] cur = Native.status();
                boolean ok = cur != null && cur.length > 0 && cur[0] == 1;
                int hits = cur != null && cur.length > 2 ? cur[2] : 0;
                engineVal.setText(ok ? "● 已就绪 (Hooks Active)" : "● 未就绪");
                engineVal.setTextColor(ok ? InGameMenuWidgets.GREEN : InGameMenuWidgets.RED);
                guardVal.setText(hits + " 次");
                skinVal.setText(InGameSkinHost.summary());
                chVal.setText(formatChapterStatusText());
                aVal.setText(draft.floatingAlpha + "%");
                aSlider.setValue(draft.floatingAlpha, false);
            }
        };
    }

    /* ========================================================================
     * Clean Reusable Layout & Component Helpers
     * ======================================================================== */

    private interface IntCallback { void onSelect(int idx); }
    private interface StrCallback { void onText(String s); }

    private static final class OptionCardHolder {
        LinearLayout root;
        TextView title;
        TextView sub;
    }

    private static LinearLayout buildCard(Context ctx) {
        LinearLayout card = new LinearLayout(ctx);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(InGameMenuWidgets.roundRect(
                ctx, InGameMenuWidgets.BG_CARD, InGameMenuWidgets.BORDER_SUBTLE, 14));
        card.setPadding(InGameMenuWidgets.dp(ctx, 12), InGameMenuWidgets.dp(ctx, 10),
                InGameMenuWidgets.dp(ctx, 12), InGameMenuWidgets.dp(ctx, 10));
        return card;
    }

    private static void addCardDivider(Context ctx, LinearLayout card) {
        View d = new View(ctx);
        d.setBackgroundColor(InGameMenuWidgets.DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, InGameMenuWidgets.dp(ctx, 1)));
        lp.topMargin = InGameMenuWidgets.dp(ctx, 8);
        lp.bottomMargin = InGameMenuWidgets.dp(ctx, 8);
        card.addView(d, lp);
    }

    private static void addSectionLabel(Context ctx, LinearLayout parent, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(InGameMenuWidgets.TEXT_SEC);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = marginBottomLp(ctx, 6);
        lp.topMargin = InGameMenuWidgets.dp(ctx, 2);
        parent.addView(tv, lp);
    }

    private static void addSubCardLabel(Context ctx, LinearLayout card, String text) {
        TextView tv = new TextView(ctx);
        tv.setText(text);
        tv.setTextColor(InGameMenuWidgets.TEXT_SEC);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        card.addView(tv, marginBottomLp(ctx, 5));
    }

    private static TextView buildHintText(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextColor(InGameMenuWidgets.TEXT_SEC);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        t.setBackground(InGameMenuWidgets.roundRect(ctx, InGameMenuWidgets.BG_CARD, 0, 10));
        t.setPadding(InGameMenuWidgets.dp(ctx, 12), InGameMenuWidgets.dp(ctx, 8),
                InGameMenuWidgets.dp(ctx, 12), InGameMenuWidgets.dp(ctx, 8));
        return t;
    }

    private static InGameMenuWidgets.SmoothToggleView addToggleItem(
            Context ctx, LinearLayout card, String title, String sub, boolean initial,
            final InGameMenuWidgets.OnToggleListener listener) {
        LinearLayout row = new LinearLayout(ctx);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout texts = new LinearLayout(ctx);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        texts.addView(t);

        TextView s = new TextView(ctx);
        s.setText(sub);
        s.setTextColor(InGameMenuWidgets.TEXT_SEC);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        texts.addView(s);
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final InGameMenuWidgets.SmoothToggleView sw = new InGameMenuWidgets.SmoothToggleView(ctx);
        sw.setChecked(initial, false);
        sw.setOnToggleListener(listener);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.performClick(); }
        });
        row.addView(sw);
        card.addView(row);
        return sw;
    }

    private static OptionCardHolder buildOptionCard(Context ctx, String title, String sub, final Runnable onClick) {
        OptionCardHolder h = new OptionCardHolder();
        h.root = new LinearLayout(ctx);
        h.root.setOrientation(LinearLayout.VERTICAL);
        h.root.setPadding(InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 9),
                InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 9));

        h.title = new TextView(ctx);
        h.title.setText(title);
        h.title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        h.title.setTypeface(Typeface.DEFAULT_BOLD);
        h.root.addView(h.title);

        h.sub = new TextView(ctx);
        h.sub.setText(sub);
        h.sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        h.root.addView(h.sub);

        InGameMenuWidgets.attachPressFeedback(h.root);
        h.root.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return h;
    }

    private static void styleOptionCard(Context ctx, OptionCardHolder h, boolean selected) {
        h.root.setBackground(InGameMenuWidgets.roundRect(
                ctx,
                selected ? InGameMenuWidgets.BG_SELECTED : InGameMenuWidgets.BG_CARD,
                selected ? InGameMenuWidgets.BORDER_ACTIVE : InGameMenuWidgets.BORDER_SUBTLE,
                12));
        h.title.setTextColor(selected ? Color.WHITE : InGameMenuWidgets.TEXT_PRIMARY);
        h.sub.setTextColor(selected ? InGameMenuWidgets.ACCENT_CYAN : InGameMenuWidgets.TEXT_SEC);
    }

    private static TextView buildSegmentedPill(Context ctx, String text, final Runnable onClick) {
        TextView pill = new TextView(ctx);
        pill.setText(text);
        pill.setGravity(Gravity.CENTER);
        pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        pill.setPadding(InGameMenuWidgets.dp(ctx, 8), InGameMenuWidgets.dp(ctx, 7),
                InGameMenuWidgets.dp(ctx, 8), InGameMenuWidgets.dp(ctx, 7));
        InGameMenuWidgets.attachPressFeedback(pill);
        pill.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return pill;
    }

    private static void styleSegmentedPill(Context ctx, TextView pill, boolean selected) {
        pill.setBackground(InGameMenuWidgets.roundRect(
                ctx,
                selected ? InGameMenuWidgets.ACCENT : InGameMenuWidgets.BG_PILL,
                selected ? 0 : InGameMenuWidgets.BORDER_SUBTLE,
                9));
        pill.setTextColor(selected ? Color.WHITE : InGameMenuWidgets.TEXT_SEC);
        pill.setTypeface(selected ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
    }

    private static TextView buildStepperBtn(Context ctx, String text) {
        TextView btn = new TextView(ctx);
        btn.setText(text);
        btn.setGravity(Gravity.CENTER);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        btn.setBackground(InGameMenuWidgets.roundRect(
                ctx, InGameMenuWidgets.BG_PILL, InGameMenuWidgets.BORDER_SUBTLE, 8));
        btn.setPadding(InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 5),
                InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 5));
        InGameMenuWidgets.attachPressFeedback(btn);
        return btn;
    }

    private static void populatePresetChips(Context ctx, LinearLayout row, String[] labels, final IntCallback cb) {
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView chip = new TextView(ctx);
            chip.setText(labels[i]);
            chip.setGravity(Gravity.CENTER);
            chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            chip.setTextColor(InGameMenuWidgets.TEXT_SEC);
            chip.setBackground(InGameMenuWidgets.roundRect(
                    ctx, InGameMenuWidgets.BG_PILL, InGameMenuWidgets.BORDER_SUBTLE, 8));
            chip.setPadding(InGameMenuWidgets.dp(ctx, 6), InGameMenuWidgets.dp(ctx, 6),
                    InGameMenuWidgets.dp(ctx, 6), InGameMenuWidgets.dp(ctx, 6));
            InGameMenuWidgets.attachPressFeedback(chip);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cb.onSelect(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i < labels.length - 1) lp.rightMargin = InGameMenuWidgets.dp(ctx, 6);
            row.addView(chip, lp);
        }
    }

    private static EditText buildCompactEditText(Context ctx, boolean decimal, int maxLen) {
        EditText et = new EditText(ctx);
        et.setTextColor(InGameMenuWidgets.TEXT_PRIMARY);
        et.setHintTextColor(InGameMenuWidgets.TEXT_MUTED);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        et.setSingleLine(true);
        et.setGravity(Gravity.CENTER_VERTICAL);
        et.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        et.setInputType(decimal
                ? (InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL)
                : InputType.TYPE_CLASS_NUMBER);
        et.setFilters(new InputFilter[] { new InputFilter.LengthFilter(maxLen) });
        et.setBackground(InGameMenuWidgets.roundRect(
                ctx, InGameMenuWidgets.BG_INPUT, InGameMenuWidgets.BORDER_SUBTLE, 9));
        et.setPadding(InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 6),
                InGameMenuWidgets.dp(ctx, 10), InGameMenuWidgets.dp(ctx, 6));
        return et;
    }

    private static EditText addLabeledFieldInRow(
            Context ctx, LinearLayout row, String label, boolean decimal, int maxLen, boolean rightMargin) {
        LinearLayout box = new LinearLayout(ctx);
        box.setOrientation(LinearLayout.VERTICAL);

        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setTextColor(InGameMenuWidgets.TEXT_SEC);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        box.addView(tv);

        EditText et = buildCompactEditText(ctx, decimal, maxLen);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = InGameMenuWidgets.dp(ctx, 3);
        box.addView(et, elp);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMargin) blp.rightMargin = InGameMenuWidgets.dp(ctx, 7);
        row.addView(box, blp);
        return et;
    }

    private static TextView addStatusCardInRow(
            Context ctx, LinearLayout row, String title, String val, int valColor,
            boolean rightMargin, String actionLabel, final Runnable onAction) {
        LinearLayout card = buildCard(ctx);
        LinearLayout top = new LinearLayout(ctx);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView t = new TextView(ctx);
        t.setText(title);
        t.setTextColor(InGameMenuWidgets.TEXT_SEC);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        top.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        if (actionLabel != null && onAction != null) {
            TextView act = new TextView(ctx);
            act.setText(actionLabel);
            act.setTextColor(InGameMenuWidgets.ACCENT_CYAN);
            act.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
            act.setBackground(InGameMenuWidgets.roundRect(ctx, InGameMenuWidgets.BG_PILL, 0, 7));
            act.setPadding(InGameMenuWidgets.dp(ctx, 7), InGameMenuWidgets.dp(ctx, 2),
                    InGameMenuWidgets.dp(ctx, 7), InGameMenuWidgets.dp(ctx, 2));
            InGameMenuWidgets.attachPressFeedback(act);
            act.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { onAction.run(); }
            });
            top.addView(act);
        }
        card.addView(top, marginBottomLp(ctx, 4));

        TextView vTv = new TextView(ctx);
        vTv.setText(val);
        vTv.setTextColor(valColor);
        vTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        vTv.setTypeface(Typeface.DEFAULT_BOLD);
        vTv.setMaxLines(2);
        vTv.setEllipsize(TextUtils.TruncateAt.END);
        card.addView(vTv);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (rightMargin) lp.rightMargin = InGameMenuWidgets.dp(ctx, 8);
        row.addView(card, lp);
        return vTv;
    }

    private static void bindTextWatcher(EditText et, final StrCallback cb) {
        et.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                if (!bindingUi) cb.onText(s == null ? "" : s.toString());
            }
        });
    }

    private static void syncInputIfNotFocused(EditText et, String value) {
        String target = value == null ? "" : value;
        if (!et.hasFocus() && !target.equals(et.getText().toString())) {
            et.setText(target);
            et.setSelection(target.length());
        }
    }

    private static LinearLayout.LayoutParams marginBottomLp(Context ctx, int bottomDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = InGameMenuWidgets.dp(ctx, bottomDp);
        return lp;
    }

    /* ========================================================================
     * 3. Menu Open / Close Animations
     * ======================================================================== */

    private static void setMenuOpen(Activity activity, boolean open) {
        if (windowBackdrop == null || menuWindow == null) return;
        if (menuOpen == open) return;
        menuOpen = open;

        if (sidebarTriggerBadge != null) {
            sidebarTriggerBadge.setText(triggerLabel(currentTrigger));
        }

        if (open) {
            MAIN.removeCallbacks(AUTO_SHRINK_RUNNABLE);
            if (floatBtnWrap != null) floatBtnWrap.setVisibility(View.GONE);
            if (committed.countDiff(draft) == 0) {
                DraftState latest = DraftState.fromStore(Store.load(activity));
                committed = latest.copy();
                draft = latest.copy();
            }
            rebuildCurrentTab(activity);
            updateChromeState();

            windowBackdrop.setVisibility(View.VISIBLE);
            windowBackdrop.setAlpha(0f);
            menuWindow.setScaleX(0.92f);
            menuWindow.setScaleY(0.92f);
            menuWindow.setAlpha(0f);
            windowBackdrop.animate().alpha(1f).setDuration(180).setListener(null).start();
            menuWindow.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(220)
                    .setInterpolator(new OvershootInterpolator(0.85f)).start();
        } else {
            InGameMenuWidgets.hideKeyboard(menuWindow);
            windowBackdrop.animate().alpha(0f).setDuration(150).setListener(new AnimatorListenerAdapter() {
                @Override
                public void onAnimationEnd(Animator animation) {
                    if (!menuOpen && windowBackdrop != null) {
                        windowBackdrop.setVisibility(View.GONE);
                    }
                }
            }).start();
            menuWindow.animate().scaleX(0.94f).scaleY(0.94f).alpha(0f).setDuration(140).start();
            if (currentTrigger == Store.TRIGGER_FLOATING && floatBtnWrap != null) {
                floatBtnWrap.setVisibility(View.VISIBLE);
                expandFloatFromSide();
                scheduleAutoShrink();
            }
            updateChromeState();
        }
    }

    /* ========================================================================
     * 4. Parsing & Formatting Helpers
     * ======================================================================== */

    private static int safeParseInt(String raw, int fallback) {
        try {
            if (raw == null || raw.trim().isEmpty()) return fallback;
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static int safeParseAcc(String raw, int fallback) {
        try {
            if (raw == null || raw.trim().isEmpty()) return fallback;
            String clean = raw.trim().replace("%", "");
            if (!clean.matches("[0-9]{1,3}(\\.[0-9]{1,2})?")) return fallback;
            return InGameMenuWidgets.clamp(
                    new BigDecimal(clean).multiply(new BigDecimal(100)).intValueExact(), 0, 10000);
        } catch (Throwable ignored) {
            return fallback;
        }
    }

    private static int parseIntBounded(String raw, int lo, int hi, String label, int emptyFallback) {
        if (raw == null || raw.trim().isEmpty()) return emptyFallback;
        try {
            int v = Integer.parseInt(raw.trim());
            if (v < lo || v > hi) throw new IllegalArgumentException(label + "须在 " + lo + " ~ " + hi + " 之间");
            return v;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(label + "必须是整数");
        }
    }

    private static int parseAccBounded(String raw, String label) {
        if (raw == null || raw.trim().isEmpty()) return 10000;
        String clean = raw.trim().replace("%", "");
        if (!clean.matches("[0-9]{1,3}(\\.[0-9]{1,2})?")) {
            throw new IllegalArgumentException(label + "格式错误，例如 99.50");
        }
        int bp = new BigDecimal(clean).multiply(new BigDecimal(100)).intValueExact();
        if (bp < 0 || bp > 10000) throw new IllegalArgumentException(label + "须在 0 ~ 100% 之间");
        return bp;
    }

    private static String formatAcc(int bp) {
        return String.format(Locale.US, "%.2f", bp / 100.0);
    }

    private static String emptyZero(String raw) {
        return (raw == null || raw.trim().isEmpty()) ? "0" : raw.trim();
    }

    private static int gradeColor(String grade) {
        if ("Φ".equals(grade)) return InGameMenuWidgets.AMBER;
        if ("V".equals(grade) || "S".equals(grade)) return InGameMenuWidgets.SKY;
        if ("A".equals(grade) || "B".equals(grade)) return InGameMenuWidgets.GREEN;
        return InGameMenuWidgets.TEXT_SEC;
    }
}
