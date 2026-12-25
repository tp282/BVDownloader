package com.zz.bili.hook;

import android.app.Activity;
import android.content.Intent;
import android.util.Log;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;

/**
 * 注入到 B 站进程（tv.danmaku.bili）的全部 Hook。
 */
public final class BiliHooks {

    private static final String TAG = "BVDownloader";

    private static final String[] PLAYER_MOSS_CLASSES = {
            "com.bapis.bilibili.app.playerunite.v1.PlayerMoss",
            "com.bilibili.app.playerunite.v1.PlayerMoss",
    };
    private static final String[] PLAYER_REQUEST_METHODS = {"executePlayViewUnite", "playViewUnite"};
    private static final String MOSS_HANDLER_CLASS = "com.bilibili.lib.moss.api.MossResponseHandler";

    private static final String[] DETAIL_ACTIVITY_CLASSES = {
            "com.bilibili.video.videodetail.VideoDetailsActivity",
            "com.bilibili.ship.theseus.detail.UnitedBizDetailsActivity",
    };

    private final XposedModule module;
    private final ClassLoader classLoader;

    public BiliHooks(XposedModule module, ClassLoader classLoader) {
        this.module = module;
        this.classLoader = classLoader;
    }

    public void install() {
        hookDetailActivityLifecycle();
        hookActivityLifecycle();
        hookPlayerMoss();
    }

    /**
     * 直接 Hook B 站视频详情 Activity 自身（或其父类）声明的 onResume / onNewIntent。
     * 属于应用内类，不依赖对系统 Framework 方法的 Hook，是最稳的一条注入与换视频感知路径。
     * 注意：很多页面会重写 onNewIntent 而不调用 super，所以必须直接 Hook 声明的方法。
     */
    private void hookDetailActivityLifecycle() {
        for (String className : DETAIL_ACTIVITY_CLASSES) {
            Class<?> cls;
            try {
                cls = Class.forName(className, false, classLoader);
            } catch (Throwable t) {
                continue;
            }
            hookDetailOnResume(cls, className);
            hookDetailOnNewIntent(cls, className);
        }
    }

