package com.zz.bili.hook;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;

import com.zz.bili.core.BvUtils;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 追踪「当前正在看的视频」的 BV 号。
 *
 * 关键原则：状态必须跟当前页面绑定，切换视频后绝不能把上一个视频的 BV 当成当前视频。
 *
 * 来源与优先级：
 * 1) PlayerMoss 播放请求 / 响应里的 bvid、aid（aid 通过离线算法换算成 BV）；
 * 2) 当前页面 onNewIntent / onResume 的 intent：BV、aid、bilibili://video/av123 深链；
 * 3) 点击时扫描当前 Activity / Fragment 的数据字段（优先 bvid 字段与 getBvid() 方法）。
 *
 * 进入新的视频页时先清空旧状态；从浏览器返回同一页面时保留本页最新状态，不会被旧 intent 覆盖。
 */
public final class BvTracker {

    private static final Object LOCK = new Object();

    private static final int SOURCE_NONE = 0;
    private static final int SOURCE_INTENT = 1;
    private static final int SOURCE_PLAYBACK = 2;
    private static final int SOURCE_SCAN = 3;

    private static WeakReference<Activity> sCurrentActivity;
    private static String sBvid;
    private static long sAid;
    private static long sResumeAt;
    private static long sUpdatedAt;
    private static int sSource = SOURCE_NONE;

    /** 每个 Activity 实例最近一次确认的视频（用于从其它页面返回该页时恢复）。 */
    private static final WeakHashMap<Activity, VideoRef> sByActivity = new WeakHashMap<>();

    private static final Pattern DIGITS = Pattern.compile("^\\d{1,15}$");
    private static final Pattern AV_TEXT = Pattern.compile("^(?:av|AV)(\\d{1,15})$");
    private static final Pattern AID_IN_TEXT = Pattern.compile("(?:\"aid\"|\"avid\"|aid|avid)\\s*[:=]\\s*(\\d{1,15})");

    private BvTracker() {
    }

    private static final class VideoRef {
        final String bvid;
        final long aid;
        final int source;

        VideoRef(String bvid, long aid, int source) {
            this.bvid = bvid;
            this.aid = aid;
            this.source = source;
        }
    }

    private static final class ScanResult {
        final String bvid;
        final long aid;
        final boolean strong;

        ScanResult(String bvid, long aid, boolean strong) {
            this.bvid = bvid;
            this.aid = aid;
            this.strong = strong;
        }
    }

    private static Activity currentActivity() {
        WeakReference<Activity> ref = sCurrentActivity;
        return ref == null ? null : ref.get();
    }

    /** 把任意文本 / BV / aid 归一化成完整的一对（bvid 一定有，aid 尽量有）。 */
    private static VideoRef makeRef(String bvText, long aid, int source) {
        String bv = bvText == null ? null : BvUtils.findBv(bvText);
        if (bv == null && aid > 0) bv = BvUtils.avToBv(aid);
        if (bv == null) return null;
        if (aid <= 0) aid = BvUtils.avFromBv(bv);
        return new VideoRef(bv, aid, source);
    }

    public static String getBvid() {
        synchronized (LOCK) {
            return sBvid;
        }
    }

    public static long getAid() {
        synchronized (LOCK) {
            return sAid;
        }
    }

