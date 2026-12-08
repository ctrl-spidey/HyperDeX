package com.spiderman4u.hyperdex.hooks;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Bitmap;
import android.hardware.input.InputManager;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.InputEvent;
import android.view.KeyEvent;

import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.Constants;

import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.util.List;
import java.util.function.Consumer;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class SystemUIHook {

    private static final String TAG = "[HyperDeX-SystemUI] ";
    private static Context sContext = null;
    private static ClassLoader sClassLoader = null;
    private static volatile Object sNotificationListener = null;
    private static MediaSessionManager sMediaSessionManager = null;
    private static MediaController sActiveMediaController = null;
    private static String sLastMediaArtKey = "";
    private static int sLastBitmapGenId = -1;
    private static byte[] sCachedMediaArtBytes = null;

    public static final String ACTION_NAV_TRIGGER = Constants.ACTION_NAV_TRIGGER;
    public static final String EXTRA_NAV_ACTION = Constants.EXTRA_NAV_ACTION;

    public static void init(XC_LoadPackage.LoadPackageParam lpparam) {
        sClassLoader = lpparam.classLoader;

        try {
            Class<?> appCls = XposedHelpers.findClassIfExists("com.android.systemui.SystemUIApplication", lpparam.classLoader);
            if (appCls == null) {
                appCls = XposedHelpers.findClassIfExists("android.app.Application", lpparam.classLoader);
            }

            if (appCls != null) {
                XposedBridge.hookAllMethods(appCls, "onCreate", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.thisObject instanceof Context) {
                            sContext = (Context) param.thisObject;
                            registerReceivers(sContext);
                        }
                    }
                });
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed hooking SystemUIApplication: " + t);
        }

        hookNotifications(lpparam);
        hookHeadsUpSuppression(lpparam);
    }

    private static void hookHeadsUpSuppression(XC_LoadPackage.LoadPackageParam lpparam) {
        try {
            Class<?> nispCls = XposedHelpers.findClassIfExists(
                    "com.android.systemui.statusbar.notification.interruption.NotificationInterruptStateProviderImpl",
                    lpparam.classLoader
            );
            if (nispCls != null) {
                for (String method : new String[]{"checkHeadsUp", "canAlertHeadsUpCommon", "shouldHeadsUp"}) {
                    try {
                        XposedBridge.hookAllMethods(nispCls, method, new XC_MethodHook() {
                            @Override
                            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                                if (sContext != null && ConfigManager.shouldApplyDeXTaskbar(sContext) && ConfigManager.isFloatingPopupsEnabled(sContext)) {
                                    param.setResult(false);
                                }
                            }
                        });
                    } catch (Throwable ignored) {}
                }
                XposedBridge.log(TAG + "HeadsUp suppression hooked on NotificationInterruptStateProviderImpl");
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> coordCls = XposedHelpers.findClassIfExists(
                    "com.android.systemui.statusbar.notification.collection.coordinator.HeadsUpCoordinator",
                    lpparam.classLoader
            );
            if (coordCls != null) {
                XposedBridge.hookAllMethods(coordCls, "bindForAsyncHeadsUp", new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                        if (sContext != null && ConfigManager.shouldApplyDeXTaskbar(sContext) && ConfigManager.isFloatingPopupsEnabled(sContext)) {
                            param.setResult(null);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}

        String[] headsUpClasses = new String[] {
            "com.android.systemui.statusbar.notification.headsup.HeadsUpManagerImpl",
            "com.android.systemui.statusbar.policy.HeadsUpManager",
            "com.android.systemui.statusbar.phone.HeadsUpManagerPhone"
        };
        for (String clsName : headsUpClasses) {
            try {
                Class<?> cls = XposedHelpers.findClassIfExists(clsName, lpparam.classLoader);
                if (cls != null) {
                    XposedBridge.hookAllMethods(cls, "shouldHeadsUpBecomePinned", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            if (sContext != null && ConfigManager.shouldApplyDeXTaskbar(sContext) && ConfigManager.isFloatingPopupsEnabled(sContext)) {
                                param.setResult(false);
                            }
                        }
                    });
                    XposedBridge.hookAllMethods(cls, "showNotification", new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                            if (sContext != null && ConfigManager.shouldApplyDeXTaskbar(sContext) && ConfigManager.isFloatingPopupsEnabled(sContext)) {
                                param.setResult(null);
                            }
                        }
                    });
                }
            } catch (Throwable ignored) {}
        }
    }

    private static void registerReceivers(Context context) {
        if (context == null) return;
        try {
            IntentFilter navFilter = new IntentFilter(ACTION_NAV_TRIGGER);
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) return;
                    String action = intent.getStringExtra(EXTRA_NAV_ACTION);
                    if (action == null) return;

                    int taskId = intent.getIntExtra("task_id", -1);
                    String pkg = intent.getStringExtra("pkg");
                    handleNavAction(action, taskId, pkg);
                }
            }, navFilter, Context.RECEIVER_EXPORTED);

            IntentFilter clearFilter = new IntentFilter(Constants.ACTION_CLEAR_NOTIFICATIONS);
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    clearAllNotifications();
                }
            }, clearFilter, Context.RECEIVER_EXPORTED);

            IntentFilter dismissFilter = new IntentFilter(Constants.ACTION_DISMISS_NOTIFICATION);
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) return;
                    String key = intent.getStringExtra("key");
                    dismissSingleNotification(key);
                }
            }, dismissFilter, Context.RECEIVER_EXPORTED);

            IntentFilter mediaCmdFilter = new IntentFilter(Constants.ACTION_MEDIA_COMMAND);
            context.registerReceiver(new BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, Intent intent) {
                    if (intent == null) return;
                    handleMediaCommand(intent);
                }
            }, mediaCmdFilter, Context.RECEIVER_EXPORTED);

            initMediaSessionMonitor(context);

            XposedBridge.log(TAG + "SystemUI Nav, Clear & Media Receivers registered successfully");
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Error registering receivers: " + t);
        }
    }

    public static void handleNavAction(String action) {
        handleNavAction(action, -1, null);
    }

    public static void handleNavAction(String action, int taskId) {
        handleNavAction(action, taskId, null);
    }

    public static void handleNavAction(String action, int taskId, String pkg) {
        switch (action) {
            case "minimize_task":
                WindowCaptionHook.performMinimize(sContext, taskId, null);
                break;
            case "minimize_all":
                WindowCaptionHook.performMinimizeAll(sContext);
                break;
            case "close_task":
                WindowCaptionHook.performClose(sContext, taskId, null);
                break;
            case "save_task_bounds":
                WindowCaptionHook.saveTaskBoundsNow(sContext, taskId, pkg);
                break;
            case "recents":
                toggleRecents();
                break;
            case "back":
                injectKey(KeyEvent.KEYCODE_BACK);
                break;
            case "home":
                triggerHome();
                break;
            case "search":
                injectKey(KeyEvent.KEYCODE_SEARCH);
                break;
            case "notifications":
                toggleNotifications();
                break;
            case "quick_settings":
                toggleQuickSettings();
                break;
            case "screenshot":
                triggerScreenshot();
                break;
            case "power":
                showPowerDialog();
                break;
            case "lock_screen":
                lockScreen();
                break;
            case "toggle_wifi":
                toggleWifi();
                break;
            case "toggle_bluetooth":
                toggleBluetooth();
                break;
            case "toggle_dnd":
                toggleDnd();
                break;
        }
    }

    private static void hookNotifications(XC_LoadPackage.LoadPackageParam lpparam) {
        String[] listenerClasses = new String[] {
            "com.android.systemui.statusbar.notification.MiuiNotificationListener",
            "com.android.systemui.statusbar.NotificationListener"
        };
        for (String clsName : listenerClasses) {
            try {
                Class<?> notifListenerCls = XposedHelpers.findClassIfExists(clsName, lpparam.classLoader);
                if (notifListenerCls != null) {
                    XposedBridge.hookAllMethods(notifListenerCls, "onListenerConnected", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            sNotificationListener = param.thisObject;
                            syncAllActiveNotifications(param.thisObject);
                        }
                    });
                    XposedBridge.hookAllMethods(notifListenerCls, "onNotificationPosted", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            sNotificationListener = param.thisObject;
                            if (param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                                broadcastNewNotification((StatusBarNotification) param.args[0], false);
                            }
                        }
                    });
                    XposedBridge.hookAllMethods(notifListenerCls, "onNotificationRemoved", new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                            sNotificationListener = param.thisObject;
                            if (param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                                broadcastRemovedNotification((StatusBarNotification) param.args[0]);
                            }
                        }
                    });
                    XposedBridge.log(TAG + "Hooked notification listener: " + clsName);
                }
            } catch (Throwable ignored) {}
        }

        // Fallback: NotificationEntryManager
        try {
            Class<?> nemCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.notification.NotificationEntryManager", lpparam.classLoader);
            if (nemCls != null) {
                XposedBridge.hookAllMethods(nemCls, "addNotification", new XC_MethodHook() {
                    @Override
                    protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                        if (param.args.length > 0 && param.args[0] instanceof StatusBarNotification) {
                            broadcastNewNotification((StatusBarNotification) param.args[0], false);
                        }
                    }
                });
            }
        } catch (Throwable ignored) {}
    }

    private static void syncAllActiveNotifications(Object listener) {
        if (listener == null || sContext == null) return;
        try {
            StatusBarNotification[] sbns = (StatusBarNotification[]) XposedHelpers.callMethod(listener, "getActiveNotifications");
            if (sbns != null) {
                for (StatusBarNotification sbn : sbns) {
                    broadcastNewNotification(sbn, true);
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void broadcastNewNotification(StatusBarNotification sbn, boolean syncOnly) {
        if (sbn == null || sContext == null) return;
        try {
            Notification n = sbn.getNotification();
            if (n == null) return;
            // Ignore ongoing background service notifications and group summaries
            if ((n.flags & Notification.FLAG_ONGOING_EVENT) != 0) return;
            if ((n.flags & Notification.FLAG_FOREGROUND_SERVICE) != 0) return;
            if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
            if ("android".equals(sbn.getPackageName()) || "com.android.systemui".equals(sbn.getPackageName())) return;

            Bundle extras = n.extras;
            CharSequence title = extras != null ? extras.getCharSequence(Notification.EXTRA_TITLE) : null;
            CharSequence text = extras != null ? extras.getCharSequence(Notification.EXTRA_TEXT) : null;
            if (title == null && text == null) return;

            Intent intent = new Intent(Constants.ACTION_NEW_NOTIFICATION);
            intent.setPackage(Constants.resolveLauncherPackage(sContext));
            intent.putExtra("pkg", sbn.getPackageName());
            intent.putExtra("title", title != null ? title.toString().trim() : "");
            intent.putExtra("text", text != null ? text.toString().trim() : "");
            intent.putExtra("post_time", sbn.getPostTime());
            intent.putExtra("key", sbn.getKey());
            intent.putExtra("sync_only", syncOnly);
            sContext.sendBroadcast(intent);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "broadcastNewNotification error: " + t);
        }
    }

    private static void broadcastRemovedNotification(StatusBarNotification sbn) {
        if (sbn == null || sContext == null) return;
        try {
            Intent intent = new Intent(Constants.ACTION_REMOVE_NOTIFICATION);
            intent.setPackage(Constants.resolveLauncherPackage(sContext));
            intent.putExtra("key", sbn.getKey());
            intent.putExtra("pkg", sbn.getPackageName());
            sContext.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    private static void dismissSingleNotification(String key) {
        if (key == null || key.isEmpty()) return;
        try {
            if (sNotificationListener != null) {
                XposedHelpers.callMethod(sNotificationListener, "cancelNotification", key);
            }
        } catch (Throwable ignored) {}
    }

    private static void clearAllNotifications() {
        try {
            if (sNotificationListener != null) {
                XposedHelpers.callMethod(sNotificationListener, "cancelAllNotifications");
            }
        } catch (Throwable ignored) {}

        try {
            if (sContext != null) {
                NotificationManager nm = (NotificationManager) sContext.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.cancelAll();
                }
            }
        } catch (Throwable ignored) {}

        try {
            Class<?> depCls = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", sClassLoader);
            if (depCls != null) {
                Class<?> nemCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.notification.NotificationEntryManager", sClassLoader);
                if (nemCls != null) {
                    Object nem = XposedHelpers.callStaticMethod(depCls, "get", nemCls);
                    if (nem != null) {
                        XposedHelpers.callMethod(nem, "removeAllNotificationRows");
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void triggerScreenshot() {
        // 1. Android 14/15 native ScreenshotHelper (ScreenshotRequest.Builder)
        if (sContext != null) {
            try {
                Class<?> shCls = Class.forName("com.android.internal.util.ScreenshotHelper");
                Object helper = shCls.getConstructor(Context.class).newInstance(sContext);
                try {
                    Class<?> reqBuilderCls = Class.forName("com.android.internal.util.ScreenshotRequest$Builder");
                    Object builder = reqBuilderCls.getConstructor(int.class, int.class).newInstance(1, 0);
                    Object request = reqBuilderCls.getMethod("build").invoke(builder);
                    Class<?> reqCls = Class.forName("com.android.internal.util.ScreenshotRequest");
                    Method takeReq = shCls.getMethod("takeScreenshot", reqCls, Handler.class, Consumer.class);
                    takeReq.invoke(helper, request, new Handler(Looper.getMainLooper()), null);
                    return;
                } catch (Throwable ignored) {
                    Method takeScreenshot = shCls.getMethod("takeScreenshot", int.class, Handler.class, Consumer.class);
                    takeScreenshot.invoke(helper, 1, new Handler(Looper.getMainLooper()), null);
                    return;
                }
            } catch (Throwable ignored) {}

            // 2. Native MIUI / HyperOS ScreenShotService (it is a Service, not a BroadcastReceiver!)
            try {
                Intent scIntent = new Intent("com.miui.screenshot.action.SCREENSHOT");
                scIntent.setClassName("com.miui.screenshot", "com.miui.gallery.editor.photo.screen.home.ScreenShotService");
                if (sContext.startService(scIntent) != null) {
                    return;
                }
            } catch (Throwable ignored) {}
        }

        // 3. Hardware key fallback (KEYCODE_SYSRQ)
        injectKey(KeyEvent.KEYCODE_SYSRQ);
    }

    private static void toggleRecents() {
        try {
            Class<?> depCls = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", sClassLoader);
            if (depCls != null) {
                Class<?> cmdQueueCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.CommandQueue", sClassLoader);
                if (cmdQueueCls != null) {
                    Object cmdQueue = XposedHelpers.callStaticMethod(depCls, "get", cmdQueueCls);
                    if (cmdQueue != null) {
                        XposedHelpers.callMethod(cmdQueue, "toggleRecentApps");
                        return;
                    }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "toggleRecents via CommandQueue failed: " + t);
        }
        injectKey(KeyEvent.KEYCODE_APP_SWITCH);
    }

    private static void triggerHome() {
        try {
            if (sContext != null) {
                Intent intent = new Intent(Intent.ACTION_MAIN);
                intent.addCategory(Intent.CATEGORY_HOME);
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                sContext.startActivity(intent);
                return;
            }
        } catch (Throwable ignored) {}
        injectKey(KeyEvent.KEYCODE_HOME);
    }

    private static void toggleNotifications() {
        try {
            Class<?> depCls = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", sClassLoader);
            if (depCls != null) {
                Class<?> cmdQueueCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.CommandQueue", sClassLoader);
                if (cmdQueueCls != null) {
                    Object cmdQueue = XposedHelpers.callStaticMethod(depCls, "get", cmdQueueCls);
                    if (cmdQueue != null) {
                        XposedHelpers.callMethod(cmdQueue, "animateExpandNotificationsPanel");
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
        injectKey(KeyEvent.KEYCODE_NOTIFICATION);
    }

    private static void toggleQuickSettings() {
        try {
            Class<?> depCls = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", sClassLoader);
            if (depCls != null) {
                Class<?> cmdQueueCls = XposedHelpers.findClassIfExists("com.android.systemui.statusbar.CommandQueue", sClassLoader);
                if (cmdQueueCls != null) {
                    Object cmdQueue = XposedHelpers.callStaticMethod(depCls, "get", cmdQueueCls);
                    if (cmdQueue != null) {
                        XposedHelpers.callMethod(cmdQueue, "animateExpandSettingsPanel", (String) null);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
    }

    private static void showPowerDialog() {
        try {
            Class<?> depCls = XposedHelpers.findClassIfExists("com.android.systemui.Dependency", sClassLoader);
            if (depCls != null) {
                Class<?> gadCls = XposedHelpers.findClassIfExists("com.android.systemui.globalactions.GlobalActionsDialogLite", sClassLoader);
                if (gadCls != null) {
                    Object gad = XposedHelpers.callStaticMethod(depCls, "get", gadCls);
                    if (gad != null) {
                        XposedHelpers.callMethod(gad, "showOrHideDialog", false, true, null);
                        return;
                    }
                }
            }
        } catch (Throwable ignored) {}
        injectKey(KeyEvent.KEYCODE_POWER);
    }

    private static void lockScreen() {
        try {
            if (sContext != null) {
                android.os.PowerManager pm = (android.os.PowerManager) sContext.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    pm.getClass().getMethod("goToSleep", long.class).invoke(pm, SystemClock.uptimeMillis());
                    return;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "lockScreen goToSleep failed: " + t);
        }
        injectKey(KeyEvent.KEYCODE_POWER);
    }

    private static void toggleWifi() {
        try {
            if (sContext != null) {
                android.net.wifi.WifiManager wm = (android.net.wifi.WifiManager) sContext.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                if (wm != null) {
                    boolean next = !wm.isWifiEnabled();
                    wm.setWifiEnabled(next);
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "toggleWifi failed: " + t);
        }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private static void toggleBluetooth() {
        try {
            android.bluetooth.BluetoothAdapter bt = android.bluetooth.BluetoothAdapter.getDefaultAdapter();
            if (bt != null) {
                if (bt.isEnabled()) bt.disable();
                else bt.enable();
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "toggleBluetooth failed: " + t);
        }
    }

    private static void toggleDnd() {
        try {
            if (sContext != null) {
                android.app.NotificationManager nm = (android.app.NotificationManager) sContext.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    boolean isDnd = nm.getCurrentInterruptionFilter() != android.app.NotificationManager.INTERRUPTION_FILTER_ALL;
                    nm.setInterruptionFilter(isDnd
                            ? android.app.NotificationManager.INTERRUPTION_FILTER_ALL
                            : android.app.NotificationManager.INTERRUPTION_FILTER_PRIORITY);
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "toggleDnd failed: " + t);
        }
    }

    private static void injectKey(int keyCode) {
        try {
            long now = SystemClock.uptimeMillis();
            KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0);
            KeyEvent up = new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0);

            try {
                Class<?> imgCls = Class.forName("android.hardware.input.InputManagerGlobal");
                Method getInstance = imgCls.getMethod("getInstance");
                Object img = getInstance.invoke(null);
                if (img != null) {
                    Method inject = imgCls.getMethod("injectInputEvent", InputEvent.class, int.class);
                    inject.invoke(img, down, 0);
                    inject.invoke(img, up, 0);
                    return;
                }
            } catch (Throwable ignored) {}

            try {
                Class<?> imCls = Class.forName("android.hardware.input.InputManager");
                Object im = null;
                try {
                    Method getInstance = imCls.getMethod("getInstance");
                    im = getInstance.invoke(null);
                } catch (Throwable ignored) {
                    if (sContext != null) {
                        im = sContext.getSystemService(Context.INPUT_SERVICE);
                    }
                }
                if (im != null) {
                    Method inject = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
                    inject.invoke(im, down, 0);
                    inject.invoke(im, up, 0);
                    return;
                }
            } catch (Throwable ignored) {}

            new Thread(() -> {
                try {
                    android.app.Instrumentation inst = new android.app.Instrumentation();
                    inst.sendKeyDownUpSync(keyCode);
                } catch (Throwable ignored) {}
            }).start();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "injectKey " + keyCode + " failed: " + t);
        }
    }

    private static final MediaController.Callback sMediaCallback = new MediaController.Callback() {
        @Override
        public void onPlaybackStateChanged(PlaybackState state) {
            broadcastMediaState(false);
        }

        @Override
        public void onMetadataChanged(MediaMetadata metadata) {
            broadcastMediaState(true);
        }

        @Override
        public void onSessionDestroyed() {
            refreshActiveMediaSessions();
        }
    };

    private static void initMediaSessionMonitor(Context context) {
        if (context == null) return;
        try {
            sMediaSessionManager = (MediaSessionManager) context.getSystemService(Context.MEDIA_SESSION_SERVICE);
            if (sMediaSessionManager == null) return;
            Handler mainHandler = new Handler(Looper.getMainLooper());
            sMediaSessionManager.addOnActiveSessionsChangedListener(
                    controllers -> updateActiveController(controllers),
                    null,
                    mainHandler
            );
            refreshActiveMediaSessions();
        } catch (Throwable t) {
            XposedBridge.log(TAG + "MediaSessionMonitor init failed: " + t);
        }
    }

    private static void refreshActiveMediaSessions() {
        if (sMediaSessionManager == null) return;
        try {
            updateActiveController(sMediaSessionManager.getActiveSessions(null));
        } catch (Throwable t) {
            XposedBridge.log(TAG + "refreshActiveMediaSessions failed: " + t);
        }
    }

    private static void updateActiveController(List<MediaController> controllers) {
        MediaController chosen = null;
        if (controllers != null) {
            for (MediaController mc : controllers) {
                if (mc == null) continue;
                PlaybackState ps = mc.getPlaybackState();
                int state = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                if (state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING) {
                    chosen = mc;
                    break;
                }
            }
            if (chosen == null) {
                for (MediaController mc : controllers) {
                    if (mc == null) continue;
                    PlaybackState ps = mc.getPlaybackState();
                    int state = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                    if (state == PlaybackState.STATE_PAUSED && !TextUtils.isEmpty(extractTitle(mc.getMetadata()))) {
                        chosen = mc;
                        break;
                    }
                }
            }
        }

        if (sActiveMediaController != chosen) {
            if (sActiveMediaController != null) {
                try {
                    sActiveMediaController.unregisterCallback(sMediaCallback);
                } catch (Throwable ignored) {}
            }
            sActiveMediaController = chosen;
            if (sActiveMediaController != null) {
                try {
                    sActiveMediaController.registerCallback(sMediaCallback, new Handler(Looper.getMainLooper()));
                } catch (Throwable ignored) {}
            } else {
                sLastMediaArtKey = "";
                sLastBitmapGenId = -1;
                sCachedMediaArtBytes = null;
            }
        }
        broadcastMediaState(true);
    }

    private static void handleMediaCommand(Intent intent) {
        String cmd = intent.getStringExtra("cmd");
        if (cmd == null) return;

        if ("request_sync".equals(cmd)) {
            if (sActiveMediaController == null) {
                refreshActiveMediaSessions();
            } else {
                broadcastMediaState(true);
            }
            return;
        }

        if (sActiveMediaController == null) {
            refreshActiveMediaSessions();
        }
        MediaController mc = sActiveMediaController;
        if (mc == null) return;

        try {
            MediaController.TransportControls controls = mc.getTransportControls();
            switch (cmd) {
                case "play_pause": {
                    PlaybackState ps = mc.getPlaybackState();
                    int st = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
                    if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) {
                        controls.pause();
                    } else {
                        controls.play();
                    }
                    break;
                }
                case "next":
                    controls.skipToNext();
                    break;
                case "prev":
                    controls.skipToPrevious();
                    break;
                case "seek": {
                    long pos = intent.getLongExtra("seek_pos", 0L);
                    controls.seekTo(Math.max(0L, pos));
                    break;
                }
            }
        } catch (Throwable t) {
            XposedBridge.log(TAG + "handleMediaCommand failed: " + t);
        }
    }

    private static String extractTitle(MediaMetadata meta) {
        if (meta == null) return "";
        String t = meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE);
        if (TextUtils.isEmpty(t)) t = meta.getString(MediaMetadata.METADATA_KEY_TITLE);
        return t != null ? t.trim() : "";
    }

    private static String extractArtist(MediaMetadata meta) {
        if (meta == null) return "";
        String a = meta.getString(MediaMetadata.METADATA_KEY_ARTIST);
        if (TextUtils.isEmpty(a)) a = meta.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST);
        if (TextUtils.isEmpty(a)) a = meta.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE);
        return a != null ? a.trim() : "";
    }

    private static void broadcastMediaState(boolean forceIncludeArt) {
        if (sContext == null) return;
        try {
            Intent intent = new Intent(Constants.ACTION_MEDIA_STATE);
            intent.setPackage(Constants.resolveLauncherPackage(sContext));

            MediaController mc = sActiveMediaController;
            if (mc == null) {
                intent.putExtra("active", false);
                sContext.sendBroadcast(intent);
                return;
            }

            MediaMetadata meta = mc.getMetadata();
            PlaybackState ps = mc.getPlaybackState();
            String pkg = mc.getPackageName() != null ? mc.getPackageName() : "";
            String title = extractTitle(meta);
            String artist = extractArtist(meta);
            int state = ps != null ? ps.getState() : PlaybackState.STATE_NONE;
            boolean playing = state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING;
            long duration = meta != null ? Math.max(0L, meta.getLong(MediaMetadata.METADATA_KEY_DURATION)) : 0L;
            long position = ps != null ? Math.max(0L, ps.getPosition()) : 0L;
            float speed = ps != null ? ps.getPlaybackSpeed() : 1.0f;
            long updateTime = ps != null ? ps.getLastPositionUpdateTime() : SystemClock.elapsedRealtime();

            if (TextUtils.isEmpty(title) && !playing) {
                intent.putExtra("active", false);
                sContext.sendBroadcast(intent);
                return;
            }

            intent.putExtra("active", true);
            intent.putExtra("pkg", pkg);
            intent.putExtra("title", !TextUtils.isEmpty(title) ? title : "Now Playing");
            intent.putExtra("artist", artist);
            intent.putExtra("playing", playing);
            intent.putExtra("duration", duration);
            intent.putExtra("position", position);
            intent.putExtra("speed", speed);
            intent.putExtra("update_time", updateTime);

            String artKey = pkg + "|" + title + "|" + artist;
            Bitmap bmp = meta != null ? meta.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) : null;
            if (bmp == null && meta != null) {
                bmp = meta.getBitmap(MediaMetadata.METADATA_KEY_ART);
            }
            if (bmp == null && meta != null) {
                bmp = meta.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON);
            }

            boolean trackChanged = !artKey.equals(sLastMediaArtKey);
            int genId = bmp != null ? bmp.getGenerationId() : -1;
            if (bmp == null) {
                if (trackChanged || sCachedMediaArtBytes != null || forceIncludeArt) {
                    sLastMediaArtKey = artKey;
                    sLastBitmapGenId = -1;
                    sCachedMediaArtBytes = null;
                    intent.putExtra("clear_art", true);
                }
            } else if (trackChanged || genId != sLastBitmapGenId || forceIncludeArt) {
                if (trackChanged || genId != sLastBitmapGenId || sCachedMediaArtBytes == null) {
                    sCachedMediaArtBytes = compressThumbnail(bmp);
                    sLastMediaArtKey = artKey;
                    sLastBitmapGenId = genId;
                }
                if (sCachedMediaArtBytes != null) {
                    intent.putExtra("art_bytes", sCachedMediaArtBytes);
                } else {
                    intent.putExtra("clear_art", true);
                }
            }

            sContext.sendBroadcast(intent);
        } catch (Throwable t) {
            XposedBridge.log(TAG + "broadcastMediaState failed: " + t);
        }
    }

    private static byte[] compressThumbnail(Bitmap src) {
        if (src == null || src.isRecycled()) return null;
        try {
            int maxDim = 96;
            int w = src.getWidth();
            int h = src.getHeight();
            if (w <= 0 || h <= 0) return null;
            Bitmap scaled = src;
            if (w > maxDim || h > maxDim) {
                float scale = Math.min((float) maxDim / w, (float) maxDim / h);
                int nw = Math.max(1, Math.round(w * scale));
                int nh = Math.max(1, Math.round(h * scale));
                scaled = Bitmap.createScaledBitmap(src, nw, nh, true);
            }
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos);
            if (scaled != src) {
                scaled.recycle();
            }
            return baos.toByteArray();
        } catch (Throwable t) {
            return null;
        }
    }
}