    private void hookDetailOnResume(Class<?> cls, String className) {
        Method onResume = findDeclaredInHierarchy(cls, "onResume");
        if (onResume == null) {
            module.log(Log.WARN, TAG, "no declared onResume in hierarchy of " + className);
            return;
        }
        try {
            module.hook(onResume).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        FloatButtonController.onActivityResumed((Activity) self);
                    }
                } catch (Throwable t) {
                    module.log(Log.ERROR, TAG, "detail onResume handler error", t);
                }
                return result;
            });
            module.log(Log.INFO, TAG, "hooked " + onResume.getDeclaringClass().getName() + ".onResume");
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook detail onResume " + className + " failed: " + t);
        }
    }

    private void hookDetailOnNewIntent(Class<?> cls, String className) {
        Method onNewIntent = findDeclaredInHierarchy(cls, "onNewIntent", Intent.class);
        if (onNewIntent == null) return;
        try {
            module.hook(onNewIntent).intercept(chain -> {
                try {
                    Object self = chain.getThisObject();
                    Object arg = chain.getArg(0);
                    if (self instanceof Activity && arg instanceof Intent) {
                        Activity act = (Activity) self;
                        Intent in = (Intent) arg;
                        try {
                            act.setIntent(in);
                        } catch (Throwable ignored) {
                        }
                        BvTracker.onNewIntent(act, in);
                    }
                } catch (Throwable t) {
                    module.log(Log.ERROR, TAG, "detail onNewIntent handler error", t);
                }
                return chain.proceed();
            });
            module.log(Log.INFO, TAG, "hooked " + onNewIntent.getDeclaringClass().getName() + ".onNewIntent");
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook detail onNewIntent " + className + " failed: " + t);
        }
    }

    private static Method findDeclaredInHierarchy(Class<?> cls, String name, Class<?>... params) {
        Class<?> cur = cls;
        int levels = 0;
        while (cur != null && cur != Activity.class && cur != Object.class && levels < 8) {
            try {
                return cur.getDeclaredMethod(name, params);
            } catch (NoSuchMethodException e) {
                cur = cur.getSuperclass();
                levels++;
            } catch (Throwable t) {
                return null;
            }
        }
        return null;
    }

    /**
     * 通过 Activity 生命周期感知「进入了视频详情页 / 切到了别的视频」，并读取 intent 中的 BV 号或 aid。
     */
    private void hookActivityLifecycle() {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            module.hook(onResume).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        FloatButtonController.onActivityResumed((Activity) self);
                    }
                } catch (Throwable t) {
                    module.log(Log.ERROR, TAG, "onResume handler error", t);
                }
                return result;
            });
            module.log(Log.INFO, TAG, "hooked Activity.onResume");
        } catch (Throwable t) {
            module.log(Log.ERROR, TAG, "hook Activity.onResume failed", t);
        }

        try {
            Method onNewIntent = Activity.class.getDeclaredMethod("onNewIntent", Intent.class);
            module.hook(onNewIntent).intercept(chain -> {
                try {
                    Object self = chain.getThisObject();
                    Object arg = chain.getArg(0);
                    if (self instanceof Activity && arg instanceof Intent) {
                        Activity act = (Activity) self;
                        Intent in = (Intent) arg;
                        try {
                            act.setIntent(in);
                        } catch (Throwable ignored) {
                        }
                        BvTracker.onNewIntent(act, in);
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
            });
            module.log(Log.INFO, TAG, "hooked Activity.onNewIntent");
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "hook Activity.onNewIntent failed: " + t);
        }

        // 备用：Instrumentation.callActivityOnResume 同样是每次进入页面必经的入口。
        // 与 Activity.onResume 的 Hook 同时生效也没关系，注入逻辑本身是幂等的。
        try {
            Class<?> inst = Class.forName("android.app.Instrumentation");
            for (Method m : inst.getDeclaredMethods()) {
                if (!"callActivityOnResume".equals(m.getName())) continue;
                Class<?>[] pts = m.getParameterTypes();
                if (pts.length < 1 || pts[0] != Activity.class) continue;
                try {
                    module.hook(m).intercept(chain -> {
                        try {
                            Object arg = chain.getArg(0);
                            if (arg instanceof Activity) {
                                FloatButtonController.onActivityResumed((Activity) arg);
                            }
                        } catch (Throwable ignored) {
                        }
                        return chain.proceed();
                    });
                    module.log(Log.INFO, TAG, "hooked Instrumentation." + m.getName());
                } catch (Throwable t) {
                    module.log(Log.WARN, TAG, "hook Instrumentation failed: " + t);
                }
            }
        } catch (Throwable t) {
            module.log(Log.WARN, TAG, "Instrumentation backup hook failed: " + t);
        }
    }

    /**
     * Hook PlayerMoss 的播放请求与响应：请求 / 响应里带着当前视频真实的 bvid / aid。
     * 这样无论普通详情页、番剧页、同一 Activity 内切视频还是 Story 竖屏模式，都能拿到正在播放的 BV 号。
     */
    private void hookPlayerMoss() {
        boolean any = false;
        for (String className : PLAYER_MOSS_CLASSES) {
            Class<?> cls;
            try {
                cls = Class.forName(className, false, classLoader);
            } catch (Throwable t) {
                continue;
            }
            Method[] methods;
            try {
                methods = cls.getDeclaredMethods();
            } catch (Throwable t) {
                continue;
            }
            for (Method m : methods) {
                if (!isPlayerRequestMethod(m.getName())) continue;
                try {
                    module.hook(m).intercept(chain -> handlePlayerCall(chain));
                    any = true;
                    module.log(Log.INFO, TAG, "hooked " + className + "." + m.getName()
                            + " (" + m.getParameterTypes().length + " args)");
                } catch (Throwable t) {
                    module.log(Log.WARN, TAG, "hook " + className + "." + m.getName() + " failed: " + t);
                }
            }
        }
        if (!any) {
            module.log(Log.WARN, TAG, "PlayerMoss not hooked; fallback to intent/field scanning only");
        }
    }

    private Object handlePlayerCall(XposedInterface.Chain chain) throws Throwable {
        try {
            List<Object> args = chain.getArgs();
            if (args != null && !args.isEmpty()) {
                BvTracker.onPlayerRequest(args.get(0));
            }
        } catch (Throwable ignored) {
        }

        Object result;
        Object[] wrapped = wrapResponseHandlerArgs(chain);
        if (wrapped != null) {
            result = chain.proceedWith(chain.getThisObject(), wrapped);
        } else {
            result = chain.proceed();
        }

        try {
            if (result != null) BvTracker.onPlayerResponse(result);
        } catch (Throwable ignored) {
        }
        return result;
    }

    /**
     * playViewUnite(req, handler)：用动态代理包一层 MossResponseHandler，
     * 从 onNext(reply) 的 getPlayArc() 里读取 bvid / aid（部分版本请求里不带 bvid）。
     */
    private Object[] wrapResponseHandlerArgs(XposedInterface.Chain chain) {
        try {
            List<Object> args = chain.getArgs();
            if (args == null || args.size() < 2) return null;
            Object original = args.get(1);
            if (original == null) return null;
            Class<?> handlerCls = Class.forName(MOSS_HANDLER_CLASS, false, classLoader);
            if (handlerCls == null || !handlerCls.isInterface() || !handlerCls.isInstance(original)) {
                return null;
            }
            Object proxy = Proxy.newProxyInstance(classLoader, new Class<?>[]{handlerCls},
                    (p, method, mArgs) -> {
                        try {
                            if ("onNext".equals(method.getName()) && mArgs != null && mArgs.length > 0) {
                                BvTracker.onPlayerResponse(mArgs[0]);
                            }
                        } catch (Throwable ignored) {
                        }
                        try {
                            method.setAccessible(true);
                            return method.invoke(original, mArgs);
                        } catch (InvocationTargetException e) {
                            throw e.getCause();
                        }
                    });
            Object[] copy = args.toArray();
            copy[1] = proxy;
            return copy;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean isPlayerRequestMethod(String name) {
        for (String n : PLAYER_REQUEST_METHODS) {
            if (n.equals(name)) return true;
        }
        return false;
    }
}