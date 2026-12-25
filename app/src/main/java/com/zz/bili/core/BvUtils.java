package com.zz.bili.core;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BV 号与文本处理工具。纯 Java，模块 App 与注入到 B 站进程的代码共用。
 */
public final class BvUtils {

    private static final Pattern BV_PATTERN = Pattern.compile("BV[0-9A-Za-z]{10}");
    private static final Pattern SHORT_LINK_PATTERN = Pattern.compile("https?://b23\\.tv/[0-9A-Za-z]+");
    private static final Pattern ILLEGAL_FILE_CHARS = Pattern.compile("[\\\\/:*?\"<>|\\p{Cntrl}]");

    private BvUtils() {
    }

    /** 从任意文本中提取第一个 BV 号，没有则返回 null。 */
    public static String findBv(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = BV_PATTERN.matcher(text);
        return m.find() ? m.group() : null;
    }

    /**
     * B 站现行 BV 编码算法（与 BiliRoaming / bilibili-API-collect 一致）。
     * 注意：网上流传的旧算法（fZodR9X... 字符表、XOR 177451812）只能对上老视频，
     * 对新视频会算出错误 BV，接口会返回 invalid.，这里必须使用现行算法。
     */
    private static final String BV_TABLE = "FcwAPNKTMug3GV5Lj7EJnHpWsx4tb8haYeviqBz6rkCy12mUSDQX9RdoZf";
    private static final long AV_XOR = 23442827791579L;
    private static final long AID_BIT = 1L << 51;
    private static final long AID_MASK = AID_BIT - 1L;

    /** av 号 → BV 号（离线换算，无需联网）。 */
    public static String avToBv(long aid) {
        if (aid <= 0) return null;
        char[] r = {'B', 'V', '1', '0', '0', '0', '0', '0', '0', '0', '0', '0'};
        long value = (AID_BIT | (aid & AID_MASK)) ^ AV_XOR;
        int idx = 11;
        while (value > 0 && idx >= 0) {
            r[idx--] = BV_TABLE.charAt((int) (value % 58L));
            value /= 58L;
        }
        char tmp = r[3];
        r[3] = r[9];
        r[9] = tmp;
        tmp = r[4];
        r[4] = r[7];
        r[7] = tmp;
        return new String(r);
    }

    /** BV 号 → av 号（先还原交换位，再按 58 进制解码），失败返回 0。 */
    public static long avFromBv(String bv) {
        if (bv == null || !isValidBv(bv)) return 0L;
        char[] r = bv.toCharArray();
        char tmp = r[3];
        r[3] = r[9];
        r[9] = tmp;
        tmp = r[4];
        r[4] = r[7];
        r[7] = tmp;
        long value = 0L;
        for (int i = 3; i < 12; i++) {
            int digit = BV_TABLE.indexOf(r[i]);
            if (digit < 0) return 0L;
            value = value * 58L + digit;
        }
        long aid = (value ^ AV_XOR) & AID_MASK;
        return aid > 0 ? aid : 0L;
    }

    public static boolean isValidBv(String s) {
        return s != null && BV_PATTERN.matcher(s).matches();
    }

    /** 从文本中提取第一个 b23.tv 短链接，没有则返回 null。 */
    public static String findShortLink(String text) {
        if (text == null || text.isEmpty()) return null;
        Matcher m = SHORT_LINK_PATTERN.matcher(text);
        return m.find() ? m.group() : null;
    }

    /**
     * 清理视频标题，使其可以安全地作为文件名。
     */
    public static String sanitizeFileName(String name) {
        if (name == null) return null;
        String s = name.replace('\u00A0', ' ');
        s = ILLEGAL_FILE_CHARS.matcher(s).replaceAll("_");
        s = s.replaceAll("\\s+", " ").trim();
        // 去掉首尾的点与空格（Windows/部分文件系统不友好）
        s = s.replaceAll("^[. ]+|[. ]+$", "");
        if (s.isEmpty()) return null;
        if (s.length() > 60) {
            // 避免截断代理对
            int end = 60;
            if (Character.isHighSurrogate(s.charAt(end - 1))) end--;
            s = s.substring(0, end).trim();
        }
        return s.isEmpty() ? null : s;
    }
}