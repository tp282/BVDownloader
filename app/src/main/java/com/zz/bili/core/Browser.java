package com.zz.bili.core;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

/**
 * 不自己下载：拼出解析地址后直接交给系统浏览器，
 * 由浏览器完成 302 跳转与文件下载。
 *
 * 地址 = http://ckapi.sevenbrothers.cn/bili/api?id= + 当前视频 BV 号
 */
public final class Browser {

    public static final String API_PREFIX = "http://ckapi.sevenbrothers.cn/bili/api?id=";

    private Browser() {
    }

    public static String buildUrl(String bv) {
        return API_PREFIX + bv;
    }

    /** 用系统浏览器打开解析地址。返回是否成功发起跳转。 */
    public static boolean open(Context context, String bv) {
        if (context == null || !BvUtils.isValidBv(bv)) return false;
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(buildUrl(bv)));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }
}