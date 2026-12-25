package com.zz.bili.hook;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.TextView;

/**
 * 注入到 B 站视频详情页上的悬浮下载按钮（可拖动，点击下载，长按手动输入 BV）。
 */
public class FloatButton extends TextView {

    public interface Listener {
        void onTap();
        void onLongPress();
    }

    public static final int COLOR_NORMAL = Color.WHITE;
    public static final int COLOR_OK = 0xFF4CD964;
    public static final int COLOR_ERROR = 0xFFFF5A5F;

    private final int slop;
    private float downRawX;
    private float downRawY;
    private int downLeft;
    private int downTop;
    private boolean moved;
    private Listener listener;

    public FloatButton(Activity activity) {
        super(activity);
        setText("下载");
        setTextColor(COLOR_NORMAL);
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        setTypeface(Typeface.DEFAULT_BOLD);
        setGravity(Gravity.CENTER);
        setIncludeFontPadding(false);
        setPadding(dp(activity, 14), dp(activity, 9), dp(activity, 14), dp(activity, 9));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(activity, 22));
        bg.setColor(0xE6171720);
        bg.setStroke(Math.max(1, dp(activity, 1)), 0xFFFB7299);
        setBackground(bg);
        setElevation(dp(activity, 6));
        setAlpha(0.94f);
        slop = ViewConfiguration.get(activity).getScaledTouchSlop();
        setOnTouchListener(this::onTouch);
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void setLabel(String text, int color) {
        setTextColor(color);
        setText(text);
    }

    public void reset() {
        setLabel("下载", COLOR_NORMAL);
    }

    private boolean onTouch(View v, MotionEvent ev) {
        ViewParent parent = getParent();
        if (!(parent instanceof ViewGroup)) return false;
        ViewGroup p = (ViewGroup) parent;
        FrameLayout.LayoutParams lp;
        try {
            lp = (FrameLayout.LayoutParams) getLayoutParams();
        } catch (Throwable t) {
            return false;
        }
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                downLeft = lp.leftMargin;
                downTop = lp.topMargin;
                moved = false;
                setAlpha(0.75f);
                return true;
            case MotionEvent.ACTION_MOVE: {
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                    moved = true;
                }
                if (moved) {
                    int maxLeft = Math.max(0, p.getWidth() - getWidth());
                    int maxTop = Math.max(0, p.getHeight() - getHeight());
                    lp.leftMargin = clamp(downLeft + (int) dx, 0, maxLeft);
                    lp.topMargin = clamp(downTop + (int) dy, 0, maxTop);
                    setLayoutParams(lp);
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                setAlpha(0.94f);
                if (moved) {
                    // 拖到左/右边缘吸附
                    int maxLeft = Math.max(0, p.getWidth() - getWidth());
                    lp.leftMargin = (lp.leftMargin + getWidth() / 2 < p.getWidth() / 2) ? 0 : maxLeft;
                    lp.topMargin = clamp(lp.topMargin, 0, Math.max(0, p.getHeight() - getHeight()));
                    setLayoutParams(lp);
                } else {
                    long held = ev.getEventTime() - ev.getDownTime();
                    if (listener != null) {
                        if (held >= 500L) listener.onLongPress();
                        else listener.onTap();
                    }
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL:
                setAlpha(0.94f);
                return true;
            default:
                return false;
        }
    }

    private static int clamp(int v, int min, int max) {
        if (v < min) return min;
        return Math.min(v, max);
    }

    private static int dp(android.content.Context ctx, int value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }
}