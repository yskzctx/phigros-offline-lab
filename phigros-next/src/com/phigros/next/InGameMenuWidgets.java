package com.phigros.next;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.GradientDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewParent;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.InputMethodManager;

/**
 * Pure native Canvas-drawn widgets and HUD palette for Phigros Next's in-game floating panel.
 * Replaces stock Android Switch / SeekBar so Unity's theme never distorts control appearance.
 */
final class InGameMenuWidgets {
    private InGameMenuWidgets() {}

    /* ---- HyperOS / MIUIX Dark Glass HUD Palette ---- */
    static final int BG_WINDOW     = 0xF4101521;
    static final int BG_SIDEBAR    = 0xFF141B2B;
    static final int BG_CARD       = 0xFF192031;
    static final int BG_CARD_ALT   = 0xFF1E273B;
    static final int BG_PILL       = 0xFF232C42;
    static final int BG_INPUT      = 0xFF121826;
    static final int BG_SELECTED   = 0x2E4E7BFF;

    static final int ACCENT        = 0xFF4E7BFF;
    static final int ACCENT_START  = 0xFF5B7CFA;
    static final int ACCENT_END    = 0xFF4361EE;
    static final int ACCENT_CYAN   = 0xFF38BDF8;

    static final int TEXT_PRIMARY  = 0xFFF3F6FC;
    static final int TEXT_SEC      = 0xFF94A3B8;
    static final int TEXT_MUTED    = 0xFF64748B;

    static final int BORDER_SUBTLE = 0x20FFFFFF;
    static final int BORDER_ACTIVE = 0x994E7BFF;
    static final int DIVIDER       = 0x16FFFFFF;

    static final int GREEN         = 0xFF34D399;
    static final int SKY           = 0xFF38BDF8;
    static final int AMBER         = 0xFFFBBF24;
    static final int RED           = 0xFFF87171;

    static final int ICON_AUTO   = 0;
    static final int ICON_GUARD  = 1;
    static final int ICON_FORCE  = 2;
    static final int ICON_STATUS = 3;
    static final int ICON_CLOSE  = 4;

