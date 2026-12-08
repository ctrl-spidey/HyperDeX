package com.spiderman4u.hyperdex.views;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;

import com.spiderman4u.hyperdex.HyperDeXHook;
import com.spiderman4u.hyperdex.R;
import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.Constants;
import com.spiderman4u.hyperdex.config.ThemePalette;
import com.spiderman4u.hyperdex.hooks.LauncherDockHook;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

public class DeXDockAppsView extends HorizontalScrollView {

    private LinearLayout appsContainer;
    private Object mHotSeatsInstance = null;
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    // Asynchronous thread-safe running task cache (0ms main thread delay on click)
    private final Map<String, Integer> mRunningTaskMap = new ConcurrentHashMap<>();
    private final Set<String> mVisibleTaskPkgs = ConcurrentHashMap.newKeySet();
    private volatile String mFocusedTaskPkg = null;
    private final Set<String> mLastDisplayedRunningPkgs = new HashSet<>();
    private ScheduledExecutorService mTaskScheduler = null;

    public DeXDockAppsView(Context context) {
        super(context);
        init(context);
    }

    public DeXDockAppsView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        setHorizontalScrollBarEnabled(false);
        setOverScrollMode(OVER_SCROLL_IF_CONTENT_SCROLLS);
        setFillViewport(true);
        setClipChildren(true);
        setClipToPadding(true);

        appsContainer = new LinearLayout(context);
        appsContainer.setOrientation(LinearLayout.HORIZONTAL);
        appsContainer.setGravity(Gravity.CENTER);
        appsContainer.setClipChildren(true);
        appsContainer.setClipToPadding(true);
        addView(appsContainer, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        reloadApps(context);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        startTaskMonitoring(getContext());
    }

    public void setHotSeatsInstance(Object hotSeats) {
        if (mHotSeatsInstance == hotSeats) return;
        this.mHotSeatsInstance = hotSeats;
        mMainHandler.post(() -> reloadApps(getContext()));
    }

    private void startTaskMonitoring(Context context) {
        if (mTaskScheduler != null && !mTaskScheduler.isShutdown()) {
            return;
        }
        mTaskScheduler = Executors.newSingleThreadScheduledExecutor();
        mTaskScheduler.scheduleWithFixedDelay(() -> {
            try {
                boolean unpinnedChanged = updateRunningTasksCache(getContext());
                mMainHandler.post(() -> {
                    if (unpinnedChanged) {
                        reloadApps(getContext());
                    } else {
                        updateRunningDotsUi();
                    }
                });
            } catch (Throwable ignored) {}
        }, 400, 1200, TimeUnit.MILLISECONDS);
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (mTaskScheduler != null) {
            mTaskScheduler.shutdownNow();
            mTaskScheduler = null;
        }
    }

