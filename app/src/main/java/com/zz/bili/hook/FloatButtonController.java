package com.zz.bili.hook;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.zz.bili.core.BiliApi;
import com.zz.bili.core.Browser;
import com.zz.bili.core.BvUtils;

/**
 * 悬浮按钮的注入与交互控制（运行在 B 站进程内）。
 * 点击后只做一件事：拼出 http://ckapi.sevenbrothers.cn/bili/api?id=BV号 并交给系统浏览器下载。
 */
public final class FloatButtonController {

    private static final String TAG_BTN = "bvdownloader_float_button";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String ACT_VIDEO_DETAILS = "com.bilibili.video.videodetail.VideoDetailsActivity";
    private static final String ACT_UNITED_DETAILS = "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity";

    private FloatButtonController() {
    }

    /** Activity onResume 之后调用：如果当前是视频详情页且开启功能，注入悬浮按钮。 */
    public static void onActivityResumed(Activity activity) {
        if (activity == null) return;
        try {
            if (!isVideoDetail(activity)) {
                // 切到首页 / 搜索 / 登录等非视频页时清空当前 BV，防止把上一个视频当成当前视频
                BvTracker.onOtherActivityResumed(activity);
                return;
            }
            BvTracker.onActivityResumed(activity);
            SettingsClient.Values s = SettingsClient.get(activity);
            if (!s.enabled || !s.showButton) return;
            attach(activity);
        } catch (Throwable ignored) {
        }
    }

