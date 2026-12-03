package com.spiderman4u.hyperdex.config;

import android.app.ActivityOptions;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;

import org.json.JSONObject;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import de.robv.android.xposed.XposedBridge;

public class ConfigManager {

    private static final String SETTING_DEX_MODE = "hyperdex_mode";
    private static final String SETTING_START_MENU = "hyperdex_start_menu";
    private static final String SETTING_SHOW_NAV_BUTTONS = "hyperdex_show_nav_buttons";
    private static final String SETTING_SHOW_SEARCH_BUTTON = "hyperdex_show_search_button";
    private static final String SETTING_FLOATING_POPUPS = "hyperdex_floating_popups";
    private static final String SETTING_WINDOW_CONTROLS = "hyperdex_window_controls";
    private static final String SETTING_MEDIA_WIDGET = "hyperdex_media_widget";
    private static final String SETTING_TASKBAR_HEIGHT = "hyperdex_taskbar_height";
    private static final String SETTING_ICON_SIZE = "hyperdex_icon_size";
    private static final String SETTING_ICON_SPACING = "hyperdex_icon_spacing";
    private static final String SETTING_TASKBAR_OPACITY = "hyperdex_taskbar_opacity";
    private static final String SETTING_TASKBAR_BOTTOM_OFFSET = "hyperdex_taskbar_bottom_offset";
    private static final String SETTING_PINNED_PACKAGES = "hyperdex_pinned_packages";
    private static final String SETTING_THEME_MODE = "hyperdex_theme_mode";
    private static final String SETTING_ACCENT_COLOR = "hyperdex_accent_color";
    private static final String SETTING_SURFACE_COLOR = "hyperdex_surface_color";
    private static final String SETTING_TASKBAR_RADIUS = "hyperdex_taskbar_radius";
    private static final String SETTING_APP_WINDOW_PREFS = "hyperdex_app_window_prefs";

    public static final class AppWindowPref {
        public final int mode;
        public final int left;
        public final int top;
        public final int right;
        public final int bottom;

        public AppWindowPref(int mode, int left, int top, int right, int bottom) {
            this.mode = mode;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
        }

        public boolean hasBounds() {
            return right > left + 100 && bottom > top + 100;
        }

        public Rect toRect() {
            return new Rect(left, top, right, bottom);
        }
    }

    private static final ConcurrentHashMap<String, AppWindowPref> sWindowPrefCache = new ConcurrentHashMap<>();
    private static volatile boolean sWindowPrefLoaded = false;
    private static volatile boolean sWindowPrefObserverRegistered = false;
    private static final ExecutorService sPrefWriteExecutor = Executors.newSingleThreadExecutor();

    public static boolean isDeXModeEnabled(Context context) {
        return getGlobalBoolean(context, SETTING_DEX_MODE, true);
    }

    public static boolean isStartMenuEnabled(Context context) {
        return getGlobalBoolean(context, SETTING_START_MENU, true);
    }

    public static boolean isClassicWindowControlsEnabled(Context context) {
        return getGlobalBoolean(context, SETTING_WINDOW_CONTROLS, true);
    }

    public static boolean isShowNavButtons(Context context) {
        return getGlobalBoolean(context, SETTING_SHOW_NAV_BUTTONS, true);
    }

    public static boolean isShowSearchButton(Context context) {
        return getGlobalBoolean(context, SETTING_SHOW_SEARCH_BUTTON, true);
    }

    public static boolean isFloatingPopupsEnabled(Context context) {
        return getGlobalBoolean(context, SETTING_FLOATING_POPUPS, true);
    }

    public static boolean isMediaWidgetEnabled(Context context) {
        return getGlobalBoolean(context, SETTING_MEDIA_WIDGET, true);
    }

    public static int getTaskbarHeight(Context context) {
        return getGlobalInt(context, SETTING_TASKBAR_HEIGHT, Constants.DEFAULT_TASKBAR_HEIGHT);
    }

    public static int getIconSize(Context context) {
        return getGlobalInt(context, SETTING_ICON_SIZE, Constants.DEFAULT_ICON_SIZE);
    }

    public static int getIconSpacing(Context context) {
        return getGlobalInt(context, SETTING_ICON_SPACING, Constants.DEFAULT_ICON_SPACING);
    }

