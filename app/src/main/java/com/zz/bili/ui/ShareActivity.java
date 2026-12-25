package com.zz.bili.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.widget.TextView;

import com.zz.bili.R;
import com.zz.bili.core.BiliApi;
import com.zz.bili.core.Browser;
import com.zz.bili.core.BvUtils;

/**
 * 接收 B 站（或其他 App）分享出来的文本：提取 BV 号后直接用系统浏览器打开解析地址下载。
 * 在 B 站的分享面板里可以直接选择「BV下载器下载」。
 */
public class ShareActivity extends Activity {

    private TextView tvStatus;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_share);
        tvStatus = findViewById(R.id.tvShareStatus);
        handleIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    private void handleIntent(Intent intent) {
        if (intent == null) {
            finishLater("没有收到分享内容", 1500);
            return;
        }
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (TextUtils.isEmpty(text)) text = intent.getStringExtra(Intent.EXTRA_SUBJECT);
        if (TextUtils.isEmpty(text)) {
            finishLater("没有收到分享内容", 1500);
            return;
        }
        String bv = BvUtils.findBv(text);
        if (bv != null) {
            openInBrowser(bv);
            return;
        }
        String shortLink = BvUtils.findShortLink(text);
        if (shortLink == null) {
            finishLater("分享内容中没有找到 BV 号或视频链接", 2400);
            return;
        }
        tvStatus.setText("正在解析短链接…");
        new Thread(() -> {
            String resolved = BiliApi.resolveShortLink(shortLink);
            final String found = BvUtils.findBv(resolved);
            main.post(() -> {
                if (isFinishing()) return;
                if (found != null) openInBrowser(found);
                else finishLater("短链接解析失败，请改用 BV 号", 2400);
            });
        }, "bvdownloader-short").start();
    }

    private void openInBrowser(String bv) {
        boolean ok = Browser.open(this, bv);
        if (ok) {
            tvStatus.setText("已交给浏览器下载");
            main.postDelayed(() -> {
                if (!isFinishing()) finish();
            }, 900L);
        } else {
            finishLater("未找到可用的浏览器", 2000);
        }
    }

    private void finishLater(String message, long delayMs) {
        try {
            tvStatus.setText(message);
        } catch (Throwable ignored) {
        }
        main.postDelayed(() -> {
            if (!isFinishing()) finish();
        }, delayMs);
    }
}