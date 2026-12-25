package com.zz.bili.core;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * B 站公开接口与解析接口相关的网络辅助方法。
 */
public final class BiliApi {

    public static final String UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Mobile Safari/537.36";
    public static final String REFERER = "https://www.bilibili.com";

    private BiliApi() {
    }

    /** 用 av 号换取 BV 号，失败返回 null。优先本地离线换算，不依赖网络。 */
    public static String fetchBvidByAid(long aid) {
        String local = BvUtils.avToBv(aid);
        if (local != null) return local;
        try {
            String json = getText("https://api.bilibili.com/x/web-interface/view?aid=" + aid, 4000, 6000);
            if (json == null) return null;
            JSONObject root = new JSONObject(json);
            if (root.optInt("code", -1) != 0) return null;
            JSONObject data = root.optJSONObject("data");
            if (data == null) return null;
            String bv = BvUtils.findBv(data.optString("bvid", ""));
            return bv;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 跟随 b23.tv 短链接的 302 跳转，返回最终地址（通常包含 BV 号），失败返回 null。 */
    public static String resolveShortLink(String shortUrl) {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(shortUrl);
            for (int i = 0; i < 4; i++) {
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(6000);
                conn.setReadTimeout(6000);
                conn.setRequestProperty("User-Agent", UA);
                int code = conn.getResponseCode();
                if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                    String loc = conn.getHeaderField("Location");
                    conn.disconnect();
                    conn = null;
                    if (loc == null) return null;
                    url = new URL(url, loc);
                    continue;
                }
                if (code == 200) {
                    // 有些情况下 b23.tv 返回的是带跳转脚本的 HTML，直接在正文里找 BV 号
                    try (InputStream in = conn.getInputStream()) {
                        String body = readText(in, 128 * 1024);
                        return url.toString() + "\n" + body;
                    } catch (Throwable ignored) {
                        return url.toString();
                    }
                }
                return url.toString();
            }
            return url.toString();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static String getText(String urlStr, int connectTimeout, int readTimeout) throws Exception {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(urlStr);
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(connectTimeout);
            conn.setReadTimeout(readTimeout);
            conn.setRequestProperty("User-Agent", UA);
            conn.setRequestProperty("Referer", REFERER);
            conn.setRequestProperty("Accept", "application/json,text/plain,*/*");
            int code = conn.getResponseCode();
            if (code != 200) return null;
            try (InputStream in = conn.getInputStream()) {
                return readText(in, 128 * 1024);
            }
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static String readText(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
            if (bos.size() > maxBytes) break;
        }
        return bos.toString("UTF-8");
    }
}