    public static int getTaskbarOpacity(Context context) {
        return getGlobalInt(context, SETTING_TASKBAR_OPACITY, Constants.DEFAULT_TASKBAR_OPACITY);
    }

    public static int getTaskbarBottomOffset(Context context) {
        return getGlobalInt(context, SETTING_TASKBAR_BOTTOM_OFFSET, Constants.DEFAULT_TASKBAR_BOTTOM_OFFSET);
    }

    public static int getTaskbarRadius(Context context) {
        int r = getGlobalInt(context, SETTING_TASKBAR_RADIUS, Constants.DEFAULT_TASKBAR_RADIUS);
        return Math.max(0, Math.min(24, r));
    }

    public static int getThemeMode(Context context) {
        int m = getGlobalInt(context, SETTING_THEME_MODE, Constants.DEFAULT_THEME_MODE);
        return (m >= 0 && m <= 2) ? m : Constants.DEFAULT_THEME_MODE;
    }

    public static int getAccentColor(Context context) {
        return getGlobalInt(context, SETTING_ACCENT_COLOR, Constants.DEFAULT_ACCENT_COLOR) | 0xFF000000;
    }

    public static int getSurfaceColor(Context context) {
        return getGlobalInt(context, SETTING_SURFACE_COLOR, Constants.DEFAULT_SURFACE_COLOR) | 0xFF000000;
    }

    public static boolean isWorkstationMode(Context context) {
        if (context == null) return false;
        try {
            return Settings.System.getInt(context.getContentResolver(), "miui_dkt_mode", 0) == 1;
        } catch (Throwable t) {
            return false;
        }
    }

    public static boolean shouldApplyDeXTaskbar(Context context) {
        if (context == null) return false;
        if (!isDeXModeEnabled(context)) {
            return false;
        }
        return isWorkstationMode(context);
    }

    public static void setDeXModeEnabled(Context context, boolean enabled) {
        setGlobalBoolean(context, SETTING_DEX_MODE, enabled);
        notifyChanged(context);
    }

    public static void setBoolean(Context context, String key, boolean value) {
        String settingKey = mapKeyToSetting(key);
        setGlobalBoolean(context, settingKey, value);
        notifyChanged(context);
    }

    public static void setInt(Context context, String key, int value) {
        String settingKey = mapKeyToSetting(key);
        setGlobalInt(context, settingKey, value);
        notifyChanged(context);
    }

    // Pinned Packages Customization
    public static List<String> getPinnedPackages(Context context) {
        List<String> list = new ArrayList<>();
        if (context == null) return list;
        try {
            String raw = Settings.Global.getString(context.getContentResolver(), SETTING_PINNED_PACKAGES);
            if (!TextUtils.isEmpty(raw)) {
                String[] items = raw.split(",");
                for (String item : items) {
                    String trimmed = item.trim();
                    if (!trimmed.isEmpty() && !list.contains(trimmed)) {
                        list.add(trimmed);
                    }
                }
            }
        } catch (Throwable t) {
            XposedBridge.log("[HyperDeX] Error reading pinned packages: " + t);
        }
        return list;
    }

    public static void setPinnedPackages(Context context, List<String> packages) {
        if (context == null) return;
        try {
            String joined = packages != null ? TextUtils.join(",", packages) : "";
            Settings.Global.putString(context.getContentResolver(), SETTING_PINNED_PACKAGES, joined);
        } catch (Throwable t) {
            try {
                String joined = packages != null ? TextUtils.join(",", packages) : "";
                String cmd = "settings put global " + SETTING_PINNED_PACKAGES + " '" + joined + "'";
                Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            } catch (Throwable ignored) {}
        }
        notifyChanged(context);
    }

    public static void addPinnedPackage(Context context, String pkg) {
        if (context == null || TextUtils.isEmpty(pkg)) return;
        List<String> current = getPinnedPackages(context);
        if (!current.contains(pkg)) {
            current.add(pkg);
            setPinnedPackages(context, current);
        }
    }

    public static void removePinnedPackage(Context context, String pkg) {
        if (context == null || TextUtils.isEmpty(pkg)) return;
        List<String> current = getPinnedPackages(context);
        if (current.remove(pkg)) {
            setPinnedPackages(context, current);
        }
    }