    static int dp(Context ctx, float dp) {
        return (int) (dp * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }

    static float dpf(Context ctx, float dp) {
        return dp * ctx.getResources().getDisplayMetrics().density;
    }

    static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    static GradientDrawable roundRect(Context ctx, int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dpf(ctx, radiusDp));
        d.setColor(fillColor);
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, dp(ctx, 1)), strokeColor);
        }
        return d;
    }

    static GradientDrawable gradientRect(Context ctx, int startColor, int endColor, int strokeColor, int radiusDp) {
        GradientDrawable d = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[] { startColor, endColor }
        );
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dpf(ctx, radiusDp));
        if (strokeColor != 0) {
            d.setStroke(Math.max(1, dp(ctx, 1)), strokeColor);
        }
        return d;
    }

    static String gradeForScore(int score) {
        if (score >= 1000000) return "Φ";
        if (score >= 960000)  return "V";
        if (score >= 920000)  return "S";
        if (score >= 880000)  return "A";
        if (score >= 820000)  return "B";
        if (score >= 700000)  return "C";
        return "False";
    }

    @SuppressLint("ClickableViewAccessibility")
    static void attachPressFeedback(final View view) {
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                int act = event.getActionMasked();
                if (act == MotionEvent.ACTION_DOWN) {
                    v.animate().scaleX(0.96f).scaleY(0.96f).setDuration(80).start();
                } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                }
                return false;
            }
        });
    }

    static void hideKeyboard(View v) {
        if (v == null) return;
        InputMethodManager imm = (InputMethodManager) v.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
        }
        v.clearFocus();
    }

    static Bitmap renderAppIconBitmap(int sizePx) {
        int s = Math.max(48, sizePx);
        Bitmap bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bmp);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        float r = s * 0.28f;
        p.setShader(new LinearGradient(0f, 0f, s, s,
                Color.parseColor("#7B2D78"), Color.parseColor("#4B6AD4"), Shader.TileMode.CLAMP));
        c.drawRoundRect(new RectF(s * 0.04f, s * 0.04f, s * 0.96f, s * 0.96f), r, r, p);

        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(s * 0.03f);
        p.setColor(0x55FFFFFF);
        c.drawRoundRect(new RectF(s * 0.055f, s * 0.055f, s * 0.945f, s * 0.945f), r, r, p);

        p.setStrokeWidth(s * 0.075f);
        p.setStrokeJoin(Paint.Join.ROUND);
        p.setColor(Color.WHITE);
        float cx = s * 0.50f;
        float cy = s * 0.50f;
        float d = s * 0.25f;
        Path diamond = new Path();
        diamond.moveTo(cx, cy - d);
        diamond.lineTo(cx + d, cy);
        diamond.lineTo(cx, cy + d);
        diamond.lineTo(cx - d, cy);
        diamond.close();
        c.drawPath(diamond, p);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFE89E);
        c.drawCircle(cx, cy, s * 0.085f, p);
        return bmp;
    }

    /* ========================================================================
     * 1. SmoothToggleView (44dp x 24dp Custom Pill Switch with ValueAnimator)
     * ======================================================================== */

    interface OnToggleListener {
        void onToggle(boolean checked);
    }

    static final class SmoothToggleView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private boolean checked = false;
        private float progress = 0f;
        private ValueAnimator anim;
        private OnToggleListener listener;

        SmoothToggleView(Context context) {
            super(context);
            setClickable(true);
            setFocusable(true);
            setOnClickListener(new OnClickListener() {
                @Override
                public void onClick(View v) {
                    setChecked(!checked, true);
                    if (listener != null) listener.onToggle(checked);
                }
            });
        }

        void setOnToggleListener(OnToggleListener l) {
            this.listener = l;
        }

        void setChecked(boolean value, boolean animate) {
            if (this.checked == value && (!animate || Math.abs(progress - (value ? 1f : 0f)) < 0.01f)) {
                return;
            }
            this.checked = value;
            float target = value ? 1f : 0f;
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            if (!animate) {
                progress = target;
                invalidate();
                return;
            }
            anim = ValueAnimator.ofFloat(progress, target);
            anim.setDuration(180);
            anim.setInterpolator(new DecelerateInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    progress = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            setMeasuredDimension(dp(getContext(), 44), dp(getContext(), 24));
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            float r = h / 2f;

            // Interpolate track color: #2D374D -> #4E7BFF
            int trackColor = blendColor(0xFF2D374D, ACCENT, progress);
            trackRect.set(0f, 0f, w, h);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(trackColor);
            canvas.drawRoundRect(trackRect, r, r, paint);

            if (progress < 0.99f) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(Math.max(1f, dpf(getContext(), 1)));
                paint.setColor(blendColor(0x28FFFFFF, 0x00FFFFFF, progress));
                canvas.drawRoundRect(trackRect, r, r, paint);
            }

            // Thumb with soft shadow
            float pad = dpf(getContext(), 2.5f);
            float thumbR = (h - pad * 2f) * 0.5f;
            float startCx = pad + thumbR;
            float endCx = w - pad - thumbR;
            float cx = startCx + (endCx - startCx) * progress;
            float cy = h * 0.5f;

            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0x33000000);
            canvas.drawCircle(cx, cy + dpf(getContext(), 1f), thumbR + dpf(getContext(), 0.5f), paint);

            paint.setColor(Color.WHITE);
            canvas.drawCircle(cx, cy, thumbR, paint);
        }
    }

    private static int blendColor(int c0, int c1, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int a = (int) (Color.alpha(c0) + (Color.alpha(c1) - Color.alpha(c0)) * t);
        int r = (int) (Color.red(c0) + (Color.red(c1) - Color.red(c0)) * t);
        int g = (int) (Color.green(c0) + (Color.green(c1) - Color.green(c0)) * t);
        int b = (int) (Color.blue(c0) + (Color.blue(c1) - Color.blue(c0)) * t);
        return Color.argb(a, r, g, b);
    }

    /* ========================================================================
     * 2. AccentSliderView (34dp Touch Area + Gradient Fill + Glow Thumb)
     * ======================================================================== */

    interface OnSliderListener {
        void onValueChanged(int value, boolean fromUser);
    }

    static final class AccentSliderView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF trackRect = new RectF();
        private final RectF activeRect = new RectF();
        private int min = 0;
        private int max = 100;
        private int step = 1;
        private int value = 50;
        private boolean dragging = false;
        private OnSliderListener listener;

        AccentSliderView(Context context) {
            super(context);
            setClickable(true);
        }

        void configure(int min, int max, int step) {
            this.min = min;
            this.max = Math.max(min + 1, max);
            this.step = Math.max(1, step);
            this.value = clamp(this.value, this.min, this.max);
            invalidate();
        }

        void setValue(int val, boolean notifyUser) {
            int snapped = snap(val);
            if (snapped == this.value && !notifyUser) return;
            this.value = snapped;
            invalidate();
            if (notifyUser && listener != null) {
                listener.onValueChanged(this.value, true);
            }
        }

        void setOnSliderListener(OnSliderListener l) {
            this.listener = l;
        }

        private int snap(int raw) {
            int clamped = clamp(raw, min, max);
            if (step <= 1) return clamped;
            int offset = clamped - min;
            int snappedOffset = Math.round((float) offset / step) * step;
            return clamp(min + snappedOffset, min, max);
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int w = MeasureSpec.getSize(widthMeasureSpec);
            setMeasuredDimension(w, dp(getContext(), 34));
        }

        @Override
        @SuppressLint("ClickableViewAccessibility")
        public boolean onTouchEvent(MotionEvent e) {
            int act = e.getActionMasked();
            if (act == MotionEvent.ACTION_DOWN) {
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                dragging = true;
                updateFromTouchX(e.getX());
                return true;
            } else if (act == MotionEvent.ACTION_MOVE) {
                ViewParent p = getParent();
                if (p != null) p.requestDisallowInterceptTouchEvent(true);
                updateFromTouchX(e.getX());
                return true;
            } else if (act == MotionEvent.ACTION_UP || act == MotionEvent.ACTION_CANCEL) {
                dragging = false;
                invalidate();
                return true;
            }
            return super.onTouchEvent(e);
        }

        private void updateFromTouchX(float x) {
            float pad = dpf(getContext(), 11);
            float usable = Math.max(1f, getWidth() - pad * 2f);
            float ratio = Math.max(0f, Math.min(1f, (x - pad) / usable));
            int raw = Math.round(min + (max - min) * ratio);
            int snapped = snap(raw);
            if (snapped != this.value) {
                this.value = snapped;
                if (listener != null) listener.onValueChanged(this.value, true);
            }
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            int w = getWidth();
            int h = getHeight();
            float pad = dpf(getContext(), 11);
            float trackH = dpf(getContext(), 6);
            float trackR = trackH * 0.5f;
            float cy = h * 0.5f;
            float left = pad;
            float right = Math.max(left + 1f, w - pad);
            float ratio = (float) (value - min) / (float) Math.max(1, max - min);
            ratio = Math.max(0f, Math.min(1f, ratio));
            float thumbX = left + (right - left) * ratio;

            // Background track
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFF283249);
            trackRect.set(left, cy - trackR, right, cy + trackR);
            canvas.drawRoundRect(trackRect, trackR, trackR, paint);

            // Gradient active track
            if (thumbX > left + 1f) {
                paint.setShader(new LinearGradient(left, 0f, thumbX, 0f,
                        ACCENT_START, ACCENT_CYAN, Shader.TileMode.CLAMP));
                activeRect.set(left, cy - trackR, thumbX, cy + trackR);
                canvas.drawRoundRect(activeRect, trackR, trackR, paint);
                paint.setShader(null);
            }

            // Outer glow
            float thumbR = dpf(getContext(), dragging ? 9.5f : 8.5f);
            paint.setColor(dragging ? 0x454E7BFF : 0x264E7BFF);
            canvas.drawCircle(thumbX, cy, thumbR + dpf(getContext(), 4f), paint);

            // White thumb + center accent core
            paint.setColor(Color.WHITE);
            canvas.drawCircle(thumbX, cy, thumbR, paint);
            paint.setColor(ACCENT);
            canvas.drawCircle(thumbX, cy, thumbR * 0.36f, paint);
        }
    }

    /* ========================================================================
     * 3. NavIconView (Canvas Vector Icons for Left Sidebar & Close Button)
     * ======================================================================== */

    static final class NavIconView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int iconType;
        private int color = TEXT_SEC;

        NavIconView(Context context, int iconType) {
            super(context);
            this.iconType = iconType;
        }

        void setIconColor(int color) {
            if (this.color != color) {
                this.color = color;
                invalidate();
            }
        }

        @Override
        protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            int sz = dp(getContext(), 18);
            setMeasuredDimension(sz, sz);
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float w = getWidth();
            float h = getHeight();
            float sw = Math.max(1.5f, w * 0.11f);
            paint.setColor(color);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            if (iconType == ICON_AUTO) {
                // Play triangle
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw);
                path.reset();
                path.moveTo(w * 0.28f, h * 0.20f);
                path.lineTo(w * 0.80f, h * 0.50f);
                path.lineTo(w * 0.28f, h * 0.80f);
                path.close();
                canvas.drawPath(path, paint);
                // Small sparkle dot
                paint.setStyle(Paint.Style.FILL);
                canvas.drawCircle(w * 0.78f, h * 0.22f, w * 0.09f, paint);
            } else if (iconType == ICON_GUARD) {
                // Shield + checkmark
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw);
                path.reset();
                path.moveTo(w * 0.50f, h * 0.14f);
                path.lineTo(w * 0.82f, h * 0.26f);
                path.lineTo(w * 0.82f, h * 0.52f);
                path.quadTo(w * 0.80f, h * 0.76f, w * 0.50f, h * 0.88f);
                path.quadTo(w * 0.20f, h * 0.76f, w * 0.18f, h * 0.52f);
                path.lineTo(w * 0.18f, h * 0.26f);
                path.close();
                canvas.drawPath(path, paint);

                path.reset();
                path.moveTo(w * 0.36f, h * 0.52f);
                path.lineTo(w * 0.47f, h * 0.63f);
                path.lineTo(w * 0.66f, h * 0.42f);
                canvas.drawPath(path, paint);
            } else if (iconType == ICON_FORCE) {
                // Phi emblem
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw);
                canvas.drawCircle(w * 0.50f, h * 0.50f, w * 0.27f, paint);
                canvas.drawLine(w * 0.50f, h * 0.12f, w * 0.50f, h * 0.88f, paint);
            } else if (iconType == ICON_STATUS) {
                // Pulse wave
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw);
                path.reset();
                path.moveTo(w * 0.12f, h * 0.54f);
                path.lineTo(w * 0.30f, h * 0.54f);
                path.lineTo(w * 0.42f, h * 0.24f);
                path.lineTo(w * 0.58f, h * 0.78f);
                path.lineTo(w * 0.70f, h * 0.44f);
                path.lineTo(w * 0.88f, h * 0.44f);
                canvas.drawPath(path, paint);
            } else if (iconType == ICON_CLOSE) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(sw * 1.05f);
                canvas.drawLine(w * 0.28f, h * 0.28f, w * 0.72f, h * 0.72f, paint);
                canvas.drawLine(w * 0.72f, h * 0.28f, w * 0.28f, h * 0.72f, paint);
            }
        }
    }
}
