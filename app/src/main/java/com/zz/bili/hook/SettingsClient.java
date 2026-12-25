package com.zz.bili.hook;

import android.content.Context;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;

import com.zz.bili.core.Prefs;

/**
 * 在 B 站进程中读取模块 App 的设置（通过模块导出的 SettingsProvider）。
 */
public final class SettingsClient {

    public static final class Values {
        public boolean enabled = true;
        public boolean showButton = true;
    }

    private static volatile Values cached;
    private static volatile long cachedAt;

    private SettingsClient() {
    }

    public static Values get(Context ctx) {
        long now = SystemClock.elapsedRealtime();
        Values v = cached;
        if (v != null && now - cachedAt < 1200L) {
            return v;
        }
        v = load(ctx);
        cached = v;
        cachedAt = now;
        return v;
    }

    private static Values load(Context ctx) {
        Values v = new Values();
        try {
            Bundle b = ctx.getContentResolver().call(Uri.parse(Prefs.PROVIDER_URI), "getAll", null, null);
            if (b != null) {
                v.enabled = b.getBoolean(Prefs.KEY_ENABLED, true);
                v.showButton = b.getBoolean(Prefs.KEY_SHOW_BUTTON, true);
            }
        } catch (Throwable ignored) {
            // Provider 不可用时使用默认值（全部开启）
        }
        return v;
    }
}