    public static boolean movePinnedPackage(Context context, String pkg, int delta) {
        if (context == null || TextUtils.isEmpty(pkg) || delta == 0) return false;
        List<String> current = getPinnedPackages(context);
        int idx = current.indexOf(pkg);
        if (idx < 0) return false;
        int targetIdx = idx + delta;
        if (targetIdx < 0 || targetIdx >= current.size()) return false;
        java.util.Collections.swap(current, idx, targetIdx);
        setPinnedPackages(context, current);
        return true;
    }

    public static boolean isPinnedPackage(Context context, String pkg) {
        if (context == null || TextUtils.isEmpty(pkg)) return false;
        return getPinnedPackages(context).contains(pkg);
    }

    public static void resetTaskbarDefaults(Context context) {
        setInt(context, Constants.PREF_TASKBAR_HEIGHT, Constants.DEFAULT_TASKBAR_HEIGHT);
        setInt(context, Constants.PREF_ICON_SIZE, Constants.DEFAULT_ICON_SIZE);
        setInt(context, Constants.PREF_ICON_SPACING, Constants.DEFAULT_ICON_SPACING);
        setInt(context, Constants.PREF_TASKBAR_OPACITY, Constants.DEFAULT_TASKBAR_OPACITY);
        setInt(context, Constants.PREF_TASKBAR_BOTTOM_OFFSET, Constants.DEFAULT_TASKBAR_BOTTOM_OFFSET);
        setInt(context, Constants.PREF_TASKBAR_RADIUS, Constants.DEFAULT_TASKBAR_RADIUS);
        setInt(context, Constants.PREF_THEME_MODE, Constants.DEFAULT_THEME_MODE);
        setInt(context, Constants.PREF_ACCENT_COLOR, Constants.DEFAULT_ACCENT_COLOR);
        setInt(context, Constants.PREF_SURFACE_COLOR, Constants.DEFAULT_SURFACE_COLOR);
        setBoolean(context, Constants.PREF_SHOW_NAV_BUTTONS, true);
        setBoolean(context, Constants.PREF_SHOW_SEARCH_BUTTON, true);
        setBoolean(context, Constants.PREF_FLOATING_POPUPS, true);
        setBoolean(context, Constants.PREF_WINDOW_CONTROLS, true);
        setBoolean(context, Constants.PREF_MEDIA_WIDGET, true);
        try {
            Settings.Global.putString(context.getContentResolver(), SETTING_PINNED_PACKAGES, "");
        } catch (Throwable ignored) {}
        notifyChanged(context);
    }

    private static void notifyChanged(Context context) {
        if (context != null) {
            Intent intent = new Intent(Constants.ACTION_MODE_CHANGED);
            intent.putExtra(Constants.EXTRA_DEX_MODE, isDeXModeEnabled(context));
            context.sendBroadcast(intent);
        }
    }

    private static String mapKeyToSetting(String prefKey) {
        if (Constants.PREF_START_MENU.equals(prefKey)) return SETTING_START_MENU;
        if (Constants.PREF_SHOW_NAV_BUTTONS.equals(prefKey)) return SETTING_SHOW_NAV_BUTTONS;
        if (Constants.PREF_SHOW_SEARCH_BUTTON.equals(prefKey)) return SETTING_SHOW_SEARCH_BUTTON;
        if (Constants.PREF_FLOATING_POPUPS.equals(prefKey)) return SETTING_FLOATING_POPUPS;
        if (Constants.PREF_WINDOW_CONTROLS.equals(prefKey)) return SETTING_WINDOW_CONTROLS;
        if (Constants.PREF_MEDIA_WIDGET.equals(prefKey)) return SETTING_MEDIA_WIDGET;
        if (Constants.PREF_TASKBAR_HEIGHT.equals(prefKey)) return SETTING_TASKBAR_HEIGHT;
        if (Constants.PREF_ICON_SIZE.equals(prefKey)) return SETTING_ICON_SIZE;
        if (Constants.PREF_ICON_SPACING.equals(prefKey)) return SETTING_ICON_SPACING;
        if (Constants.PREF_TASKBAR_OPACITY.equals(prefKey)) return SETTING_TASKBAR_OPACITY;
        if (Constants.PREF_TASKBAR_BOTTOM_OFFSET.equals(prefKey)) return SETTING_TASKBAR_BOTTOM_OFFSET;
        if (Constants.PREF_TASKBAR_RADIUS.equals(prefKey)) return SETTING_TASKBAR_RADIUS;
        if (Constants.PREF_THEME_MODE.equals(prefKey)) return SETTING_THEME_MODE;
        if (Constants.PREF_ACCENT_COLOR.equals(prefKey)) return SETTING_ACCENT_COLOR;
        if (Constants.PREF_SURFACE_COLOR.equals(prefKey)) return SETTING_SURFACE_COLOR;
        return SETTING_DEX_MODE;
    }