    /** 外部确认了一个 BV 号（例如由 aid 查接口得到）时调用。 */
    public static void setBvid(String text) {
        String bv = BvUtils.findBv(text);
        if (bv == null) return;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            VideoRef ref = makeRef(bv, 0, SOURCE_INTENT);
            if (ref == null) return;
            Activity a = currentActivity();
            applyRefLocked(ref, now);
            if (a != null) saveLocked(a, ref);
        }
    }

    private static void applyRefLocked(VideoRef ref, long now) {
        sBvid = ref.bvid;
        sAid = ref.aid;
        sSource = ref.source;
        sUpdatedAt = now;
    }

    private static void saveLocked(Activity activity, VideoRef ref) {
        if (activity == null || ref == null) return;
        try {
            sByActivity.put(activity, ref);
        } catch (Throwable ignored) {
        }
    }

    /** 进入视频详情页 onResume 时调用。 */
    public static void onActivityResumed(Activity activity) {
        if (activity == null) return;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            Activity cur = currentActivity();
            boolean same = cur == activity;
            sCurrentActivity = new WeakReference<>(activity);
            sResumeAt = now;

            if (same) {
                // 同一页面重新回到前台（例如从浏览器返回、切后台再回来）：
                // 保留本页最新的状态，绝不用 Activity 里旧的 intent 覆盖已经切换后的视频。
                if (sBvid == null) {
                    VideoRef saved = sByActivity.get(activity);
                    if (saved != null && saved.bvid != null) {
                        applyRefLocked(saved, now);
                    } else {
                        applyIntentLocked(activity.getIntent(), activity, now);
                    }
                }
                return;
            }

            // 换到了另一个页面 / 另一个 Activity 实例：先恢复该实例自己的记录
            VideoRef saved = sByActivity.get(activity);
            if (saved != null && saved.bvid != null) {
                applyRefLocked(saved, now);
                return;
            }

            // 新页面：必须先清空上一个页面的状态，避免把 A 视频当成当前视频
            sBvid = null;
            sAid = 0;
            sSource = SOURCE_NONE;
            sUpdatedAt = now;
            applyIntentLocked(activity.getIntent(), activity, now);
        }
    }

    /** 非视频页（首页、搜索、登录等）回到前台时调用：清掉当前页面状态，避免旧 BV 串到新视频。 */
    public static void onOtherActivityResumed(Activity activity) {
        if (activity == null) return;
        synchronized (LOCK) {
            Activity cur = currentActivity();
            if (cur == activity) return;
            sCurrentActivity = null;
            sBvid = null;
            sAid = 0;
            sSource = SOURCE_NONE;
            sResumeAt = 0;
            sUpdatedAt = 0;
        }
    }

    /** 详情页 onNewIntent 时调用：同一个 Activity 被复用来播放另一个视频。 */
    public static void onNewIntent(Activity activity, Intent intent) {
        if (activity == null || intent == null) return;
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            sCurrentActivity = new WeakReference<>(activity);
            sResumeAt = now;
            // 新 intent 代表新视频：先彻底丢弃旧视频状态
            sBvid = null;
            sAid = 0;
            sSource = SOURCE_NONE;
            sUpdatedAt = now;
            VideoRef ref = extractRef(intent, SOURCE_INTENT);
            if (ref != null) {
                applyRefLocked(ref, now);
                saveLocked(activity, ref);
            } else {
                // 解析不到也绝不回退到旧视频
                try {
                    sByActivity.remove(activity);
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void applyIntentLocked(Intent intent, Activity activity, long now) {
        VideoRef ref = extractRef(intent, SOURCE_INTENT);
        if (ref != null) {
            applyRefLocked(ref, now);
            saveLocked(activity, ref);
        } else {
            sBvid = null;
            sAid = 0;
            sSource = SOURCE_NONE;
            sUpdatedAt = now;
        }
    }

    /** PlayerMoss 的播放请求对象，读取其中的 bvid / aid。 */
    public static void onPlayerRequest(Object request) {
        if (request == null) return;
        try {
            Object vod = callNoArg(request, "getVod");
            String bv = callString(request, "getBvid");
            long aid = callLong(request, "getAid");
            if (vod != null) {
                if (bv == null || BvUtils.findBv(bv) == null) bv = callString(vod, "getBvid");
                if (aid <= 0) aid = callLong(vod, "getAid");
            }
            VideoRef ref = makeRef(bv, aid, SOURCE_PLAYBACK);
            if (ref != null) onPlaybackIdentity(ref);
        } catch (Throwable ignored) {
        }
    }

    /** PlayerMoss 的播放响应（PlayViewUniteReply / PlayArc）：部分版本请求里没有 bvid，只在响应里带。 */
    public static void onPlayerResponse(Object response) {
        if (response == null) return;
        try {
            Object arc = callNoArg(response, "getPlayArc");
            if (arc == null) arc = response;
            String bv = callString(arc, "getBvid");
            long aid = callLong(arc, "getAid");
            if (bv == null || BvUtils.findBv(bv) == null) {
                if (aid <= 0) return;
            }
            VideoRef ref = makeRef(bv, aid, SOURCE_PLAYBACK);
            if (ref != null) onPlaybackIdentity(ref);
        } catch (Throwable ignored) {
        }
    }

    private static void onPlaybackIdentity(VideoRef ref) {
        long now = System.currentTimeMillis();
        synchronized (LOCK) {
            Activity a = currentActivity();
            // 当前不在任何已识别的详情页时忽略播放事件（例如首页自动预览、预加载）
            if (a == null) return;
            applyRefLocked(ref, now);
            saveLocked(a, ref);
        }
    }

    /**
     * 解析当前页面对应的 BV 号。不会再回退到其它页面的旧 BV：
     * 解析不到就返回 null（由上层提示手动输入），宁可让用户长按输入也不下错视频。
     */
    public static String resolve(Activity activity) {
        if (activity == null) return null;
        Activity cur;
        synchronized (LOCK) {
            cur = currentActivity();
        }
        if (cur != activity) {
            // 兜底：没收到 onResume 时按当前页重新同步
            onActivityResumed(activity);
        }

        long now = System.currentTimeMillis();
        String stateBv;
        long stateAid;
        int stateSource;
        synchronized (LOCK) {
            stateBv = sBvid;
            stateAid = sAid;
            stateSource = sSource;
        }

        // 播放请求给的是最可信的当前视频，直接采用
        if (stateBv != null && stateSource == SOURCE_PLAYBACK) {
            return stateBv;
        }

        // 对 intent / 旧数据来源，点击时重新扫描当前 Activity 数据，捕获页面内切换视频
        ScanResult scan = scanActivity(activity);
        if (scan != null && scan.bvid != null) {
            if (stateBv == null || (scan.strong && !scan.bvid.equals(stateBv))) {
                synchronized (LOCK) {
                    VideoRef ref = makeRef(scan.bvid, scan.aid, SOURCE_SCAN);
                    if (ref != null) {
                        applyRefLocked(ref, now);
                        saveLocked(activity, ref);
                        return ref.bvid;
                    }
                }
            }
        }

        if (stateBv != null) return stateBv;

        if (stateAid > 0) {
            String bv = BvUtils.avToBv(stateAid);
            if (bv != null) {
                synchronized (LOCK) {
                    VideoRef ref = makeRef(bv, stateAid, SOURCE_INTENT);
                    if (ref != null) {
                        applyRefLocked(ref, now);
                        saveLocked(activity, ref);
                        return ref.bvid;
                    }
                }
            }
        }

        // 最后再看一次当前 intent（防止 onNewIntent 钩子未命中但 getIntent 已更新）
        VideoRef fromIntent = extractRef(activity.getIntent(), SOURCE_INTENT);
        if (fromIntent != null) {
            synchronized (LOCK) {
                applyRefLocked(fromIntent, now);
                saveLocked(activity, fromIntent);
            }
            return fromIntent.bvid;
        }
        return null;
    }

    // ------------------------------------------------------------------ intent 解析

    /** 从 Intent 中提取 BV 号（兼容旧调用）。 */
    public static String extractFromIntent(Intent intent) {
        VideoRef ref = extractRef(intent, SOURCE_INTENT);
        return ref == null ? null : ref.bvid;
    }

    private static VideoRef extractRef(Intent intent, int source) {
        if (intent == null) return null;
        String bv = null;
        long aid = 0;

        try {
            Uri data = intent.getData();
            if (data != null) {
                String raw = data.toString();
                bv = BvUtils.findBv(raw);
                String qBv = data.getQueryParameter("bvid");
                if (bv == null && qBv != null) bv = BvUtils.findBv(qBv);
                aid = firstPositive(
                        parseAid(data.getQueryParameter("aid")),
                        parseAid(data.getQueryParameter("avid")),
                        parseAid(data.getQueryParameter("av")));
                List<String> segs = data.getPathSegments();
                if (segs != null) {
                    for (String seg : segs) {
                        if (seg == null) continue;
                        if (bv == null) {
                            String segBv = BvUtils.findBv(seg);
                            if (segBv != null) bv = segBv;
                        }
                        if (aid <= 0) aid = parseAid(seg);
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            Bundle extras = intent.getExtras();
            if (extras != null) {
                BundleInfo info = scanBundle(extras, 0);
                if (bv == null) bv = info.bvid;
                if (aid <= 0) aid = info.aid;
            }
        } catch (Throwable ignored) {
        }

        return makeRef(bv, aid, source);
    }

    private static final class BundleInfo {
        String bvid;
        long aid;
    }

    private static BundleInfo scanBundle(Bundle bundle, int depth) {
        BundleInfo out = new BundleInfo();
        if (bundle == null || depth > 3) return out;
        for (String key : bundle.keySet()) {
            try {
                Object val = bundle.get(key);
                if (val == null) continue;
                String kl = key == null ? "" : key.toLowerCase();
                boolean aidKey = isAidKey(kl);
                boolean bvKey = kl.contains("bvid") || kl.equals("bv") || kl.equals("mbv") || kl.endsWith("_bv");

                if (val instanceof String || val instanceof CharSequence) {
                    String s = val.toString();
                    if (out.bvid == null) out.bvid = BvUtils.findBv(s);
                    if (aidKey && out.aid <= 0) out.aid = parseAid(s);
                    if (out.aid <= 0) {
                        Matcher m = AID_IN_TEXT.matcher(s);
                        if (m.find()) out.aid = parseAid(m.group(1));
                    }
                    // 键名就是 bvid 时即使不是标准格式也交给后面统一清洗
                    if (out.bvid == null && bvKey && BvUtils.findBv(s) != null) {
                        out.bvid = BvUtils.findBv(s);
                    }
                } else if (val instanceof Number) {
                    if (aidKey && out.aid <= 0) out.aid = ((Number) val).longValue();
                } else if (val instanceof Uri) {
                    String s = val.toString();
                    if (out.bvid == null) out.bvid = BvUtils.findBv(s);
                    if (aidKey && out.aid <= 0) out.aid = parseAid(s);
                } else if (val instanceof Bundle) {
                    BundleInfo sub = scanBundle((Bundle) val, depth + 1);
                    if (out.bvid == null) out.bvid = sub.bvid;
                    if (out.aid <= 0) out.aid = sub.aid;
                } else if (val instanceof String[]) {
                    for (String s : (String[]) val) {
                        if (s == null) continue;
                        if (out.bvid == null) out.bvid = BvUtils.findBv(s);
                        if (aidKey && out.aid <= 0) out.aid = parseAid(s);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    private static boolean isAidKey(String kl) {
        if (kl == null) return false;
        return kl.equals("aid") || kl.equals("avid") || kl.equals("av")
                || kl.equals("aid_str") || kl.equals("avid_str")
                || kl.contains("aid") || kl.contains("avid");
    }

    private static long firstPositive(long... values) {
        for (long v : values) {
            if (v > 0) return v;
        }
        return 0;
    }

    private static long parseAid(Object value) {
        if (value == null) return 0;
        if (value instanceof Number) {
            long v = ((Number) value).longValue();
            return v > 0 ? v : 0;
        }
        String s = value.toString().trim();
        if (s.isEmpty()) return 0;
        Matcher av = AV_TEXT.matcher(s);
        if (av.matches()) return parseLong(av.group(1));
        if (DIGITS.matcher(s).matches()) return parseLong(s);
        return 0;
    }

    private static long parseLong(String s) {
        try {
            long v = Long.parseLong(s);
            return v > 0 ? v : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ Activity / Fragment 字段扫描

    private static final class ScanAcc {
        String strongBv;
        long strongAid;
        String weakBv;
        long weakAid;

        void addBv(String text, boolean strong) {
            String bv = BvUtils.findBv(text);
            if (bv == null) return;
            if (strong) {
                if (strongBv == null) strongBv = bv;
            } else if (weakBv == null) {
                weakBv = bv;
            }
        }

        void addAid(long aid, boolean strong) {
            if (aid <= 0) return;
            if (strong) {
                if (strongAid <= 0) strongAid = aid;
            } else if (weakAid <= 0) {
                weakAid = aid;
            }
        }

        ScanResult toResult() {
            String bv = strongBv != null ? strongBv : weakBv;
            long aid = strongAid > 0 ? strongAid : weakAid;
            if (bv != null) {
                return new ScanResult(bv, aid, strongBv != null);
            }
            if (aid > 0) {
                String fromAid = BvUtils.avToBv(aid);
                if (fromAid != null) return new ScanResult(fromAid, aid, true);
            }
            return null;
        }
    }

    private static ScanResult scanActivity(Activity activity) {
        if (activity == null) return null;
        ScanAcc acc = new ScanAcc();
        IdentityHashMap<Object, Boolean> visited = new IdentityHashMap<>();
        try {
            scanFields(activity, 0, acc, visited);
        } catch (Throwable ignored) {
        }
        try {
            scanFragmentManager(callNoArg(activity, "getSupportFragmentManager"), acc, visited);
        } catch (Throwable ignored) {
        }
        try {
            scanFragmentManager(callNoArg(activity, "getFragmentManager"), acc, visited);
        } catch (Throwable ignored) {
        }
        return acc.toResult();
    }

    private static void scanFragmentManager(Object fm, ScanAcc acc, IdentityHashMap<Object, Boolean> visited) {
        if (fm == null) return;
        try {
            Object list = callNoArg(fm, "getFragments");
            if (list instanceof List) {
                for (Object f : (List<?>) list) {
                    if (f == null) continue;
                    scanFields(f, 0, acc, visited);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void scanFields(Object obj, int depth, ScanAcc acc, IdentityHashMap<Object, Boolean> visited) {
        if (obj == null || depth > 2) return;
        if (visited.containsKey(obj)) return;
        visited.put(obj, Boolean.TRUE);

        // 先看对象自身有没有 getBvid() / getAid()
        try {
            String gb = callString(obj, "getBvid");
            if (gb != null) acc.addBv(gb, true);
            long ga = callLong(obj, "getAid");
            if (ga > 0) acc.addAid(ga, true);
        } catch (Throwable ignored) {
        }

        Class<?> c = obj.getClass();
        int levels = 0;
        while (c != null && c != Object.class && levels < 8) {
            String cn = c.getName();
            if (cn.startsWith("android.") || cn.startsWith("androidx.") || cn.startsWith("java.")) break;
            Field[] fields;
            try {
                fields = c.getDeclaredFields();
            } catch (Throwable t) {
                break;
            }
            for (Field f : fields) {
                try {
                    if (java.lang.reflect.Modifier.isStatic(f.getModifiers())) continue;
                    String n = f.getName().toLowerCase();
                    Class<?> ft = f.getType();
                    if (ft == String.class) {
                        f.setAccessible(true);
                        Object v = f.get(obj);
                        if (v instanceof String) {
                            boolean strong = n.contains("bvid") || n.equals("bv") || n.equals("mbv") || n.endsWith("_bv");
                            acc.addBv((String) v, strong);
                        }
                    } else if (ft == long.class || ft == Long.class || ft == int.class || ft == Integer.class) {
                        if (n.contains("aid") || n.contains("avid") || n.equals("av")) {
                            f.setAccessible(true);
                            Object v = f.get(obj);
                            if (v instanceof Number) acc.addAid(((Number) v).longValue(), true);
                        }
                    } else if (depth < 2) {
                        String ftn = ft.getName();
                        if (ft.isPrimitive() || ftn.startsWith("android.") || ftn.startsWith("androidx.")
                                || ftn.startsWith("java.")) {
                            continue;
                        }
                        boolean relevant = n.contains("bvid") || n.contains("aid") || n.contains("avid")
                                || n.contains("video") || n.contains("detail") || n.contains("play")
                                || n.contains("page") || n.contains("viewmodel") || n.equals("vm")
                                || n.contains("model") || n.contains("data") || n.contains("info")
                                || n.contains("source") || n.contains("arc") || n.contains("bean")
                                || n.contains("current") || n.contains("select") || n.contains("item");
                        if (!relevant) continue;
                        f.setAccessible(true);
                        Object v = f.get(obj);
                        if (v != null) scanFields(v, depth + 1, acc, visited);
                    }
                } catch (Throwable ignored) {
                }
            }
            c = c.getSuperclass();
            levels++;
        }
    }

    // ------------------------------------------------------------------ 反射小工具

    private static Object callNoArg(Object target, String methodName) {
        if (target == null) return null;
        try {
            Method m = findMethod(target.getClass(), methodName, 0);
            if (m == null) return null;
            m.setAccessible(true);
            return m.invoke(target);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static String callString(Object target, String methodName) {
        Object v = callNoArg(target, methodName);
        return v instanceof String ? (String) v : null;
    }

    private static long callLong(Object target, String methodName) {
        Object v = callNoArg(target, methodName);
        if (v instanceof Number) return ((Number) v).longValue();
        return 0L;
    }

    private static Method findMethod(Class<?> cls, String name, int paramCount) {
        Class<?> c = cls;
        int levels = 0;
        while (c != null && c != Object.class && levels < 10) {
            try {
                for (Method m : c.getDeclaredMethods()) {
                    if (m.getName().equals(name) && m.getParameterTypes().length == paramCount) {
                        return m;
                    }
                }
            } catch (Throwable ignored) {
            }
            c = c.getSuperclass();
            levels++;
        }
        return null;
    }
}