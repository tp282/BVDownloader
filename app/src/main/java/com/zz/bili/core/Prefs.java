package com.zz.bili.core;

/**
 * 设置项常量。模块 App 写入 SharedPreferences，B 站进程通过 SettingsProvider 读取。
 */
public final class Prefs {

    public static final String SP_NAME = "settings";

    public static final String KEY_ENABLED = "enabled";           // 总开关
    public static final String KEY_SHOW_BUTTON = "show_button";   // 视频页显示悬浮下载按钮

    public static final String AUTHORITY = "com.zz.bili.settings";
    public static final String PROVIDER_URI = "content://" + AUTHORITY;

    private Prefs() {
    }
}