    // 1. Asynchronous Background Task Query (strictly filters truly running & visible tasks)
    @SuppressLint("BlockedPrivateApi")
    private boolean updateRunningTasksCache(Context context) {
        if (context == null) return false;
        Map<String, Integer> newMap = new ConcurrentHashMap<>();
        Set<String> newVisible = new HashSet<>();
        String topFocusedPkg = null;

        try {
            Class<?> atmCls = XposedHelpers.findClassIfExists("android.app.ActivityTaskManager", context.getClassLoader());
            if (atmCls == null) {
                atmCls = Class.forName("android.app.ActivityTaskManager");
            }
            Object atm = XposedHelpers.callStaticMethod(atmCls, "getService");
            List<?> tasks = (List<?>) XposedHelpers.callMethod(atm, "getTasks", 30, false, false, 0);

            if (tasks != null) {
                for (Object task : tasks) {
                    try {
                        boolean isRunning = true;
                        try {
                            isRunning = XposedHelpers.getBooleanField(task, "isRunning");
                        } catch (Throwable ignored) {}

                        int numActivities = 1;
                        try {
                            numActivities = XposedHelpers.getIntField(task, "numActivities");
                        } catch (Throwable ignored) {}

                        int topActivityType = 1;
                        try {
                            topActivityType = XposedHelpers.getIntField(task, "topActivityType");
                        } catch (Throwable ignored) {}

                        // Skip dead, empty, launcher/recents/assistant tasks
                        if (!isRunning || numActivities <= 0 || topActivityType > 1) {
                            continue;
                        }

                        ComponentName comp = (ComponentName) XposedHelpers.getObjectField(task, "realActivity");
                        if (comp == null) {
                            comp = (ComponentName) XposedHelpers.getObjectField(task, "topActivity");
                        }
                        if (comp == null) {
                            comp = (ComponentName) XposedHelpers.getObjectField(task, "baseActivity");
                        }
                        if (comp != null) {
                            String pkg = comp.getPackageName();
                            if (!Constants.isLauncherPackage(pkg) && !pkg.contains("systemui") && !pkg.equals("android") && !pkg.equals(Constants.PACKAGE_NAME)) {
                                int taskId = XposedHelpers.getIntField(task, "taskId");
                                boolean isFocused = false;
                                boolean isVisible = false;
                                try {
                                    isFocused = XposedHelpers.getBooleanField(task, "isFocused");
                                } catch (Throwable ignored) {}
                                try {
                                    isVisible = XposedHelpers.getBooleanField(task, "isVisible");
                                } catch (Throwable ignored) {}

                                if (!newMap.containsKey(pkg)) {
                                    newMap.put(pkg, taskId);
                                }
                                if (isVisible) {
                                    newVisible.add(pkg);
                                }
                                if ((isFocused || (isVisible && topFocusedPkg == null)) && topFocusedPkg == null) {
                                    topFocusedPkg = pkg;
                                }
                            }
                        }
                    } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            try {
                ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
                if (am != null) {
                    List<ActivityManager.RunningTaskInfo> list = am.getRunningTasks(30);
                    if (list != null) {
                        for (ActivityManager.RunningTaskInfo info : list) {
                            if (info.numRunning <= 0) continue;
                            ComponentName comp = (ComponentName) XposedHelpers.getObjectField(info, "realActivity");
                            if (comp == null) {
                                comp = (ComponentName) XposedHelpers.getObjectField(info, "baseActivity");
                            }
                            if (comp != null) {
                                String pkg = comp.getPackageName();
                                if (!Constants.isLauncherPackage(pkg) && !pkg.contains("systemui") && !pkg.equals("android")) {
                                    int taskId = XposedHelpers.getIntField(info, "taskId");
                                    if (!newMap.containsKey(pkg)) {
                                        newMap.put(pkg, taskId);
                                    }
                                }
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        mRunningTaskMap.clear();
        mRunningTaskMap.putAll(newMap);
        mVisibleTaskPkgs.clear();
        mVisibleTaskPkgs.addAll(newVisible);
        mFocusedTaskPkg = topFocusedPkg;

        boolean changed = !mLastDisplayedRunningPkgs.equals(newMap.keySet());
        if (changed) {
            mLastDisplayedRunningPkgs.clear();
            mLastDisplayedRunningPkgs.addAll(newMap.keySet());
        }
        return changed;
    }

    // 2. Lightweight UI Update: updates active capsule highlight & running/focused underline bars cleanly
    private void updateRunningDotsUi() {
        if (appsContainer == null) return;
        Context context = getContext();
        ThemePalette palette = ThemePalette.resolve(context);
        for (int i = 0; i < appsContainer.getChildCount(); i++) {
            View itemContainer = appsContainer.getChildAt(i);
            if (itemContainer instanceof ViewGroup) {
                ViewGroup vg = (ViewGroup) itemContainer;
                Object tag = vg.getTag();
                if (tag instanceof String) {
                    String pkg = (String) tag;
                    boolean isRunning = mRunningTaskMap.containsKey(pkg);
                    boolean isFocused = pkg.equals(mFocusedTaskPkg);
                    boolean isVisible = mVisibleTaskPkgs.contains(pkg);

                    View highlight = vg.findViewById(R.id.dex_app_highlight);
                    if (highlight != null) {
                        highlight.setVisibility(isFocused ? View.VISIBLE : View.INVISIBLE);
                        if (highlight.getBackground() instanceof GradientDrawable) {
                            ((GradientDrawable) highlight.getBackground()).setColor(palette.accentSoft);
                        }
                    }

                    View dot = vg.findViewById(R.id.dex_running_dot);
                    if (dot != null) {
                        if (!isRunning) {
                            dot.setVisibility(View.GONE);
                        } else {
                            dot.setVisibility(View.VISIBLE);
                            ViewGroup.LayoutParams lp = dot.getLayoutParams();
                            int indicatorWidth = dp(context, isFocused ? 18 : (isVisible ? 11 : 4));
                            if (lp != null && lp.width != indicatorWidth) {
                                lp.width = indicatorWidth;
                                dot.setLayoutParams(lp);
                            }
                            if (dot.getBackground() instanceof GradientDrawable) {
                                GradientDrawable gd = (GradientDrawable) dot.getBackground();
                                gd.setColor(isFocused ? palette.accent : (isVisible ? palette.dotVisible : palette.dotMinimized));
                            }
                        }
                    }
                }
            }
        }
    }

    // 3. Full App Dock Reload (Called on config changes, pin/unpin/reorder, or when running unpinned apps change)
    public void reloadApps(Context context) {
        if (appsContainer == null || context == null) return;
        appsContainer.removeAllViews();

        PackageManager pm = context.getPackageManager();
        int barHeightPx = dp(context, ConfigManager.getTaskbarHeight(context));
        int iconSizePx = dp(context, ConfigManager.getIconSize(context));
        int maxSafeIconPx = Math.max(dp(context, 18), barHeightPx - dp(context, 8));
        iconSizePx = Math.min(iconSizePx, maxSafeIconPx);
        int spacingPx = dp(context, ConfigManager.getIconSpacing(context));

        List<String> pinnedList = ConfigManager.getPinnedPackages(context);
        if (pinnedList.isEmpty()) {
            pinnedList = collectDefaultHotSeatPackages(context, pm);
            if (!pinnedList.isEmpty()) {
                ConfigManager.setPinnedPackages(context, pinnedList);
            }
        }

        List<String> displayList = new ArrayList<>(pinnedList);
        for (String rPkg : mRunningTaskMap.keySet()) {
            if (!displayList.contains(rPkg) && displayList.size() < 16) {
                if (pm.getLaunchIntentForPackage(rPkg) != null) {
                    displayList.add(rPkg);
                }
            }
        }

        boolean showingPinned = false;
        boolean separated = false;
        ThemePalette palette = ThemePalette.resolve(context);
        for (String pkg : displayList) {
            Drawable iconDrawable = null;
            try {
                iconDrawable = pm.getApplicationIcon(pkg);
            } catch (Throwable ignored) {}
            if (iconDrawable == null) continue;

            boolean isPinned = pinnedList.contains(pkg);
            boolean isRunning = mRunningTaskMap.containsKey(pkg);
            boolean isFocused = pkg.equals(mFocusedTaskPkg);
            boolean isVisible = mVisibleTaskPkgs.contains(pkg);

            View appItem = createAppIconView(context, pkg, iconDrawable, iconSizePx, barHeightPx, spacingPx, isPinned, isRunning, isFocused, isVisible, palette);
            if (!isPinned && showingPinned && !separated) {
                View divider = new View(context);
                divider.setBackgroundColor(palette.divider);
                LinearLayout.LayoutParams dividerLayout =
                        new LinearLayout.LayoutParams(dp(context, 1), dp(context, 20));
                dividerLayout.setMarginStart(dp(context, 6));
                dividerLayout.setMarginEnd(dp(context, 6));
                appsContainer.addView(divider, dividerLayout);
                separated = true;
            }
            appsContainer.addView(appItem);
            showingPinned |= isPinned;
        }
    }

    private List<String> collectDefaultHotSeatPackages(Context context, PackageManager pm) {
        List<String> defaults = new ArrayList<>();
        if (mHotSeatsInstance != null) {
            try {
                List<?> items = (List<?>) XposedHelpers.callMethod(mHotSeatsInstance, "getHotSeatsItemsIncludeDragging");
                if (items != null) {
                    for (Object item : items) {
                        String pkg = extractPackageFromItem(item);
                        if (pkg != null && !defaults.contains(pkg) && !Constants.isLauncherPackage(pkg) && !pkg.contains("systemui")) {
                            if (pm.getLaunchIntentForPackage(pkg) != null) {
                                defaults.add(pkg);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        if (defaults.isEmpty()) {
            try {
                Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
                mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
                List<ResolveInfo> launchables = pm.queryIntentActivities(mainIntent, 0);
                if (launchables != null) {
                    for (ResolveInfo ri : launchables) {
                        if (ri.activityInfo != null && !Constants.isLauncherPackage(ri.activityInfo.packageName)) {
                            String pkg = ri.activityInfo.packageName;
                            if (!defaults.contains(pkg)) {
                                defaults.add(pkg);
                                if (defaults.size() >= 8) break;
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        return defaults;
    }

    private View createAppIconView(Context context, String pkg, Drawable icon, int iconSizePx, int barHeightPx, int spacingPx, boolean isPinned, boolean isRunning, boolean isFocused, boolean isVisible, ThemePalette palette) {
        FrameLayout itemContainer = new FrameLayout(context);
        itemContainer.setTag(pkg);
        LinearLayout.LayoutParams containerLp = new LinearLayout.LayoutParams(
                iconSizePx + spacingPx * 2,
                barHeightPx
        );
        itemContainer.setLayoutParams(containerLp);

        // macOS / DeX Hover & Ripple
        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(context, 8));

        ColorStateList rippleColor = ColorStateList.valueOf(palette.ripple);
        RippleDrawable ripple = new RippleDrawable(rippleColor, null, mask);
        itemContainer.setBackground(ripple);

        // Subtle Active App Glass Capsule Highlight
        View activeHighlight = new View(context);
        activeHighlight.setId(R.id.dex_app_highlight);
        GradientDrawable hiBg = new GradientDrawable();
        hiBg.setColor(palette.accentSoft);
        hiBg.setCornerRadius(dp(context, 8));
        activeHighlight.setBackground(hiBg);
        activeHighlight.setVisibility(isFocused ? View.VISIBLE : View.INVISIBLE);
        FrameLayout.LayoutParams lpHighlight = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
        );
        lpHighlight.setMargins(dp(context, 2), dp(context, 4), dp(context, 2), dp(context, 4));
        itemContainer.addView(activeHighlight, lpHighlight);

        // App Icon
        ImageView iv = new ImageView(context);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageDrawable(icon);
        FrameLayout.LayoutParams lpIcon = new FrameLayout.LayoutParams(iconSizePx, iconSizePx);
        lpIcon.gravity = Gravity.CENTER;
        itemContainer.addView(iv, lpIcon);

        // Samsung DeX Active Running Bar / Dot
        View dot = new View(context);
        dot.setId(R.id.dex_running_dot);
        GradientDrawable dotBg = new GradientDrawable();
        dotBg.setColor(isFocused ? palette.accent : (isVisible ? palette.dotVisible : palette.dotMinimized));
        dotBg.setCornerRadius(dp(context, 1.5f));
        dot.setBackground(dotBg);

        FrameLayout.LayoutParams lpDot = new FrameLayout.LayoutParams(
                dp(context, isFocused ? 18 : (isVisible ? 11 : 4)),
                dp(context, 3)
        );
        lpDot.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        lpDot.bottomMargin = dp(context, 2);
        dot.setVisibility(isRunning ? View.VISIBLE : View.GONE);
        itemContainer.addView(dot, lpDot);

        // Unread Notification Count Badge
        TextView notifBadge = new TextView(context);
        notifBadge.setId(R.id.dex_app_notif_badge);
        notifBadge.setTextColor(Color.WHITE);
        notifBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9);
        notifBadge.setTypeface(null, android.graphics.Typeface.BOLD);
        notifBadge.setGravity(Gravity.CENTER);
        notifBadge.setIncludeFontPadding(false);
        notifBadge.setPadding(dp(context, 3), 0, dp(context, 3), 0);
        notifBadge.setMinWidth(dp(context, 15));
        GradientDrawable badgeBg = new GradientDrawable();
        badgeBg.setColor(Color.parseColor("#FF3B30"));
        badgeBg.setCornerRadius(dp(context, 8));
        badgeBg.setStroke(dp(context, 1), palette.badgeStroke);
        notifBadge.setBackground(badgeBg);
        FrameLayout.LayoutParams lpBadge = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(context, 15)
        );
        lpBadge.gravity = Gravity.TOP | Gravity.END;
        lpBadge.topMargin = dp(context, 3);
        lpBadge.rightMargin = dp(context, 3);
        int notifCount = DeXNotificationPopup.getCountForPackage(pkg);
        applyBadgeState(notifBadge, notifCount);
        itemContainer.addView(notifBadge, lpBadge);

        // Click: Instant 0ms response, macOS spring bounce + toggle minimize/restore
        itemContainer.setOnClickListener(v -> {
            v.animate().cancel();
            v.animate()
                    .scaleX(0.88f)
                    .scaleY(0.88f)
                    .setDuration(85)
                    .withEndAction(() -> v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(160).setInterpolator(new OvershootInterpolator(1.6f)).start())
                    .start();

            handleAppClickInstant(context, pkg, v);
        });

        // Long Press: Dynamic Context Menu (Pin / Unpin / Move Left-Right / Close / App Info)
        itemContainer.setOnLongClickListener(v -> {
            showAppContextMenu(context, v, pkg, isPinned);
            return true;
        });

        return itemContainer;
    }

    // 4. Instant 0ms Minimize & Restore Toggle
    public void updateNotificationBadges() {
        if (appsContainer == null) return;
        Map<String, Integer> counts = DeXNotificationPopup.getPackageCounts();
        for (int i = 0; i < appsContainer.getChildCount(); i++) {
            View child = appsContainer.getChildAt(i);
            Object tag = child.getTag();
            if (!(tag instanceof String)) continue;
            TextView badge = child.findViewById(R.id.dex_app_notif_badge);
            if (badge == null) continue;
            Integer count = counts.get((String) tag);
            applyBadgeState(badge, count != null ? count : 0);
        }
    }

    private void applyBadgeState(TextView badge, int count) {
        if (count <= 0) {
            badge.setVisibility(View.GONE);
        } else {
            badge.setText(count > 9 ? "9+" : String.valueOf(count));
            badge.setVisibility(View.VISIBLE);
        }
    }

    private void handleAppClickInstant(Context context, String pkg, View anchorView) {
        if (context == null || TextUtils.isEmpty(pkg)) return;

        LauncherDockHook.resetDockToBottom();

        Integer taskId = mRunningTaskMap.get(pkg);

        if (taskId != null && taskId > 0) {
            if (pkg.equals(mFocusedTaskPkg)) {
                minimizeTask(context, taskId, pkg);
            } else {
                restoreTask(context, taskId, pkg, anchorView);
            }
        } else {
            launchAppDirectly(context, pkg, anchorView);
        }
    }

    private void minimizeTask(Context context, int taskId, String pkg) {
        mFocusedTaskPkg = null;
        if (pkg != null) {
            mVisibleTaskPkgs.remove(pkg);
        }
        updateRunningDotsUi();

        Intent intent = new Intent(Constants.ACTION_NAV_TRIGGER);
        intent.setPackage(Constants.PKG_SYSTEMUI);
        intent.putExtra(Constants.EXTRA_NAV_ACTION, "minimize_task");
        intent.putExtra("task_id", taskId);
        context.sendBroadcast(intent);
    }

    public static void hideTaskDirectly(Context context, int taskId) {
        if (context == null || taskId <= 0) return;
        try {
            Class<?> wrapperCls = HyperDeXHook.findLauncherClass(
                    context.getClassLoader(),
                    "com.miui.home.launcher.laptop.LaptopSmallWindowProxyWrapper"
            );
            if (wrapperCls != null) {
                Object wrapper = XposedHelpers.callStaticMethod(wrapperCls, "getInstance");
                if (wrapper != null) {
                    XposedHelpers.callMethod(wrapper, "hideDesktopApps", (Object) new int[]{ taskId });
                }
            }
        } catch (Throwable ignored) {}
    }

    private void restoreTask(Context context, int taskId, String pkg, View anchorView) {
        mFocusedTaskPkg = pkg;
        mVisibleTaskPkgs.add(pkg);
        updateRunningDotsUi();

        // 1. Un-hide if eluded by workstation manager
        try {
            Class<?> wrapperCls = HyperDeXHook.findLauncherClass(
                    context.getClassLoader(),
                    "com.miui.home.launcher.laptop.LaptopSmallWindowProxyWrapper"
            );
            if (wrapperCls != null) {
                Object wrapper = XposedHelpers.callStaticMethod(wrapperCls, "getInstance");
                if (wrapper != null) {
                    XposedHelpers.callMethod(wrapper, "showEludedSmallWindow", false);
                }
            }
        } catch (Throwable ignored) {}

        // 2. Bring existing task to front cleanly with smooth scale-up from dock icon (without MOVE_TASK_WITH_HOME)
        try {
            ActivityManager am = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            if (am != null) {
                ActivityOptions opts = (anchorView != null)
                        ? ActivityOptions.makeScaleUpAnimation(anchorView, 0, 0, anchorView.getWidth(), anchorView.getHeight())
                        : ActivityOptions.makeBasic();
                am.moveTaskToFront(taskId, ActivityManager.MOVE_TASK_NO_USER_ACTION, opts.toBundle());
            }
        } catch (Throwable t) {
            XposedBridge.log("[HyperDeX] moveTaskToFront failed: " + t);
        }

        LauncherDockHook.resetDockToBottom();
    }

    private void closeTask(Context context, int taskId, String pkg) {
        mRunningTaskMap.remove(pkg);
        mVisibleTaskPkgs.remove(pkg);
        if (pkg.equals(mFocusedTaskPkg)) {
            mFocusedTaskPkg = null;
        }
        try {
            Intent intent = new Intent(Constants.ACTION_NAV_TRIGGER);
            intent.setPackage("com.android.systemui");
            intent.putExtra(Constants.EXTRA_NAV_ACTION, "close_task");
            intent.putExtra("task_id", taskId);
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {}
        reloadApps(context);
    }

    private void launchAppDirectly(Context context, String pkg, View anchorView) {
        try {
            PackageManager pm = context.getPackageManager();
            Intent launchIntent = pm.getLaunchIntentForPackage(pkg);
            if (launchIntent != null) {
                launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
                ActivityOptions opts = (anchorView != null)
                        ? ActivityOptions.makeScaleUpAnimation(anchorView, 0, 0, anchorView.getWidth(), anchorView.getHeight())
                        : ActivityOptions.makeBasic();
                ConfigManager.applyLaunchOptions(context, opts, pkg);
                context.startActivity(launchIntent, opts.toBundle());
            }
        } catch (Throwable t) {
            XposedBridge.log("[HyperDeX] launchAppDirectly failed: " + t);
        }
    }

    // 5. Desktop-Grade Long-Press Context Menu (Pin / Unpin / Move / Close / Info)
    private void showAppContextMenu(Context context, View anchor, String pkg, boolean isPinned) {
        PackageManager pm = context.getPackageManager();
        String appName = pkg;
        Drawable appIcon = null;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            appName = pm.getApplicationLabel(ai).toString();
            appIcon = pm.getApplicationIcon(ai);
        } catch (Throwable ignored) {}

        ThemePalette palette = ThemePalette.resolve(context);
        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = dp(context, 12);
        root.setPadding(pad, pad, pad, pad);

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.popupBg);
        bg.setCornerRadius(dp(context, Math.min(20, palette.popupRadiusDp)));
        bg.setStroke(dp(context, 1), palette.border);
        root.setBackground(bg);
        root.setElevation(dp(context, 16));

        // Header: Icon + App Name
        LinearLayout header = new LinearLayout(context);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        ImageView iv = new ImageView(context);
        if (appIcon != null) iv.setImageDrawable(appIcon);
        header.addView(iv, new LinearLayout.LayoutParams(dp(context, 20), dp(context, 20)));

        TextView tvName = new TextView(context);
        tvName.setText(appName);
        tvName.setTextColor(palette.textPrimary);
        tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tvName.setTypeface(null, android.graphics.Typeface.BOLD);
        tvName.setMaxLines(1);
        tvName.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lpName = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpName.setMarginStart(dp(context, 8));
        header.addView(tvName, lpName);

        root.addView(header);

        // Divider
        View divider = new View(context);
        divider.setBackgroundColor(palette.divider);
        LinearLayout.LayoutParams lpDiv = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1));
        lpDiv.setMargins(0, dp(context, 8), 0, dp(context, 6));
        root.addView(divider, lpDiv);

        int popupWidth = dp(context, 236);
        final PopupWindow popup = new PopupWindow(root, popupWidth, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);

        final Integer taskId = mRunningTaskMap.get(pkg);

        // Window Launch Mode Selector (Auto | Max | Free | Size)
        TextView tvWinLabel = new TextView(context);
        tvWinLabel.setTextColor(palette.textSecondary);
        tvWinLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvWinLabel.setPadding(dp(context, 4), dp(context, 2), dp(context, 4), dp(context, 4));
        root.addView(tvWinLabel);

        LinearLayout modeRow = new LinearLayout(context);
        modeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpModeRow = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpModeRow.bottomMargin = dp(context, 4);
        root.addView(modeRow, lpModeRow);

        Runnable refreshWindowModeUi = new Runnable() {
            @Override
            public void run() {
                ConfigManager.AppWindowPref pref = ConfigManager.getAppWindowPref(context, pkg);
                int activeMode = pref != null ? pref.mode : Constants.WINDOW_PREF_DEFAULT;
                String suffix = (activeMode == Constants.WINDOW_PREF_SAVED_SIZE && pref != null && pref.hasBounds())
                        ? " (" + pref.toRect().width() + "×" + pref.toRect().height() + ")"
                        : "";
                tvWinLabel.setText("Open as: " + ConfigManager.getWindowPrefLabel(activeMode) + suffix);

                modeRow.removeAllViews();
                String[] labels = new String[]{"Auto", "Max", "Free", "Size"};
                int[] modes = new int[]{
                        Constants.WINDOW_PREF_DEFAULT,
                        Constants.WINDOW_PREF_MAXIMIZED,
                        Constants.WINDOW_PREF_FREEFORM,
                        Constants.WINDOW_PREF_SAVED_SIZE
                };
                for (int i = 0; i < modes.length; i++) {
                    final int m = modes[i];
                    boolean selected = (m == activeMode);
                    TextView chip = new TextView(context);
                    chip.setText(labels[i]);
                    chip.setGravity(Gravity.CENTER);
                    chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                    chip.setTypeface(null, selected ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
                    chip.setTextColor(selected ? palette.onAccent : palette.textPrimary);
                    chip.setPadding(0, dp(context, 5), 0, dp(context, 5));

                    GradientDrawable chipBg = new GradientDrawable();
                    chipBg.setColor(selected ? palette.accent : palette.cardBg);
                    chipBg.setCornerRadius(dp(context, 7));
                    chip.setBackground(new RippleDrawable(ColorStateList.valueOf(palette.ripple), chipBg, null));

                    LinearLayout.LayoutParams lpChip = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                    if (i > 0) lpChip.setMarginStart(dp(context, 4));
                    chip.setOnClickListener(v -> {
                        ConfigManager.setAppWindowMode(context, pkg, m);
                        if (m == Constants.WINDOW_PREF_SAVED_SIZE && taskId != null && taskId > 0) {
                            sendSaveTaskBounds(context, taskId, pkg);
                        }
                        this.run();
                    });
                    modeRow.addView(chip, lpChip);
                }
            }
        };
        refreshWindowModeUi.run();

        if (taskId != null && taskId > 0) {
            View btnSaveBounds = createMenuItem(context, "Save Current Size", palette.accentChipText);
            btnSaveBounds.setOnClickListener(v -> {
                ConfigManager.setAppWindowMode(context, pkg, Constants.WINDOW_PREF_SAVED_SIZE);
                sendSaveTaskBounds(context, taskId, pkg);
                popup.dismiss();
            });
            root.addView(btnSaveBounds);
        }

        View div2 = new View(context);
        div2.setBackgroundColor(palette.divider);
        LinearLayout.LayoutParams lpDiv2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 1));
        lpDiv2.setMargins(0, dp(context, 4), 0, dp(context, 4));
        root.addView(div2, lpDiv2);

        // Action 1: Pin / Unpin
        String pinText = isPinned ? "Unpin from Taskbar" : "Pin to Taskbar";
        int pinIconColor = isPinned ? Color.parseColor("#FF5C5C") : palette.accentChipText;
        View btnPin = createMenuItem(context, pinText, pinIconColor);
        btnPin.setOnClickListener(v -> {
            popup.dismiss();
            if (isPinned) {
                ConfigManager.removePinnedPackage(context, pkg);
            } else {
                ConfigManager.addPinnedPackage(context, pkg);
            }
            reloadApps(context);
        });
        root.addView(btnPin);

        // Action 2: Reorder Pinned Icons (Move Left / Move Right)
        if (isPinned) {
            LinearLayout moveRow = new LinearLayout(context);
            moveRow.setOrientation(LinearLayout.HORIZONTAL);
            View btnLeft = createMenuItem(context, "← Move Left", palette.textPrimary);
            btnLeft.setOnClickListener(v -> {
                popup.dismiss();
                if (ConfigManager.movePinnedPackage(context, pkg, -1)) {
                    reloadApps(context);
                }
            });
            View btnRight = createMenuItem(context, "Move Right →", palette.textPrimary);
            btnRight.setOnClickListener(v -> {
                popup.dismiss();
                if (ConfigManager.movePinnedPackage(context, pkg, 1)) {
                    reloadApps(context);
                }
            });
            moveRow.addView(btnLeft, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            moveRow.addView(btnRight, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            root.addView(moveRow);
        }

        // Action 3: Close Window (if running)
        if (taskId != null && taskId > 0) {
            View btnClose = createMenuItem(context, "Close App", Color.parseColor("#FF7675"));
            btnClose.setOnClickListener(v -> {
                popup.dismiss();
                closeTask(context, taskId, pkg);
            });
            root.addView(btnClose);
        }

        // Action 4: App Info
        View btnInfo = createMenuItem(context, "App Info", palette.textSecondary);
        btnInfo.setOnClickListener(v -> {
            popup.dismiss();
            try {
                Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
                intent.setData(Uri.parse("package:" + pkg));
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(intent);
            } catch (Throwable ignored) {}
        });
        root.addView(btnInfo);

        int[] location = new int[2];
        anchor.getLocationOnScreen(location);
        int screenW = anchor.getRootView().getWidth();
        int xOffset = Math.max(dp(context, 12), Math.min(location[0], Math.max(dp(context, 12), screenW - popupWidth - dp(context, 12))));
        int yOffset = dp(context, ConfigManager.getTaskbarHeight(context) + Math.max(0, ConfigManager.getTaskbarBottomOffset(context)) + 8);
        popup.showAtLocation(anchor, Gravity.BOTTOM | Gravity.START, xOffset, yOffset);

        root.setAlpha(0f);
        root.setScaleX(0.92f);
        root.setScaleY(0.92f);
        root.setTranslationY(dp(context, 10));
        root.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .translationY(0f)
                .setDuration(200)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();
    }

    private void sendSaveTaskBounds(Context context, int taskId, String pkg) {
        try {
            Intent intent = new Intent(Constants.ACTION_NAV_TRIGGER);
            intent.setPackage(Constants.PKG_SYSTEMUI);
            intent.putExtra(Constants.EXTRA_NAV_ACTION, "save_task_bounds");
            intent.putExtra("task_id", taskId);
            intent.putExtra("pkg", pkg);
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    private View createMenuItem(Context context, String label, int textColor) {
        TextView tv = new TextView(context);
        tv.setText(label);
        tv.setTextColor(textColor);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));

        GradientDrawable mask = new GradientDrawable();
        mask.setColor(Color.WHITE);
        mask.setCornerRadius(dp(context, 6));

        ColorStateList rippleColor = ColorStateList.valueOf(Color.parseColor("#26FFFFFF"));
        RippleDrawable ripple = new RippleDrawable(rippleColor, null, mask);
        tv.setBackground(ripple);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(context, 2);
        tv.setLayoutParams(lp);
        return tv;
    }

    private String extractPackageFromItem(Object item) {
        if (item == null) return null;
        try {
            Method m = item.getClass().getMethod("getPackageName");
            Object res = m.invoke(item);
            if (res instanceof String && !((String) res).isEmpty()) return (String) res;
        } catch (Throwable ignored) {}
        try {
            Method m = item.getClass().getMethod("getTargetComponent");
            Object comp = m.invoke(item);
            if (comp instanceof ComponentName) return ((ComponentName) comp).getPackageName();
        } catch (Throwable ignored) {}
        try {
            Method m = item.getClass().getMethod("getComponentName");
            Object comp = m.invoke(item);
            if (comp instanceof ComponentName) return ((ComponentName) comp).getPackageName();
        } catch (Throwable ignored) {}
        return null;
    }

    private int dp(Context context, float val) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, val, context.getResources().getDisplayMetrics());
    }
}