    private static boolean getGlobalBoolean(Context context, String key, boolean defValue) {
        if (context != null) {
            try {
                int val = Settings.Global.getInt(context.getContentResolver(), key, defValue ? 1 : 0);
                return val == 1;
            } catch (Throwable t) {
                XposedBridge.log("[HyperDeX] Error reading Settings.Global: " + t.getMessage());
            }
        }
        return defValue;
    }

    private static void setGlobalBoolean(Context context, String key, boolean value) {
        setGlobalInt(context, key, value ? 1 : 0);
    }

    private static int getGlobalInt(Context context, String key, int defValue) {
        if (context != null) {
            try {
                return Settings.Global.getInt(context.getContentResolver(), key, defValue);
            } catch (Throwable t) {
                XposedBridge.log("[HyperDeX] Error reading Settings.Global int: " + t.getMessage());
            }
        }
        return defValue;
    }

    private static void setGlobalInt(Context context, String key, int value) {
        if (context != null) {
            try {
                Settings.Global.putInt(context.getContentResolver(), key, value);
            } catch (Throwable t) {
                try {
                    String cmd = "settings put global " + key + " " + value;
                    Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void ensureWindowPrefCache(Context context) {
        if (context == null) return;
        if (!sWindowPrefObserverRegistered) {
            synchronized (ConfigManager.class) {
                if (!sWindowPrefObserverRegistered) {
                    try {
                        Uri uri = Settings.Global.getUriFor(SETTING_APP_WINDOW_PREFS);
                        context.getApplicationContext().getContentResolver().registerContentObserver(
                                uri, false,
                                new ContentObserver(new Handler(Looper.getMainLooper())) {
                                    @Override
                                    public void onChange(boolean selfChange) {
                                        sWindowPrefLoaded = false;
                                    }
                                }
                        );
                        sWindowPrefObserverRegistered = true;
                    } catch (Throwable ignored) {}
                }
            }
        }
        if (sWindowPrefLoaded) return;
        synchronized (sWindowPrefCache) {
            if (sWindowPrefLoaded) return;
            sWindowPrefCache.clear();
            try {
                String raw = Settings.Global.getString(context.getContentResolver(), SETTING_APP_WINDOW_PREFS);
                if (!TextUtils.isEmpty(raw)) {
                    JSONObject root = new JSONObject(raw);
                    Iterator<String> keys = root.keys();
                    while (keys.hasNext()) {
                        String pkg = keys.next();
                        JSONObject obj = root.optJSONObject(pkg);
                        if (obj == null) continue;
                        int mode = obj.optInt("m", Constants.WINDOW_PREF_DEFAULT);
                        int l = obj.optInt("l", 0);
                        int t = obj.optInt("t", 0);
                        int r = obj.optInt("r", 0);
                        int b = obj.optInt("b", 0);
                        if (mode != Constants.WINDOW_PREF_DEFAULT || (r > l + 100 && b > t + 100)) {
                            sWindowPrefCache.put(pkg, new AppWindowPref(mode, l, t, r, b));
                        }
                    }
                }
            } catch (Throwable ignored) {}
            sWindowPrefLoaded = true;
        }
    }

    public static AppWindowPref getAppWindowPref(Context context, String pkg) {
        if (context == null || TextUtils.isEmpty(pkg)) return null;
        ensureWindowPrefCache(context);
        return sWindowPrefCache.get(pkg);
    }

    public static Map<String, AppWindowPref> getAllAppWindowPrefs(Context context) {
        ensureWindowPrefCache(context);
        return new HashMap<>(sWindowPrefCache);
    }

    public static void setAppWindowMode(Context context, String pkg, int mode) {
        if (context == null || TextUtils.isEmpty(pkg)) return;
        ensureWindowPrefCache(context);
        AppWindowPref prev = sWindowPrefCache.get(pkg);
        int l = prev != null ? prev.left : 0;
        int t = prev != null ? prev.top : 0;
        int r = prev != null ? prev.right : 0;
        int b = prev != null ? prev.bottom : 0;
        if (mode == Constants.WINDOW_PREF_DEFAULT && !(r > l + 100 && b > t + 100)) {
            sWindowPrefCache.remove(pkg);
        } else if (mode == Constants.WINDOW_PREF_DEFAULT) {
            sWindowPrefCache.remove(pkg);
        } else {
            sWindowPrefCache.put(pkg, new AppWindowPref(mode, l, t, r, b));
        }
        persistAppWindowPrefsAsync(context.getApplicationContext());
    }

    public static void setAppWindowSavedBounds(Context context, String pkg, Rect bounds) {
        if (context == null || TextUtils.isEmpty(pkg) || bounds == null) return;
        if (bounds.width() <= 100 || bounds.height() <= 100) return;
        ensureWindowPrefCache(context);
        AppWindowPref prev = sWindowPrefCache.get(pkg);
        int mode = (prev != null && prev.mode != Constants.WINDOW_PREF_DEFAULT)
                ? prev.mode : Constants.WINDOW_PREF_SAVED_SIZE;
        AppWindowPref updated = new AppWindowPref(mode, bounds.left, bounds.top, bounds.right, bounds.bottom);
        if (prev != null && prev.mode == updated.mode
                && Math.abs(prev.left - updated.left) <= 4
                && Math.abs(prev.top - updated.top) <= 4
                && Math.abs(prev.right - updated.right) <= 4
                && Math.abs(prev.bottom - updated.bottom) <= 4) {
            return;
        }
        sWindowPrefCache.put(pkg, updated);
        persistAppWindowPrefsAsync(context.getApplicationContext());
    }

    private static void persistAppWindowPrefsAsync(Context appCtx) {
        final Map<String, AppWindowPref> snapshot = new HashMap<>(sWindowPrefCache);
        sPrefWriteExecutor.execute(() -> {
            try {
                JSONObject root = new JSONObject();
                for (Map.Entry<String, AppWindowPref> e : snapshot.entrySet()) {
                    AppWindowPref p = e.getValue();
                    if (p == null) continue;
                    JSONObject obj = new JSONObject();
                    obj.put("m", p.mode);
                    if (p.hasBounds()) {
                        obj.put("l", p.left);
                        obj.put("t", p.top);
                        obj.put("r", p.right);
                        obj.put("b", p.bottom);
                    }
                    root.put(e.getKey(), obj);
                }
                String json = root.toString();
                try {
                    Settings.Global.putString(appCtx.getContentResolver(), SETTING_APP_WINDOW_PREFS, json);
                } catch (Throwable t) {
                    String safe = json.replace("'", "\\'");
                    String cmd = "settings put global " + SETTING_APP_WINDOW_PREFS + " '" + safe + "'";
                    Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
                }
            } catch (Throwable ignored) {}
        });
    }

    public static void applyLaunchOptions(Context context, ActivityOptions opts, String pkg) {
        if (context == null || opts == null || TextUtils.isEmpty(pkg)) return;
        if (!shouldApplyDeXTaskbar(context)) return;
        AppWindowPref pref = getAppWindowPref(context, pkg);
        if (pref == null || pref.mode == Constants.WINDOW_PREF_DEFAULT) return;
        try {
            Method setMode = opts.getClass().getMethod("setLaunchWindowingMode", int.class);
            if (pref.mode == Constants.WINDOW_PREF_MAXIMIZED) {
                setMode.invoke(opts, 1); // WINDOWING_MODE_FULLSCREEN
            } else if (pref.mode == Constants.WINDOW_PREF_FREEFORM) {
                setMode.invoke(opts, 5); // WINDOWING_MODE_FREEFORM
            } else if (pref.mode == Constants.WINDOW_PREF_SAVED_SIZE) {
                setMode.invoke(opts, 5); // WINDOWING_MODE_FREEFORM
                if (pref.hasBounds()) {
                    opts.setLaunchBounds(pref.toRect());
                }
            }
        } catch (Throwable ignored) {}
    }

    public static String getWindowPrefLabel(int mode) {
        switch (mode) {
            case Constants.WINDOW_PREF_MAXIMIZED:
                return "Maximized";
            case Constants.WINDOW_PREF_FREEFORM:
                return "Freeform";
            case Constants.WINDOW_PREF_SAVED_SIZE:
                return "Saved size";
            default:
                return "Default";
        }
    }
}