    public static boolean isVideoDetail(Activity activity) {
        try {
            String name = activity.getClass().getName();
            if (ACT_VIDEO_DETAILS.equals(name) || ACT_UNITED_DETAILS.equals(name)) return true;
            // 兼容被改名的版本：类名中包含 VideoDetail 的 Activity
            if (name.contains("VideoDetail")) return true;
            // 其它页面：只要 intent 明确带着 BV 号（如 bilibili://video/BV... 深链）也认为是视频页
            android.content.Intent intent = activity.getIntent();
            if (intent != null) {
                if (BvUtils.findBv(String.valueOf(intent.getData())) != null) return true;
                if (BvUtils.findBv(intent.getStringExtra("bvid")) != null) return true;
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void attach(final Activity activity) {
        ViewGroup decor;
        try {
            decor = (ViewGroup) activity.getWindow().getDecorView();
        } catch (Throwable t) {
            return;
        }
        if (decor == null) return;
        try {
            if (decor.findViewWithTag(TAG_BTN) != null) return;
        } catch (Throwable ignored) {
        }

        final FloatButton btn = new FloatButton(activity);
        btn.setTag(TAG_BTN);
        btn.setListener(new FloatButton.Listener() {
            @Override
            public void onTap() {
                try {
                    handleTap(activity, btn);
                } catch (Throwable t) {
                    toast(activity, "BV下载器：操作出错 " + t.getClass().getSimpleName());
                }
            }

            @Override
            public void onLongPress() {
                try {
                    showManualDialog(activity, btn);
                } catch (Throwable ignored) {
                }
            }
        });

        int screenW = activity.getResources().getDisplayMetrics().widthPixels;
        int screenH = activity.getResources().getDisplayMetrics().heightPixels;
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.START;
        lp.leftMargin = Math.max(0, screenW - dp(activity, 96));
        lp.topMargin = (int) (screenH * 0.58f);
        try {
            decor.addView(btn, lp);
        } catch (Throwable ignored) {
        }
    }

    private static void handleTap(final Activity activity, final FloatButton btn) {
        SettingsClient.Values s = SettingsClient.get(activity);
        if (!s.enabled) {
            toast(activity, "BV下载器已在设置中关闭");
            return;
        }
        String bv = BvTracker.resolve(activity);
        if (bv == null && BvTracker.getAid() > 0) {
            // 只有 av 号时，先换成 BV 号
            final long aid = BvTracker.getAid();
            btn.setLabel("识别中…", FloatButton.COLOR_NORMAL);
            new Thread(() -> {
                final String fromAid = BiliApi.fetchBvidByAid(aid);
                MAIN.post(() -> {
                    if (fromAid != null) {
                        BvTracker.setBvid(fromAid);
                        openInBrowser(activity, btn, fromAid);
                    } else {
                        btn.reset();
                        showManualDialog(activity, btn);
                    }
                });
            }, "bvdownloader-aid").start();
            return;
        }
        if (bv == null) {
            showManualDialog(activity, btn);
            return;
        }
        openInBrowser(activity, btn, bv);
    }

    /** 拼地址并丢给系统浏览器，由浏览器下载。 */
    private static void openInBrowser(final Activity activity, final FloatButton btn, String bv) {
        boolean ok = Browser.open(activity, bv);
        if (ok) {
            btn.setLabel("已跳转 ✓", FloatButton.COLOR_OK);
            // 显示本次取到的 BV 号，方便一眼确认是不是当前正在看的视频
            toast(activity, "BV下载器：已交给浏览器下载 " + bv);
            MAIN.postDelayed(() -> safe(btn::reset), 1800L);
        } else {
            btn.setLabel("失败", FloatButton.COLOR_ERROR);
            toast(activity, "未找到可用的浏览器");
            MAIN.postDelayed(() -> safe(btn::reset), 2200L);
        }
    }

    private static void showManualDialog(final Activity activity, final FloatButton btn) {
        final EditText et = new EditText(activity);
        et.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        et.setTextColor(0xFFFFFFFF);
        et.setHintTextColor(0xFF8A8A96);
        et.setHint("输入 BV 号或视频链接，例如 BV1xx… 或 b23.tv/…");
        et.setMaxLines(4);
        GradientDrawable bg = new GradientDrawable();
        bg.setCornerRadius(dp(activity, 10));
        bg.setColor(0xFF121218);
        bg.setStroke(Math.max(1, dp(activity, 1)), 0xFF2A2A33);
        et.setBackground(bg);
        int pad = dp(activity, 12);
        et.setPadding(pad, pad, pad, pad);
        try {
            ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData clip = cm.getPrimaryClip();
                if (clip != null && clip.getItemCount() > 0) {
                    CharSequence cs = clip.getItemAt(0).coerceToText(activity);
                    if (cs != null) {
                        String text = cs.toString();
                        if (BvUtils.findBv(text) != null || BvUtils.findShortLink(text) != null) {
                            et.setText(text);
                            et.setSelection(et.getText().length());
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        FrameLayout box = new FrameLayout(activity);
        box.setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0);
        box.addView(et, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        try {
            new AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("BV下载器 · 浏览器下载")
                    .setView(box)
                    .setPositiveButton("用浏览器下载", (dialog, which) -> {
                        String text = et.getText() == null ? "" : et.getText().toString();
                        String bv = BvUtils.findBv(text);
                        if (bv != null) {
                            openInBrowser(activity, btn, bv);
                            return;
                        }
                        String shortLink = BvUtils.findShortLink(text);
                        if (shortLink == null) {
                            toast(activity, "未找到 BV 号或视频链接");
                            return;
                        }
                        btn.setLabel("解析中…", FloatButton.COLOR_NORMAL);
                        new Thread(() -> {
                            String resolved = BiliApi.resolveShortLink(shortLink);
                            final String found = BvUtils.findBv(resolved);
                            MAIN.post(() -> {
                                if (found != null) {
                                    openInBrowser(activity, btn, found);
                                } else {
                                    btn.reset();
                                    toast(activity, "短链接解析失败，请直接粘贴 BV 号");
                                }
                            });
                        }, "bvdownloader-short").start();
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } catch (Throwable t) {
            toast(activity, "无法打开输入框");
        }
    }

    private static void toast(Activity activity, String msg) {
        try {
            Toast.makeText(activity.getApplicationContext(), msg, Toast.LENGTH_LONG).show();
        } catch (Throwable ignored) {
        }
    }

    private static void safe(Runnable r) {
        try {
            r.run();
        } catch (Throwable ignored) {
        }
    }

    private static int dp(Context ctx, int value) {
        return (int) (value * ctx.getResources().getDisplayMetrics().density + 0.5f);
    }
}