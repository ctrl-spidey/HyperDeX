package com.spiderman4u.hyperdex.hooks;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.ImageButton;

import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.Constants;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class WindowCaptionHook {

    private static final String TAG = "[HyperDeX-Caption] ";
    private static final int PILL_WIDTH_DP = 124;
    private static final float MINIMIZE_END = 0.40f;
    private static final float MAXIMIZE_END = 2f / 3f;
    private static final int PILL_HEIGHT_DP = 20;

    private static final List<WeakReference<View>> sStatusBarViews = new ArrayList<>();
    private static boolean sStatusBarObserverRegistered = false;

    private static class TaskData {
        final int taskId;
        final String appName;
        final Object dotInstance;
        volatile boolean isFullscreen;

        TaskData(int taskId, String appName, Object dotInstance, boolean isFullscreen) {
            this.taskId = taskId;
            this.appName = appName;
            this.dotInstance = dotInstance;
            this.isFullscreen = isFullscreen;
        }
    }

    private static final Map<View, TaskData> sTaskDataMap = new WeakHashMap<>();
    private static final Map<Object, Object> sHostToDotMap = new WeakHashMap<>();
    private static final Map<Object, TaskData> sDotToTaskDataMap = new WeakHashMap<>();
    private static final Map<Object, Object> sTouchListenerToDotMap = new WeakHashMap<>();
    private static final Map<View, float[]> sTouchTrackMap = new WeakHashMap<>();
    private static final Map<Object, float[]> sLiveSurfaceData = new WeakHashMap<>();
    private static volatile Object sLastActiveDotObj = null;
    private static final Map<Object, Long> sLastCaptionGesture = new WeakHashMap<>();
    private static volatile long sCaptionDownTime;
    private static volatile float sLastTouchRawX = -1f;
    private static volatile float sLastTouchRawY = -1f;

    private static boolean shouldShowWindowsControls(Context context) {
        return context != null
                && ConfigManager.shouldApplyDeXTaskbar(context)
                && ConfigManager.isClassicWindowControlsEnabled(context);
    }

    public static void init(XC_LoadPackage.LoadPackageParam lpparam) {
        hookMulWinSwitchEventHandler(lpparam);
        hookMiuiDecorationDot(lpparam);
        hookMiuiDecorationRootViewHost(lpparam);
        hookMiuiDecorationDotView(lpparam);
        hookMiuiDecorationTouchListener(lpparam);
        hookAppHeaderViewHolder(lpparam);
        hookDesktopHideAnimation(lpparam);
        hookStatusBar(lpparam);
    }

    private static void hookMulWinSwitchEventHandler(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> handlerCls = XposedHelpers.findClassIfExists(
                    "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.MulWinSwitchEventHandler",
                    lpparam.classLoader
            );
            if (handlerCls != null) {
                XposedBridge.hookAllMethods(handlerCls, "onEvent", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.args.length > 0 && param.args[0] instanceof MotionEvent) {
                            MotionEvent ev = (MotionEvent) param.args[0];
                            sCaptionDownTime = ev.getDownTime();
                            sLastTouchRawX = ev.getRawX();
                            sLastTouchRawY = ev.getRawY();
                        }
                    }
                });
                XposedBridge.log(TAG + "MulWinSwitchEventHandler hooked for coordinate tracking");
            }
        } catch (Throwable ignored) {}
    }

    private static void hookMiuiDecorationDot(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> dotCls = XposedHelpers.findClassIfExists(
                    "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDot",
                    lpparam.classLoader
            );
            if (dotCls == null) return;

            XposedBridge.hookAllConstructors(dotCls, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    linkDotAndHost(param.thisObject, param.args);
                }
            });

            XposedBridge.hookAllMethods(dotCls, "relayout", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    linkDotAndHost(param.thisObject, param.args);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    linkDotAndHost(param.thisObject, param.args);
                    enforcePillRelayoutResult(param.thisObject);
                }
            });

            XposedBridge.hookAllMethods(dotCls, "updateRootView", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    enforcePillRelayoutResult(param.thisObject);
                }
            });

            XposedBridge.hookAllMethods(dotCls, "updateViews", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    linkDotAndHost(param.thisObject, null);
                    enforcePillRelayoutResult(param.thisObject);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    applySurfacePositionAndCrop(param.thisObject, null);
                }
            });

            XposedBridge.hookAllMethods(dotCls, "updateTopCaptionSurface", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    applySurfacePositionAndCrop(param.thisObject, param.args);
                }
            });

            XposedBridge.hookAllMethods(dotCls, "isTouchedInCaption", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    if (param.args.length == 0 || !(param.args[0] instanceof MotionEvent)) return;
                    MotionEvent ev = (MotionEvent) param.args[0];
                    sCaptionDownTime = ev.getDownTime();
                    sLastTouchRawX = ev.getRawX();
                    sLastTouchRawY = ev.getRawY();

                    if (Boolean.TRUE.equals(param.getResult())) return;
                    Context context = getDotContext(param.thisObject);
                    if (!shouldShowWindowsControls(context)) return;

                    float[] visRect = computeVisualTaskRect(param.thisObject, context);
                    float visLeft = visRect[0];
                    float visTop = visRect[1];
                    float visW = visRect[2];
                    float centerX = visLeft + visW / 2f;
                    float halfHitW = dp(context, PILL_WIDTH_DP / 2f + 12);
                    float maxHitH = dp(context, PILL_HEIGHT_DP + 16);

                    float x = ev.getX();
                    float y = ev.getY();
                    float rawX = ev.getRawX();
                    float rawY = ev.getRawY();

                    boolean inLocal = Math.abs(x - visW / 2f) <= halfHitW && y >= 0 && y <= maxHitH;
                    boolean inScreen = Math.abs(rawX - centerX) <= halfHitW
                            && rawY >= visTop - dp(context, 8) && rawY <= visTop + maxHitH;

                    if (inLocal || inScreen) {
                        param.setResult(true);
                    }
                }
            });

            // Intercept handleCaptionClicked (called by MulWinSwitchDecorViewModel on top pill tap!)
            XposedBridge.hookAllMethods(dotCls, "handleCaptionClicked", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    Object dotObj = param.thisObject;
                    Context context = getDotContext(dotObj);
                    if (!shouldShowWindowsControls(context)) return;

                    // Clear stale surface data to force fresh MiuiFreeformModeTaskInfo lookup
                    sLiveSurfaceData.remove(dotObj);

                    TaskData data = sDotToTaskDataMap.get(dotObj);
                    int taskId = (data != null) ? data.taskId : -1;
                    float pillW = dp(context, PILL_WIDTH_DP);
                    float[] visRect = computeVisualTaskRect(dotObj, context);
                    float centerX = visRect[0] + visRect[2] / 2f;

                    float pillLeft = centerX - pillW / 2f;
                    float ratio = (sLastTouchRawX >= 0f) ? ((sLastTouchRawX - pillLeft) / pillW) : 0.5f;
                    if (sLastTouchRawX < 0f || ratio < 0f || ratio > 1f) return;

                    XposedBridge.log(TAG + "handleCaptionClicked rawX=" + sLastTouchRawX + " pillLeft=" + pillLeft
                            + " visW=" + visRect[2] + " scale=" + visRect[4] + " ratio=" + ratio + " taskId=" + taskId);

                    if (Long.valueOf(sCaptionDownTime).equals(sLastCaptionGesture.put(dotObj, sCaptionDownTime))) {
                        param.setResult(null);
                        return;
                    }

                    View dotView = null;
                    try {
                        Object host = XposedHelpers.getObjectField(dotObj, "mMiuiDecorationRootViewHost");
                        if (host != null) {
                            dotView = (View) XposedHelpers.callMethod(host, "getRootView");
                        }
                    } catch (Throwable ignored) {}

                    if (ratio < MINIMIZE_END) {
                        performMinimize(context, taskId, dotObj);
                    } else if (ratio < MAXIMIZE_END) {
                        performMaximize(context, taskId, dotObj, dotView);
                    } else {
                        performClose(context, taskId, dotObj);
                    }
                    param.setResult(null); // Suppress Xiaomi 3-dot popup menu
                }
            });

            // Keep scale fixed while dragging/hovering when Windows controls are active
            try {
                Class<?> scaleAnimCls = XposedHelpers.findClassIfExists(
                        "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDotScaleAnim",
                        lpparam.classLoader
                );
                if (scaleAnimCls != null) {
                    XposedBridge.hookAllMethods(scaleAnimCls, "startMenuAnimation", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            try {
                                Object dot = XposedHelpers.getObjectField(param.thisObject, "mDecorationDot");
                                if (dot != null && shouldShowWindowsControls(getDotContext(dot))) {
                                    param.setResult(null);
                                }
                            } catch (Throwable ignored) {}
                        }
                    });
                }
            } catch (Throwable ignored) {}

            XposedBridge.log(TAG + "MiuiDecorationDot hooked for Windows controls");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed hooking MiuiDecorationDot: " + t);
        }
    }

    private static Context getDotContext(Object dotObj) {
        if (dotObj == null) return null;
        try {
            return (Context) XposedHelpers.getObjectField(dotObj, "mContext");
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Rect getTaskBounds(Object dotObj) {
        if (dotObj == null) return null;
        Rect bounds = null;
        try {
            bounds = (Rect) XposedHelpers.getObjectField(dotObj, "mTaskBounds");
        } catch (Throwable ignored) {}
        if (bounds == null || bounds.width() <= 0) {
            try {
                Object taskInfo = XposedHelpers.getObjectField(dotObj, "mRunningTaskInfo");
                if (taskInfo != null) {
                    Object cfg = XposedHelpers.getObjectField(taskInfo, "configuration");
                    if (cfg != null) {
                        Object winCfg = XposedHelpers.getObjectField(cfg, "windowConfiguration");
                        if (winCfg != null) {
                            bounds = (Rect) XposedHelpers.callMethod(winCfg, "getBounds");
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return bounds;
    }

    private static int getTaskWidth(Object dotObj, Context context) {
        Rect bounds = getTaskBounds(dotObj);
        if (bounds != null && bounds.width() > 0) {
            return bounds.width();
        }
        return getDisplayBounds(context).width();
    }

    private static boolean isTaskFullscreen(Object dotObj) {
        if (dotObj == null) return false;
        try {
            Object taskInfo = XposedHelpers.getObjectField(dotObj, "mRunningTaskInfo");
            if (taskInfo != null) {
                try {
                    int mode = (int) XposedHelpers.callMethod(taskInfo, "getWindowingMode");
                    if (mode > 0) return mode == 1;
                } catch (Throwable ignored) {}
                Object cfg = XposedHelpers.getObjectField(taskInfo, "configuration");
                if (cfg != null) {
                    Object winCfg = XposedHelpers.getObjectField(cfg, "windowConfiguration");
                    if (winCfg != null) {
                        int mode = (int) XposedHelpers.callMethod(winCfg, "getWindowingMode");
                        if (mode > 0) return mode == 1;
                    }
                }
            }
        } catch (Throwable ignored) {}
        try {
            int mode = XposedHelpers.getIntField(dotObj, "mWindowingMode");
            return mode == 1;
        } catch (Throwable ignored) {}
        return false;
    }

    private static void enforcePillRelayoutResult(Object dotObj) {
        Context context = getDotContext(dotObj);
        if (!shouldShowWindowsControls(context)) return;

        int pillW = dp(context, PILL_WIDTH_DP);
        int pillH = dp(context, PILL_HEIGHT_DP);
        int taskW = getTaskWidth(dotObj, context);
        int capX = Math.max(0, (taskW - pillW) / 2);
        int capY = dp(context, 2);

        try {
            Object result = XposedHelpers.getObjectField(dotObj, "mResult");
            if (result != null) {
                XposedHelpers.setFloatField(result, "mCaptionWidth", (float) pillW);
                XposedHelpers.setFloatField(result, "mCaptionHeight", (float) pillH);
                XposedHelpers.setIntField(result, "mCaptionX", capX);
                XposedHelpers.setIntField(result, "mCaptionY", capY);
            }
        } catch (Throwable ignored) {}

        try {
            WindowManager.LayoutParams lp = (WindowManager.LayoutParams) XposedHelpers.getObjectField(dotObj, "mDecorationLayoutParams");
            if (lp != null) {
                lp.width = pillW;
                lp.height = pillH;
            }
        } catch (Throwable ignored) {}
    }

    private static void applySurfacePositionAndCrop(Object dotObj, Object[] args) {
        Context context = getDotContext(dotObj);
        if (!shouldShowWindowsControls(context)) return;

        Object surface = null;
        try {
            surface = XposedHelpers.getObjectField(dotObj, "mCaptionContainerSurface");
        } catch (Throwable ignored) {}
        if (surface == null) return;

        Object t = null;
        Rect surfaceBounds = null;
        float scale = 1.0f;
        if (args != null) {
            for (Object arg : args) {
                if (arg == null) continue;
                if (arg.getClass().getName().contains("Transaction")) t = arg;
                else if (arg instanceof Rect) surfaceBounds = (Rect) arg;
            }
            if (args.length >= 3 && args[2] instanceof Float) {
                float s = (Float) args[2];
                if (s > 0.1f && s <= 2.0f) scale = s;
            }
        }
        if (t == null) return;

        int pillW = dp(context, PILL_WIDTH_DP);
        int pillH = dp(context, PILL_HEIGHT_DP);

        if (surfaceBounds != null && surfaceBounds.width() > 0) {
            sLiveSurfaceData.put(dotObj, new float[]{
                    (float) surfaceBounds.left,
                    (float) surfaceBounds.top,
                    (float) surfaceBounds.right,
                    (float) surfaceBounds.bottom,
                    scale
            });
        }

        // Only enforce pill surface crop & visibility; let Xiaomi updateTopCaptionSurface keep exact centered position during drags
        try {
            XposedHelpers.callMethod(t, "setWindowCrop", surface, pillW, pillH);
            XposedHelpers.callMethod(t, "show", surface);
        } catch (Throwable ignored) {}
    }

    /**
     * Computes live visual task rectangle & scale on screen:
     * returns {visLeft, visTop, visW, visH, scale, unscaledW, unscaledH}.
     */
    private static float[] computeVisualTaskRect(Object dotObj, Context context) {
        Rect disp = getDisplayBounds(context);
        if (dotObj == null) {
            return new float[]{0f, 0f, disp.width(), disp.height(), 1.0f, disp.width(), disp.height()};
        }

        TaskData data = sDotToTaskDataMap.get(dotObj);
        int taskId = (data != null) ? data.taskId : -1;
        boolean isFs = isTaskFullscreen(dotObj);

        // 1. Prefer live MiuiFreeformModeTaskInfo from MultiTaskingTaskRepository (exact scaled screen rect even mid-drag!)
        if (!isFs && taskId > 0) {
            try {
                Object repo = XposedHelpers.getObjectField(dotObj, "mMultiTaskingTaskRepository");
                if (repo != null) {
                    Object ffInfo = XposedHelpers.callMethod(repo, "getMiuiFreeformTaskInfo", taskId);
                    if (ffInfo != null) {
                        Rect scaledBounds = (Rect) XposedHelpers.callMethod(ffInfo, "getScaledBounds");
                        Rect rawBounds = (Rect) XposedHelpers.callMethod(ffInfo, "getBounds");
                        float ffScale = 1.0f;
                        try {
                            ffScale = (float) XposedHelpers.callMethod(ffInfo, "getFreeformScale");
                        } catch (Throwable ignored) {}
                        if (scaledBounds != null && scaledBounds.width() > 10 && scaledBounds.height() > 10) {
                            float uw = (rawBounds != null && rawBounds.width() > 10)
                                    ? rawBounds.width()
                                    : (ffScale > 0.1f ? scaledBounds.width() / ffScale : scaledBounds.width());
                            float uh = (rawBounds != null && rawBounds.height() > 10)
                                    ? rawBounds.height()
                                    : (ffScale > 0.1f ? scaledBounds.height() / ffScale : scaledBounds.height());
                            return new float[]{
                                    (float) scaledBounds.left,
                                    (float) scaledBounds.top,
                                    (float) scaledBounds.width(),
                                    (float) scaledBounds.height(),
                                    (ffScale > 0.1f && ffScale <= 2.0f) ? ffScale : 1.0f,
                                    uw,
                                    uh
                            };
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        Rect cfgBounds = null;
        try {
            Object taskInfo = XposedHelpers.getObjectField(dotObj, "mRunningTaskInfo");
            if (taskInfo != null) {
                Object cfg = XposedHelpers.getObjectField(taskInfo, "configuration");
                if (cfg != null) {
                    Object winCfg = XposedHelpers.getObjectField(cfg, "windowConfiguration");
                    if (winCfg != null) {
                        cfgBounds = (Rect) XposedHelpers.callMethod(winCfg, "getBounds");
                    }
                }
            }
        } catch (Throwable ignored) {}

        float[] live = sLiveSurfaceData.get(dotObj);
        Rect dotBounds = getTaskBounds(dotObj);

        float scale = 1.0f;
        if (live != null && live[4] > 0.15f && live[4] <= 2.0f) {
            scale = live[4];
        } else {
            try {
                float s = XposedHelpers.getFloatField(dotObj, "mScale");
                if (s > 0.15f && s <= 2.0f) scale = s;
            } catch (Throwable ignored) {}
        }

        if (isFs) scale = 1.0f;

        float left;
        float top;
        float w;
        float h;
        if (live != null && (live[2] - live[0]) > 10f) {
            left = live[0];
            top = live[1];
            w = live[2] - live[0];
            h = live[3] - live[1];
        } else if (dotBounds != null && dotBounds.width() > 0) {
            left = dotBounds.left;
            top = dotBounds.top;
            w = dotBounds.width();
            h = dotBounds.height();
        } else {
            left = 0f;
            top = 0f;
            w = disp.width();
            h = disp.height();
        }

        float unscaledW = (cfgBounds != null && cfgBounds.width() > 0) ? cfgBounds.width() : w;
        float unscaledH = (cfgBounds != null && cfgBounds.height() > 0) ? cfgBounds.height() : h;

        float visW;
        float visH;
        if (!isFs && scale < 0.99f) {
            if (cfgBounds != null && cfgBounds.width() > 0
                    && Math.abs(w - cfgBounds.width()) > 12f
                    && Math.abs(w - cfgBounds.width() * scale) < 28f) {
                visW = w;
                visH = h;
            } else {
                visW = w * scale;
                visH = h * scale;
                unscaledW = w;
                unscaledH = h;
            }
        } else {
            visW = w;
            visH = h;
        }

        return new float[]{left, top, visW, visH, scale, unscaledW, unscaledH};
    }

    private static void linkDotAndHost(Object dotObj, Object[] args) {
        if (dotObj == null) return;
        sLastActiveDotObj = dotObj;

        int taskId = -1;
        String appName = null;

        Object taskInfo = null;
        try {
            taskInfo = XposedHelpers.getObjectField(dotObj, "mRunningTaskInfo");
        } catch (Throwable ignored) {}
        if (taskInfo == null && args != null) {
            for (Object arg : args) {
                if (arg != null && arg.getClass().getName().contains("TaskInfo")) {
                    taskInfo = arg;
                    break;
                }
            }
        }

        if (taskInfo != null) {
            try {
                taskId = XposedHelpers.getIntField(taskInfo, "taskId");
            } catch (Throwable ignored) {}
            try {
                ComponentName topActivity = (ComponentName) XposedHelpers.getObjectField(taskInfo, "topActivity");
                if (topActivity != null) {
                    appName = topActivity.getPackageName();
                }
            } catch (Throwable ignored) {}
        }

        TaskData taskData = new TaskData(taskId, appName, dotObj, isTaskFullscreen(dotObj));
        sDotToTaskDataMap.put(dotObj, taskData);

        if (taskId > 0 && appName != null && !appName.isEmpty()) {
            maybeApplyLaunchPref(dotObj, taskId, appName);
        }

        try {
            Object host = XposedHelpers.getObjectField(dotObj, "mMiuiDecorationRootViewHost");
            if (host != null) {
                sHostToDotMap.put(host, dotObj);
                View dotView = (View) XposedHelpers.callMethod(host, "getRootView");
                if (dotView != null) {
                    sTaskDataMap.put(dotView, taskData);
                    dotView.postInvalidate();
                }
            }
        } catch (Throwable ignored) {}

        try {
            Object touchListener = XposedHelpers.getObjectField(dotObj, "mOnCaptionTouchListener");
            if (touchListener != null) {
                sTouchListenerToDotMap.put(touchListener, dotObj);
            }
        } catch (Throwable ignored) {}
    }

    private static void hookMiuiDecorationRootViewHost(XC_LoadPackage.LoadPackageParam lpparam) {
        String[] hostClasses = new String[] {
                "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDotViewHost",
                "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationRootViewHost"
        };

        for (String className : hostClasses) {
            try {
                Class<?> cls = XposedHelpers.findClassIfExists(className, lpparam.classLoader);
                if (cls == null) continue;

                if (className.endsWith("MiuiDecorationDotViewHost")) {
                    XposedBridge.hookAllMethods(cls, "getSurfaceWidth", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            Context ctx = getHostContext(param.thisObject);
                            if (shouldShowWindowsControls(ctx)) {
                                param.setResult((float) dp(ctx, PILL_WIDTH_DP));
                            }
                        }
                    });

                    XposedBridge.hookAllMethods(cls, "getSurfaceHeight", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            Context ctx = getHostContext(param.thisObject);
                            if (shouldShowWindowsControls(ctx)) {
                                param.setResult((float) dp(ctx, PILL_HEIGHT_DP));
                            }
                        }
                    });
                }

                XposedBridge.hookAllMethods(cls, "createOrRelayoutView", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        enforceHostLayoutParams(param.thisObject, param.args);
                    }
                });

                XposedBridge.hookAllMethods(cls, "relayoutView", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        enforceHostLayoutParams(param.thisObject, param.args);
                    }
                });
            } catch (Throwable ignored) {}
        }
    }

    private static Context getHostContext(Object host) {
        if (host == null) return null;
        try {
            return (Context) XposedHelpers.getObjectField(host, "mContext");
        } catch (Throwable ignored) {}
        Object dotObj = sHostToDotMap.get(host);
        return getDotContext(dotObj != null ? dotObj : sLastActiveDotObj);
    }

    private static void enforceHostLayoutParams(Object host, Object[] args) {
        if (args == null || host == null) return;
        // Only resize top dot caption host, never bottom resize pill!
        if (!host.getClass().getName().contains("MiuiDecorationDotViewHost")) return;
        Context ctx = getHostContext(host);
        if (!shouldShowWindowsControls(ctx)) return;
        for (Object arg : args) {
            if (arg instanceof WindowManager.LayoutParams) {
                WindowManager.LayoutParams lp = (WindowManager.LayoutParams) arg;
                lp.width = dp(ctx, PILL_WIDTH_DP);
                lp.height = dp(ctx, PILL_HEIGHT_DP);
                break;
            }
        }
    }

    private static void hookMiuiDecorationDotView(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> dotViewCls = XposedHelpers.findClassIfExists(
                    "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDotView",
                    lpparam.classLoader
            );
            if (dotViewCls == null) return;

            XposedBridge.hookAllMethods(dotViewCls, "onDraw", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (!(param.thisObject instanceof View) || param.args.length == 0 || !(param.args[0] instanceof Canvas)) {
                        return;
                    }
                    View view = (View) param.thisObject;
                    Context context = view.getContext();
                    if (!shouldShowWindowsControls(context)) {
                        return;
                    }

                    Canvas canvas = (Canvas) param.args[0];
                    int rawW = view.getWidth();
                    int rawH = view.getHeight();
                    if (rawW <= 0 || rawH <= 0) return;

                    boolean isRotated = rawW < rawH;
                    float barLen = isRotated ? rawH : rawW;
                    float barThick = isRotated ? rawW : rawH;

                    TaskData data = sTaskDataMap.get(view);
                    boolean isFs = false;
                    if (data != null && data.dotInstance != null) {
                        isFs = isTaskFullscreen(data.dotInstance);
                        if (!isFs) {
                            Rect b = getTaskBounds(data.dotInstance);
                            if (b != null && b.width() >= getDisplayBounds(context).width() - dp(context, 40)) {
                                isFs = true;
                            }
                        }
                    } else if (data != null) {
                        isFs = data.isFullscreen;
                    }

                    canvas.save();
                    if (isRotated) {
                        canvas.translate(0f, (float) rawH);
                        canvas.rotate(-90f);
                    }

                    float radius = barThick / 2f;
                    RectF pillRect = new RectF(1f, 1f, barLen - 1f, barThick - 1f);

                    // 1. Sleek Acrylic Windows Control Pill
                    Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    bgPaint.setColor(Color.parseColor("#E316181E"));
                    bgPaint.setStyle(Paint.Style.FILL);
                    canvas.drawRoundRect(pillRect, radius, radius, bgPaint);

                    // 2. Subtle hairline border
                    Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    borderPaint.setColor(Color.parseColor("#47FFFFFF"));
                    borderPaint.setStyle(Paint.Style.STROKE);
                    borderPaint.setStrokeWidth(dp(context, 0.8f));
                    canvas.drawRoundRect(pillRect, radius, radius, borderPaint);

                    // 3. Subtle section dividers
                    Paint divPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    divPaint.setColor(Color.parseColor("#24FFFFFF"));
                    divPaint.setStrokeWidth(1f);
                    float divPadY = barThick * 0.28f;
                    canvas.drawLine(barLen * MINIMIZE_END, divPadY, barLen * MINIMIZE_END, barThick - divPadY, divPaint);
                    canvas.drawLine(barLen * MAXIMIZE_END, divPadY, barLen * MAXIMIZE_END, barThick - divPadY, divPaint);

                    float cy = barThick / 2f;
                    Paint iconPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
                    iconPaint.setColor(Color.parseColor("#EAECEF"));
                    iconPaint.setStyle(Paint.Style.STROKE);
                    iconPaint.setStrokeWidth(dp(context, 1.5f));
                    iconPaint.setStrokeCap(Paint.Cap.ROUND);
                    iconPaint.setStrokeJoin(Paint.Join.ROUND);

                    // A. Minimize [ ─ ] (Left)
                    float minCx = barLen * MINIMIZE_END / 2f;
                    float minHalf = dp(context, 4.8f);
                    canvas.drawLine(minCx - minHalf, cy, minCx + minHalf, cy, iconPaint);

                    // B. Maximize / Restore [ ▢ ] (Middle)
                    float maxCx = barLen * (MINIMIZE_END + MAXIMIZE_END) / 2f;
                    float sqHalf = dp(context, 4.0f);
                    if (isFs) {
                        float off = dp(context, 1.5f);
                        canvas.drawRect(maxCx - sqHalf + off, cy - sqHalf - off, maxCx + sqHalf + off, cy + sqHalf - off, iconPaint);
                        canvas.drawRect(maxCx - sqHalf - off, cy - sqHalf + off, maxCx + sqHalf - off, cy + sqHalf + off, iconPaint);
                    } else {
                        canvas.drawRoundRect(new RectF(maxCx - sqHalf, cy - sqHalf, maxCx + sqHalf, cy + sqHalf),
                                dp(context, 1.2f), dp(context, 1.2f), iconPaint);
                    }

                    // C. Close [ ✕ ] (Right Third)
                    float closeCx = (barLen * 5f) / 6f;
                    float xHalf = dp(context, 3.8f);
                    Paint closePaint = new Paint(iconPaint);
                    closePaint.setColor(Color.parseColor("#FF7675"));
                    canvas.drawLine(closeCx - xHalf, cy - xHalf, closeCx + xHalf, cy + xHalf, closePaint);
                    canvas.drawLine(closeCx + xHalf, cy - xHalf, closeCx - xHalf, cy + xHalf, closePaint);

                    canvas.restore();
                    param.setResult(null);
                }
            });

            XposedBridge.hookAllMethods(dotViewCls, "dispatchTouchEvent", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (!(param.thisObject instanceof View) || param.args.length == 0 || !(param.args[0] instanceof MotionEvent)) {
                        return;
                    }
                    View view = (View) param.thisObject;
                    if (!shouldShowWindowsControls(view.getContext())) return;

                    if (handlePillTouch(view, (MotionEvent) param.args[0], sTaskDataMap.get(view))) {
                        param.setResult(true);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static void hookMiuiDecorationTouchListener(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> touchListenerCls = XposedHelpers.findClassIfExists(
                    "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationTouchListener",
                    lpparam.classLoader
            );
            if (touchListenerCls == null) return;

            XposedBridge.hookAllMethods(touchListenerCls, "onTouch", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                    if (param.args.length < 2 || !(param.args[0] instanceof View) || !(param.args[1] instanceof MotionEvent)) {
                        return;
                    }
                    View view = (View) param.args[0];
                    if (!shouldShowWindowsControls(view.getContext())) return;

                    TaskData data = sTaskDataMap.get(view);
                    if (data == null) {
                        Object dotObj = sTouchListenerToDotMap.get(param.thisObject);
                        if (dotObj != null) data = sDotToTaskDataMap.get(dotObj);
                    }

                    if (handlePillTouch(view, (MotionEvent) param.args[1], data)) {
                        param.setResult(true);
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private static boolean handlePillTouch(View view, MotionEvent event, TaskData data) {
        Context context = view.getContext();
        int action = event.getActionMasked();
        float rawX = event.getRawX();
        float rawY = event.getRawY();
        sLastTouchRawX = rawX;
        sLastTouchRawY = rawY;

        if (action == MotionEvent.ACTION_DOWN) {
            sTouchTrackMap.put(view, new float[]{rawX, rawY, 0f});
            return false;
        }

        float[] track = sTouchTrackMap.get(view);
        if (action == MotionEvent.ACTION_MOVE) {
            if (track != null && track[2] == 0f) {
                if (Math.hypot(rawX - track[0], rawY - track[1]) > dp(context, 8)) {
                    track[2] = 1f;
                }
            }
            return false;
        }

        if (action == MotionEvent.ACTION_UP) {
            boolean wasDrag = track != null && track[2] > 0.5f;
            sTouchTrackMap.remove(view);
            if (track == null || wasDrag || data == null) {
                return false;
            }

            int rawW = view.getWidth();
            int rawH = view.getHeight();
            if (rawW <= 0 || rawH <= 0) return false;

            boolean isRotated = rawW < rawH;
            float barLen = isRotated ? rawH : rawW;
            float touchAlong = isRotated ? (rawH - event.getY()) : event.getX();
            float ratio = touchAlong / barLen;

            int taskId = (data != null) ? data.taskId : -1;
            Object dotObj = data.dotInstance;

            if (dotObj == null) return false;
            long downTime = event.getDownTime();
            sCaptionDownTime = downTime;
            if (Long.valueOf(downTime).equals(sLastCaptionGesture.put(dotObj, downTime))) return true;

            // Clear stale surface data to force fresh rect calculation
            if (dotObj != null) sLiveSurfaceData.remove(dotObj);

            XposedBridge.log(TAG + "handlePillTouch UP x=" + touchAlong + "/" + barLen + " ratio=" + ratio + " taskId=" + taskId);

            if (ratio < MINIMIZE_END) {
                performMinimize(context, taskId, dotObj);
            } else if (ratio < MAXIMIZE_END) {
                performMaximize(context, taskId, dotObj, view);
            } else {
                performClose(context, taskId, dotObj);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_CANCEL) {
            sTouchTrackMap.remove(view);
        }
        return false;
    }

    private static final Map<Integer, Rect> sSavedWindowBounds = new java.util.concurrent.ConcurrentHashMap<>();

    private static Rect getDisplayBounds(Context context) {
        if (context != null) {
            try {
                WindowManager wm = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
                if (wm != null) {
                    android.view.WindowMetrics metrics = wm.getCurrentWindowMetrics();
                    if (metrics != null && metrics.getBounds() != null) {
                        return new Rect(metrics.getBounds());
                    }
                }
            } catch (Throwable ignored) {}
            try {
                android.util.DisplayMetrics dm = context.getResources().getDisplayMetrics();
                return new Rect(0, 0, dm.widthPixels, dm.heightPixels);
            } catch (Throwable ignored) {}
        }
        return new Rect(0, 0, 2560, 1600);
    }

    public static void performClose(Context context, int taskId, Object dotInstance) {
        if (taskId > 0) {
            sAppliedLaunchPrefTasks.remove(taskId);
        }
        Object resolvedDot = dotInstance != null ? dotInstance : findDotByTaskId(taskId);
        if (context != null && resolvedDot != null) {
            TaskData td = sDotToTaskDataMap.get(resolvedDot);
            if (td != null && td.appName != null && !isTaskFullscreen(resolvedDot)) {
                saveTaskBoundsIfPreferred(context, td.appName, resolvedDot);
            }
        }
        if (dotInstance != null) {
            try {
                Object clickListener = XposedHelpers.getObjectField(dotInstance, "mOnMiuiCaptionClickListener");
                Object controller = XposedHelpers.getObjectField(dotInstance, "mMiuiDecorationController");
                if (clickListener != null && controller != null) {
                    XposedHelpers.callMethod(clickListener, "handleCloseClicked", controller);
                    return;
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "handleCloseClicked failed: " + t);
            }
        }

        try {
            if (taskId > 0) {
                Class<?> atmCls = Class.forName("android.app.ActivityTaskManager");
                Object atm = atmCls.getMethod("getService").invoke(null);
                atm.getClass().getMethod("removeTask", int.class).invoke(atm, taskId);
                return;
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "removeTask via ATM failed: " + t);
        }
    }

    private static final java.util.Set<Integer> sMinimizingTasks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final java.util.Set<Integer> sAppliedLaunchPrefTasks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private static final Map<Integer, Long> sDesktopHideDeadlines =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final Map<Object, Integer> sDesktopHideStates =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static final Map<Integer, Object> sDesktopHideSurfaces =
            new java.util.concurrent.ConcurrentHashMap<>();

    private static void maskDesktopHideSurface(int taskId) throws Throwable {
        Object surface = sDesktopHideSurfaces.get(taskId);
        if (surface == null || !(boolean) XposedHelpers.callMethod(surface, "isValid")) return;
        Object transaction = Class.forName("android.view.SurfaceControl$Transaction")
                .getDeclaredConstructor().newInstance();
        try {
            XposedHelpers.callMethod(transaction, "hide", surface);
            XposedHelpers.callMethod(transaction, "setAlpha", surface, 0f);
            XposedHelpers.callMethod(transaction, "apply");
        } finally {
            XposedHelpers.callMethod(transaction, "close");
        }
    }

    private static void hookDesktopHideAnimation(XC_LoadPackage.LoadPackageParam lpparam) {
        Class<?> executor = XposedHelpers.findClassIfExists(
                "com.android.wm.shell.multitasking.common.animation.MultiTaskingFolmeAnimExecutor",
                lpparam.classLoader);
        if (executor == null) return;

        XposedBridge.hookAllMethods(executor, "removeFolmeStateAndRunFinishRunnable", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args.length != 1 || sDesktopHideStates.isEmpty()) return;
                sDesktopHideStates.remove(param.args[0]);
            }
        });

        XposedBridge.hookAllMethods(executor, "getFolmeProperties", new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                if (param.args.length != 2 || sDesktopHideDeadlines.isEmpty()) return;
                try {
                    Object state = param.args[0];
                    int taskId = (int) XposedHelpers.callMethod(state, "getTaskId");
                    Object listener = XposedHelpers.callMethod(state, "getAnimationListener");
                    if (listener == null || !listener.getClass().getName().endsWith(".MiuiDesktopModeAnimation$1")) return;
                    Long deadline = sDesktopHideDeadlines.remove(taskId);
                    if (deadline == null || android.os.SystemClock.uptimeMillis() >= deadline) return;

                    // Run Xiaomi's final state and completion callbacks in a single frame.
                    Object config = param.args[1];
                    XposedHelpers.callMethod(config, "setEase", 1, new float[]{1f});
                    XposedHelpers.callMethod(config, "setDelay", 0L);
                    XposedHelpers.callMethod(config, "setMinDuration", 0L);
                    Object ease = XposedHelpers.getObjectField(config, "ease");
                    for (Object property : (java.util.Set<?>) XposedHelpers.callMethod(config, "getSpecialSet")) {
                        Object special = XposedHelpers.callMethod(config, "getSpecialConfig", property);
                        if (special != null) {
                            XposedHelpers.callMethod(special, "setEase", ease);
                            XposedHelpers.callMethod(special, "setDelay", 0L);
                        }
                    }
                    sDesktopHideStates.put(state, taskId);
                    maskDesktopHideSurface(taskId);
                    XposedBridge.log(TAG + "Shortened desktop hide animation for task " + taskId);
                } catch (Throwable t) {
                    XposedBridge.log(TAG + "Desktop hide animation timing unavailable: " + t);
                }
            }
        });
    }

    public static void performMinimize(Context context, int taskId, Object dotInstance) {
        if (context == null) return;
        if (taskId <= 0 && dotInstance != null) {
            try {
                Object info = XposedHelpers.getObjectField(dotInstance, "mRunningTaskInfo");
                taskId = XposedHelpers.getIntField(info, "taskId");
            } catch (Throwable ignored) {}
        }
        if (taskId <= 0) return;

        final int id = taskId;
        final Object caption = dotInstance;
        new Handler(Looper.getMainLooper()).post(() -> {
            Object dot = caption;
            if (dot == null) {
                for (Map.Entry<Object, TaskData> entry : sDotToTaskDataMap.entrySet()) {
                    if (entry.getValue().taskId == id) {
                        dot = entry.getKey();
                        break;
                    }
                }
            }
            if (!sMinimizingTasks.add(id)) return;
            if (dot != null) {
                TaskData td = sDotToTaskDataMap.get(dot);
                if (td != null && td.appName != null && !isTaskFullscreen(dot)) {
                    saveTaskBoundsIfPreferred(context, td.appName, dot);
                }
            }
            try {
                if (dot != null) {
                    Object controller = XposedHelpers.getObjectField(dot, "mMiuiDecorationController");
                    Object surface = XposedHelpers.getObjectField(controller, "mTaskSurface");
                    if (surface != null && (boolean) XposedHelpers.callMethod(surface, "isValid")) {
                        sLiveSurfaceData.remove(dot);
                        playSqueezyMinimizeAndHide(context, id, dot, surface);
                        return;
                    }
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "Minimize animation unavailable for task " + id + ": " + t);
            }
            sMinimizingTasks.remove(id);
            hideMinimizedTask(context, id, dot);
        });
    }

    private static void hideMinimizedTask(Context context, int taskId, Object dot) {
        if (dot != null && isTaskFullscreen(dot)) {
            try {
                Object info = XposedHelpers.getObjectField(dot, "mRunningTaskInfo");
                Object token = XposedHelpers.getObjectField(info, "token");
                Object transaction = Class.forName("android.window.WindowContainerTransaction")
                        .getDeclaredConstructor().newInstance();
                XposedHelpers.callMethod(transaction, "reorder", token, false);
                Object transitions = XposedHelpers.getObjectField(dot, "mTransitions");
                XposedHelpers.callMethod(transitions, "startTransition", 4, transaction, null);
                return;
            } catch (Throwable t) {
                XposedBridge.log(TAG + "Direct minimize unavailable: " + t);
            }
        }
        Intent hideIntent = new Intent(com.spiderman4u.hyperdex.config.Constants.ACTION_HIDE_TASK);
        hideIntent.setPackage(com.spiderman4u.hyperdex.config.Constants.resolveLauncherPackage(context));
        hideIntent.putExtra("task_id", taskId);
        context.sendBroadcast(hideIntent);
    }

    private static void playSqueezyMinimizeAndHide(Context context, int taskId, Object dotObj,
                                                   Object taskSurface) throws Throwable {
        Rect disp = getDisplayBounds(context);
        float[] vis = computeVisualTaskRect(dotObj, context);
        final float startLeft = vis[0];
        final float startTop = vis[1];
        final float visW = vis[2];
        final float visH = vis[3];
        final float startScale = vis[4];
        final float unscaledW = Math.max(100f, vis[5]);
        final float unscaledH = Math.max(100f, vis[6]);
        final float startCx = startLeft + visW / 2f;
        final float startCy = startTop + visH / 2f;

        // Target: taskbar icon area (center-bottom of display)
        final float dockTargetCx = startCx * 0.55f + (disp.width() * 0.5f) * 0.45f;
        final float dockTargetCy = disp.height() - dp(context, 26);

        final Class<?> scTxCls = Class.forName("android.view.SurfaceControl$Transaction");
        final Object fTaskSurf = taskSurface;
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(380);  // Longer for smoother macOS-like feel
        // macOS minimize uses a smooth ease-in-out with slight overshoot
        anim.setInterpolator(new android.view.animation.PathInterpolator(0.4f, 0f, 0.15f, 1f));
        anim.addUpdateListener(a -> {
            float p = (float) a.getAnimatedValue();
            try {
                boolean valid = (boolean) XposedHelpers.callMethod(fTaskSurf, "isValid");
                if (!valid) return;

                // Smooth hermite interpolation for natural deceleration
                float smoothP = p * p * (3f - 2f * p);

                // Scale: uniform shrink from 1.0 → 0.08 (squeezy into dock)
                float targetScale = 0.08f;
                float curScale = startScale * (1f - (1f - targetScale) * smoothP);
                curScale = Math.max(0.04f, curScale);

                // Position: smooth arc from current center to dock center
                // X moves linearly, Y follows a slight parabolic arc for "suction" feel
                float arcT = (float) Math.pow(p, 1.2);  // Slightly accelerating toward dock
                float curCx = startCx + (dockTargetCx - startCx) * smoothP;
                float curCy = startCy + (dockTargetCy - startCy) * arcT;

                // Translate position: surface origin = center minus half-scaled-size
                float curLeft = curCx - (unscaledW * curScale) / 2f;
                float curTop = curCy - (unscaledH * curScale) / 2f;

                // Alpha: fully visible until 60%, then fade out smoothly
                float alpha;
                if (p < 0.60f) {
                    alpha = 1f;
                } else {
                    float fadeP = (p - 0.60f) / 0.40f;
                    alpha = Math.max(0f, 1f - fadeP * fadeP);  // Quadratic fade for smoothness
                }

                Object tx = scTxCls.newInstance();
                XposedHelpers.callMethod(tx, "setMatrix", fTaskSurf, curScale, 0f, 0f, curScale);
                XposedHelpers.callMethod(tx, "setPosition", fTaskSurf, curLeft, curTop);
                XposedHelpers.callMethod(tx, "setAlpha", fTaskSurf, alpha);
                XposedHelpers.callMethod(tx, "apply");
                XposedHelpers.callMethod(tx, "close");
            } catch (Throwable ignored) {}
        });

        anim.addListener(new AnimatorListenerAdapter() {
            private boolean finished = false;

            private void finishMinimize() {
                if (finished) return;
                finished = true;

                Handler handler = new Handler(Looper.getMainLooper());
                long deadline = android.os.SystemClock.uptimeMillis() + 800;
                if (!isTaskFullscreen(dotObj)) {
                    sDesktopHideSurfaces.put(taskId, fTaskSurf);
                    sDesktopHideDeadlines.put(taskId, deadline);
                    handler.postDelayed(() -> sDesktopHideDeadlines.remove(taskId, deadline), 800);
                }
                hideMinimizedTask(context, taskId, dotObj);
                handler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (android.os.SystemClock.uptimeMillis() < deadline) {
                            if (sDesktopHideDeadlines.containsKey(taskId) || sDesktopHideStates.containsValue(taskId)) {
                                handler.postDelayed(this, 16);
                                return;
                            }
                            try {
                                Object listener = XposedHelpers.getObjectField(dotObj, "mOnMiuiCaptionClickListener");
                                Object organizer = XposedHelpers.getObjectField(listener, "mShellTaskOrganizer");
                                Object info = XposedHelpers.callMethod(organizer, "getRunningTaskInfo", taskId);
                                if (info != null && XposedHelpers.getBooleanField(info, "isVisible")) {
                                    handler.postDelayed(this, 16);
                                    return;
                                }
                            } catch (Throwable ignored) {
                                handler.postDelayed(this, 32);
                                return;
                            }
                        }
                        try {
                            if ((boolean) XposedHelpers.callMethod(fTaskSurf, "isValid")) {
                                Object tx = scTxCls.newInstance();
                                XposedHelpers.callMethod(tx, "setMatrix", fTaskSurf, startScale, 0f, 0f, startScale);
                                XposedHelpers.callMethod(tx, "setPosition", fTaskSurf, startLeft, startTop);
                                XposedHelpers.callMethod(tx, "setAlpha", fTaskSurf, 1f);
                                if (sDesktopHideSurfaces.containsKey(taskId)) {
                                    XposedHelpers.callMethod(tx, "show", fTaskSurf);
                                }
                                XposedHelpers.callMethod(tx, "apply");
                                XposedHelpers.callMethod(tx, "close");
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            sDesktopHideSurfaces.remove(taskId);
                            sDesktopHideStates.values().remove(taskId);
                            sMinimizingTasks.remove(taskId);
                        }
                    }
                });
            }

            @Override
            public void onAnimationEnd(Animator animation) {
                finishMinimize();
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                finishMinimize();
            }
        });
        anim.start();
    }

    public static void performMinimizeAll(Context context) {
        try {
            Class<?> atmCls = Class.forName("android.app.ActivityTaskManager");
            Object atm = atmCls.getMethod("getService").invoke(null);
            List<?> tasks = (List<?>) XposedHelpers.callMethod(atm, "getTasks", 20, false, false, 0);
            if (tasks == null) return;
            for (Object task : tasks) {
                try {
                    boolean isVisible = XposedHelpers.getBooleanField(task, "isVisible");
                    int topType = XposedHelpers.getIntField(task, "topActivityType");
                    if (!isVisible || topType > 1) continue;
                    int tid = XposedHelpers.getIntField(task, "taskId");
                    performMinimize(context, tid, null);
                } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
    }

    public static void performMaximize(Context context, int taskId, Object dotInstance, View captionView) {
        if (dotInstance == null) return;
        boolean currentlyFullscreen = isTaskFullscreen(dotInstance);
        if (!currentlyFullscreen && context != null) {
            TaskData td = sDotToTaskDataMap.get(dotInstance);
            if (td != null && td.appName != null) {
                saveTaskBoundsIfPreferred(context, td.appName, dotInstance);
            }
        }
        XposedBridge.log(TAG + "performMaximize taskId=" + taskId + " currentlyFullscreen=" + currentlyFullscreen);

        try {
            Object clickListener = XposedHelpers.getObjectField(dotInstance, "mOnMiuiCaptionClickListener");
            Object controller = XposedHelpers.getObjectField(dotInstance, "mMiuiDecorationController");
            if (clickListener != null && controller != null) {
                if (currentlyFullscreen) {
                    // Use direct AnimStarter first, or construct a MiuiCaptionStateButton so cast succeeds!
                    try {
                        Object animStarter = XposedHelpers.getObjectField(clickListener, "mMulWinSwitchAnimStarter");
                        Object taskOrg = XposedHelpers.getObjectField(clickListener, "mShellTaskOrganizer");
                        Object taskInfo = XposedHelpers.getObjectField(dotInstance, "mRunningTaskInfo");
                        if (animStarter != null && taskOrg != null && taskInfo != null) {
                            XposedHelpers.callMethod(animStarter, "switchFullscreenToFreeform", taskOrg, taskInfo);
                            return;
                        }
                    } catch (Throwable ignored) {}

                    Class<?> stateBtnCls = XposedHelpers.findClassIfExists(
                            "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.handlemenu.MiuiCaptionStateButton",
                            dotInstance.getClass().getClassLoader()
                    );
                    if (stateBtnCls != null && context != null) {
                        Object stateBtn = XposedHelpers.newInstance(stateBtnCls, context);
                        XposedHelpers.callMethod(stateBtn, "setSupported", true);
                        XposedHelpers.callMethod(clickListener, "handleFreeformClicked", stateBtn, controller);
                        return;
                    }
                } else {
                    XposedHelpers.callMethod(clickListener, "handleFullscreenClicked", controller);
                    return;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "handleFullscreenClicked/Freeform failed: " + t);
        }

        try {
            Object taskInfo = XposedHelpers.getObjectField(dotInstance, "mRunningTaskInfo");
            Object taskOrg = XposedHelpers.getObjectField(dotInstance, "mTaskOrganizer");
            if (taskInfo == null || taskOrg == null) return;

            Object token = XposedHelpers.getObjectField(taskInfo, "token");
            Class<?> wctCls = Class.forName("android.window.WindowContainerTransaction");
            Object wct = wctCls.newInstance();

            Rect currentBounds = getTaskBounds(dotInstance);
            Rect displayBounds = getDisplayBounds(context);
            int barHeight = dp(context, ConfigManager.getTaskbarHeight(context));
            Rect desktopMaxBounds = new Rect(0, 0, displayBounds.width(), displayBounds.height() - barHeight);

            boolean isAlreadyMaximized = currentlyFullscreen || (currentBounds != null &&
                    Math.abs(currentBounds.width() - desktopMaxBounds.width()) <= dp(context, 20) &&
                    Math.abs(currentBounds.height() - desktopMaxBounds.height()) <= dp(context, 40));

            if (isAlreadyMaximized) {
                Rect restoreBounds = (taskId > 0) ? sSavedWindowBounds.get(taskId) : null;
                if (restoreBounds == null) {
                    int w = (int) (displayBounds.width() * 0.7f);
                    int h = (int) (displayBounds.height() * 0.7f);
                    int x = (displayBounds.width() - w) / 2;
                    int y = (displayBounds.height() - barHeight - h) / 2;
                    restoreBounds = new Rect(x, y, x + w, y + h);
                }
                XposedHelpers.callMethod(wct, "setBounds", token, restoreBounds);
            } else {
                if (currentBounds != null && currentBounds.width() > 0 && taskId > 0) {
                    sSavedWindowBounds.put(taskId, new Rect(currentBounds));
                }
                XposedHelpers.callMethod(wct, "setBounds", token, desktopMaxBounds);
            }
            XposedHelpers.callMethod(taskOrg, "applyTransaction", wct);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "performMaximize failed: " + t);
        }
    }

    private static void hookStatusBar(XC_LoadPackage.LoadPackageParam lpparam) {
        String[] statusBarClassNames = new String[] {
            "com.android.systemui.statusbar.phone.PhoneStatusBarView",
            "com.android.systemui.statusbar.phone.MiuiPhoneStatusBarView",
            "com.android.systemui.statusbar.window.StatusBarWindowView"
        };

        for (String className : statusBarClassNames) {
            try {
                Class<?> cls = XposedHelpers.findClassIfExists(className, lpparam.classLoader);
                if (cls == null) continue;

                XposedBridge.hookAllMethods(cls, "onAttachedToWindow", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            registerStatusBarView(v);
                            registerStatusBarObserver(v.getContext());
                            updateStatusBarView(v);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onMeasure", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof View) {
                            View v = (View) param.thisObject;
                            if (ConfigManager.shouldApplyDeXTaskbar(v.getContext())) {
                                v.setVisibility(View.GONE);
                                v.setAlpha(0f);
                                XposedHelpers.callMethod(param.thisObject, "setMeasuredDimension", 0, 0);
                                param.setResult(null);
                            } else {
                                v.setVisibility(View.VISIBLE);
                                v.setAlpha(1.0f);
                            }
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "draw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof View && ConfigManager.shouldApplyDeXTaskbar(((View) param.thisObject).getContext())) {
                            param.setResult(null);
                        }
                    }
                });

                XposedBridge.hookAllMethods(cls, "onDraw", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof View && ConfigManager.shouldApplyDeXTaskbar(((View) param.thisObject).getContext())) {
                            param.setResult(null);
                        }
                    }
                });
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> ctrlCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.window.StatusBarWindowControllerImpl", lpparam.classLoader);
            if (ctrlCls != null) {
                XposedBridge.hookAllMethods(ctrlCls, "apply", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        try {
                            View sbView = (View) XposedHelpers.getObjectField(param.thisObject, "mStatusBarView");
                            if (sbView != null && ConfigManager.shouldApplyDeXTaskbar(sbView.getContext())) {
                                sbView.setVisibility(View.GONE);
                                sbView.setAlpha(0f);
                            }
                        } catch (Throwable ignored) {}
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static synchronized void registerStatusBarView(View v) {
        if (v == null) return;
        for (WeakReference<View> ref : sStatusBarViews) {
            if (ref.get() == v) return;
        }
        sStatusBarViews.add(new WeakReference<>(v));
    }

    private static void updateStatusBarView(View v) {
        if (v == null) return;
        boolean shouldHide = ConfigManager.shouldApplyDeXTaskbar(v.getContext());
        v.setVisibility(shouldHide ? View.GONE : View.VISIBLE);
        v.setAlpha(shouldHide ? 0f : 1.0f);
    }

    private static synchronized void updateAllStatusBarViews() {
        Iterator<WeakReference<View>> it = sStatusBarViews.iterator();
        while (it.hasNext()) {
            View v = it.next().get();
            if (v == null) {
                it.remove();
            } else {
                updateStatusBarView(v);
                v.requestLayout();
                v.invalidate();
            }
        }
    }

    private static void registerStatusBarObserver(Context context) {
        if (sStatusBarObserverRegistered || context == null) return;
        try {
            Uri uriDkt = Settings.System.getUriFor("miui_dkt_mode");
            context.getContentResolver().registerContentObserver(uriDkt, true, new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    updateAllStatusBarViews();
                }
            });

            Uri uriGlobal = Settings.Global.getUriFor("hyperdex_mode");
            context.getContentResolver().registerContentObserver(uriGlobal, true, new ContentObserver(new Handler(Looper.getMainLooper())) {
                @Override
                public void onChange(boolean selfChange) {
                    updateAllStatusBarViews();
                }
            });

            sStatusBarObserverRegistered = true;
            XposedBridge.log(TAG + "StatusBar observers registered");
        } catch (Throwable ignored) {}
    }

    private static void hookAppHeaderViewHolder(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> holderCls = XposedHelpers.findClassIfExists(
                    "com.android.wm.shell.windowdecor.viewholder.AppHeaderViewHolder",
                    lpparam.classLoader
            );
            if (holderCls == null) return;

            XposedBridge.hookAllMethods(holderCls, "bindData", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                    Object holder = param.thisObject;
                    View captionView = getField(holder, "captionView", View.class);
                    Context context = captionView != null ? captionView.getContext() : null;
                    boolean show = shouldShowWindowsControls(context);

                    for (String fname : new String[]{"minimizeWindowButton", "maximizeWindowButton", "closeWindowButton"}) {
                        ImageButton btn = getField(holder, fname, ImageButton.class);
                        if (btn != null) {
                            btn.setVisibility(show ? View.VISIBLE : View.GONE);
                            btn.setAlpha(show ? 1.0f : 0f);
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    @SuppressWarnings("unchecked")
    private static <T> T getField(Object obj, String fieldName, Class<T> type) {
        if (obj == null) return null;
        try {
            Field f = obj.getClass().getDeclaredField(fieldName);
            f.setAccessible(true);
            Object v = f.get(obj);
            if (type.isInstance(v)) {
                return (T) v;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object findDotByTaskId(int taskId) {
        if (taskId <= 0) return null;
        for (Map.Entry<Object, TaskData> entry : sDotToTaskDataMap.entrySet()) {
            if (entry.getValue() != null && entry.getValue().taskId == taskId) {
                return entry.getKey();
            }
        }
        return null;
    }

    private static void maybeApplyLaunchPref(Object dotObj, int taskId, String pkg) {
        if (!sAppliedLaunchPrefTasks.add(taskId)) return;
        Context context = getDotContext(dotObj);
        if (context == null || !ConfigManager.shouldApplyDeXTaskbar(context)) return;

        ConfigManager.AppWindowPref pref = ConfigManager.getAppWindowPref(context, pkg);
        if (pref == null || pref.mode == Constants.WINDOW_PREF_DEFAULT) return;

        Handler handler = new Handler(Looper.getMainLooper());
        handler.postDelayed(() -> {
            try {
                TaskData td = sDotToTaskDataMap.get(dotObj);
                if (td == null || td.taskId != taskId) return;
                Context ctx = getDotContext(dotObj);
                if (ctx == null || !ConfigManager.shouldApplyDeXTaskbar(ctx)) return;

                boolean fs = isTaskFullscreen(dotObj);
                if (pref.mode == Constants.WINDOW_PREF_MAXIMIZED) {
                    if (!fs) {
                        performMaximize(ctx, taskId, dotObj, null);
                    }
                } else if (pref.mode == Constants.WINDOW_PREF_FREEFORM) {
                    if (fs) {
                        performMaximize(ctx, taskId, dotObj, null);
                    }
                } else if (pref.mode == Constants.WINDOW_PREF_SAVED_SIZE) {
                    if (pref.hasBounds()) {
                        Rect target = pref.toRect();
                        if (fs) {
                            performMaximize(ctx, taskId, dotObj, null);
                            handler.postDelayed(() -> applyTaskBounds(dotObj, target), 220);
                        } else if (!boundsRoughlyEqual(getTaskBounds(dotObj), target)) {
                            applyTaskBounds(dotObj, target);
                        }
                    } else if (!fs) {
                        saveTaskBoundsIfPreferred(ctx, pkg, dotObj);
                    }
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "maybeApplyLaunchPref failed: " + t);
            }
        }, 120);
    }

    private static boolean boundsRoughlyEqual(Rect a, Rect b) {
        if (a == null || b == null) return false;
        return Math.abs(a.left - b.left) <= 16
                && Math.abs(a.top - b.top) <= 16
                && Math.abs(a.width() - b.width()) <= 16
                && Math.abs(a.height() - b.height()) <= 16;
    }

    private static void applyTaskBounds(Object dotObj, Rect targetBounds) {
        if (dotObj == null || targetBounds == null || targetBounds.width() <= 100 || targetBounds.height() <= 100) {
            return;
        }
        try {
            Object taskInfo = XposedHelpers.getObjectField(dotObj, "mRunningTaskInfo");
            if (taskInfo == null) return;
            Object token = XposedHelpers.getObjectField(taskInfo, "token");
            if (token == null) return;

            Object taskOrg = null;
            try {
                taskOrg = XposedHelpers.getObjectField(dotObj, "mTaskOrganizer");
            } catch (Throwable ignored) {}
            if (taskOrg == null) {
                try {
                    Object clickListener = XposedHelpers.getObjectField(dotObj, "mOnMiuiCaptionClickListener");
                    if (clickListener != null) {
                        taskOrg = XposedHelpers.getObjectField(clickListener, "mShellTaskOrganizer");
                    }
                } catch (Throwable ignored) {}
            }
            if (taskOrg == null) return;

            Class<?> wctCls = Class.forName("android.window.WindowContainerTransaction");
            Object wct = wctCls.newInstance();
            XposedHelpers.callMethod(wct, "setBounds", token, targetBounds);
            XposedHelpers.callMethod(taskOrg, "applyTransaction", wct);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "applyTaskBounds failed: " + t);
        }
    }

    private static void saveTaskBoundsIfPreferred(Context context, String pkg, Object dotObj) {
        if (context == null || pkg == null || dotObj == null) return;
        ConfigManager.AppWindowPref pref = ConfigManager.getAppWindowPref(context, pkg);
        if (pref == null || pref.mode != Constants.WINDOW_PREF_SAVED_SIZE) return;
        Rect bounds = getTaskBounds(dotObj);
        if (bounds != null && bounds.width() > 100 && bounds.height() > 100) {
            ConfigManager.setAppWindowSavedBounds(context, pkg, bounds);
        }
    }

    public static void saveTaskBoundsNow(Context context, int taskId, String pkg) {
        if (context == null) return;
        Object dot = findDotByTaskId(taskId);
        if (dot == null && pkg != null) {
            for (Map.Entry<Object, TaskData> entry : sDotToTaskDataMap.entrySet()) {
                TaskData td = entry.getValue();
                if (td != null && pkg.equals(td.appName)) {
                    dot = entry.getKey();
                    break;
                }
            }
        }
        if (dot == null) return;
        String resolvedPkg = pkg;
        if (resolvedPkg == null) {
            TaskData td = sDotToTaskDataMap.get(dot);
            if (td != null) resolvedPkg = td.appName;
        }
        if (resolvedPkg == null || isTaskFullscreen(dot)) return;
        Rect bounds = getTaskBounds(dot);
        if (bounds != null && bounds.width() > 100 && bounds.height() > 100) {
            ConfigManager.setAppWindowSavedBounds(context, resolvedPkg, bounds);
        }
    }

    private static int dp(Context context, float val) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, val, context.getResources().getDisplayMetrics());
    }
}
