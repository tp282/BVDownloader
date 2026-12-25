package com.zz.bili;

import android.util.Log;

import com.zz.bili.hook.BiliHooks;

import io.github.libxposed.api.XposedModule;

/**
 * BV下载器 —— 哔哩哔哩视频下载模块（LSPosed Modern API 102）。
 * 入口类，由 META-INF/xposed/java_init.list 指定。
 */
public class ModuleMain extends XposedModule {

    private static final String TAG = "BVDownloader";
    private static final String TARGET_PACKAGE = "tv.danmaku.bili";

    @Override
    public void onPackageReady(PackageReadyParam param) {
        try {
            if (!TARGET_PACKAGE.equals(param.getPackageName())) return;
            log(Log.INFO, TAG, "B站进程已加载，开始安装 Hook（API " + getApiVersion() + "）");
            new BiliHooks(this, param.getClassLoader()).install();
        } catch (Throwable t) {
            log(Log.ERROR, TAG, "初始化失败", t);
        }
    }
}