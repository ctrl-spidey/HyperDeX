package com.spiderman4u.hyperdex.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.button.MaterialButton;
import com.spiderman4u.hyperdex.services.DeXNotificationListener;

import java.util.concurrent.TimeUnit;

public final class CompatibilityActivity extends Activity {
    private static final int INK = 0xffedf4f0;
    private static final int MUTED = 0xffb1c4bb;
    private static final int MINT = 0xffa7eac6;
    private static final int AMBER = 0xffffcf81;
    private static final String GUIDE = "https://github.com/ctrl-spidey/HyperDeX#installation";
    private LinearLayout content;
    private LinearLayout cards;
    private String rootStatus = "Unchecked";
    private boolean checkingRoot;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff101916);
        scroll.setFitsSystemWindows(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(24), dp(24), dp(32));
        scroll.addView(content);
        setContentView(scroll);
    }

    @Override protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        String launcher = launcherVersion();
        String mode = Settings.System.getString(getContentResolver(), "miui_dkt_mode");
        boolean workstationOn = "1".equals(mode);
        String workstation = workstationOn ? "On" : mode == null ? "Availability unknown" : "Off";
        boolean writeAccess = checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS)
                == PackageManager.PERMISSION_GRANTED;
        boolean notifications = getSystemService(NotificationManager.class).isNotificationListenerAccessGranted(
                new android.content.ComponentName(this, DeXNotificationListener.class));

        content.removeAllViews();
        button(content, "←   HyperDeX home", this::finish);
        label(content, "Device compatibility", 34, INK, true);
        label(content, Build.MANUFACTURER + " " + Build.MODEL + "  ·  Android " + Build.VERSION.RELEASE, 14, MUTED, false);
        LinearLayout columns = new LinearLayout(this);
        boolean wide = getResources().getConfiguration().screenWidthDp >= 720;
        columns.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        content.addView(columns);
        LinearLayout overview = new LinearLayout(this);
        overview.setOrientation(LinearLayout.VERTICAL);
        columns.addView(overview, wide ? new LinearLayout.LayoutParams(0, -2, 2)
                : new LinearLayout.LayoutParams(-1, -2));
        cards = new LinearLayout(this);
        cards.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams checks = wide ? new LinearLayout.LayoutParams(0, -2, 3)
                : new LinearLayout.LayoutParams(-1, -2);
        if (wide) checks.setMarginStart(dp(16));
        columns.addView(cards, checks);
        LinearLayout summary = card(overview);
        label(summary, launcher == null ? "Xiaomi Launcher unavailable"
                : workstationOn && writeAccess ? "Verify module setup" : "Setup needed",
                23, workstationOn && writeAccess && launcher != null ? MINT : AMBER, true);
        label(summary, launcher == null ? "This build of HyperDeX requires Xiaomi Launcher."
                : !workstationOn ? "Enable Workstation Mode in device settings to use Classic DeX."
                : !writeAccess ? "Grant system settings access to enable the desktop controls."
                : "Open your hook manager and confirm System Launcher and System UI are selected.", 15, MUTED, false);
        boolean canEnable = "0".equals(mode) && launcher != null && writeAccess
                && getPackageManager().hasSystemFeature("android.software.freeform_window_management");
        row("Workstation Mode", workstation, workstationOn ? null : canEnable ? "Enable" : "Open settings", () -> {
            if (canEnable) {
                instructions("Enable Workstation Mode?", "Ask HyperOS to switch to its desktop layout. Firmware support is required.",
                        "Enable", () -> {
                            try {
                                if (!Settings.System.putInt(getContentResolver(), "miui_dkt_mode", 1))
                                    Toast.makeText(this, "HyperOS declined the request", Toast.LENGTH_SHORT).show();
                            } catch (SecurityException e) {
                                Toast.makeText(this, "System settings access is required", Toast.LENGTH_SHORT).show();
                            }
                            render();
                        });
                return;
            }
            if (open(new Intent("miui.settings.action.LAPTOP_MODE_SETTINGS"))) return;
            instructions("Workstation Mode",
                    "Search Settings or Quick Settings for Workstation Mode. Availability depends on your firmware.",
                    "Open Settings", () -> open(new Intent(Settings.ACTION_SETTINGS)));
        });
        row("Root access", rootStatus, checkingRoot || "Granted".equals(rootStatus) ? null : "Check root", this::checkRoot);
        row("HyperDeX module", "Scope requires confirmation", "Open manager", this::openManager);
        row("System settings access", writeAccess ? "Granted" : "Required for mode controls",
                writeAccess ? null : "View grant steps", () -> instructions("System settings access",
                    "Install the HyperDeX module and reboot. For an APK-only setup, the installation guide lists the ADB grant command.",
                    "Open guide", this::openGuide));
        row("Notifications", notifications ? "Granted" : "Optional for desktop notifications",
                notifications ? null : "Manage access", () -> {
                    Intent detail = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                            .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                    new android.content.ComponentName(this, DeXNotificationListener.class).flattenToString());
                    if (!open(detail)) open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                });
        row("Firmware validation", "Compatibility unverified", "Reports",
                () -> open(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://github.com/ctrl-spidey/HyperDeX/issues?q=compatibility"))));
        button(summary, "Copy compatibility report", () -> {
            String report = "HyperDeX compatibility\nDevice: " + Build.MANUFACTURER + " " + Build.MODEL
                    + "\nAndroid: " + Build.VERSION.RELEASE + "\nBuild: " + Build.DISPLAY
                    + "\nXiaomi Launcher: " + (launcher == null ? "Unavailable" : launcher)
                    + "\nWorkstation Mode: " + workstation + "\nRoot: " + rootStatus
                    + "\nSystem settings access: " + (writeAccess ? "Granted" : "Missing")
                    + "\nNotifications: " + (notifications ? "Granted" : "Off")
                    + "\nModule scope: Requires confirmation";
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("HyperDeX compatibility", report));
            if (Build.VERSION.SDK_INT < 33) Toast.makeText(this, "Report copied", Toast.LENGTH_SHORT).show();
        });
    }

    private String launcherVersion() {
        try {
            return getPackageManager().getPackageInfo("com.miui.home", 0).versionName;
        } catch (PackageManager.NameNotFoundException ignored) {
            return null;
        }
    }

    private void checkRoot() {
        checkingRoot = true;
        rootStatus = "Waiting for approval";
        render();
        new Thread(() -> {
            boolean granted = false;
            Process process = null;
            try {
                process = new ProcessBuilder("su", "-c", "test \"$(id -u)\" = 0").start();
                granted = process.waitFor(30, TimeUnit.SECONDS) && process.exitValue() == 0;
            } catch (java.io.IOException ignored) {
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
            } finally {
                if (process != null) process.destroy();
            }
            String result = granted ? "Granted" : "Root unavailable or denied";
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                checkingRoot = false;
                rootStatus = result;
                render();
            });
        }, "HyperDeX root check").start();
    }

    private void openManager() {
        for (String pkg : new String[]{"org.matrix.vector.manager", "org.lsposed.manager"}) {
            Intent manager = getPackageManager().getLaunchIntentForPackage(pkg);
            if (manager != null && open(manager)) return;
        }
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Open hook manager")
                .setItems(new String[]{"Vector", "LSPosed", "Choose another app"}, (dialog, which) -> {
                    if (which == 2) {
                        Intent picker = new Intent(Intent.ACTION_PICK_ACTIVITY).putExtra(Intent.EXTRA_INTENT,
                                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER));
                        try {
                            startActivityForResult(picker, 21);
                        } catch (android.content.ActivityNotFoundException e) { openGuide(); }
                        return;
                    }
                    String pkg = which == 0 ? "org.matrix.vector.manager" : "org.lsposed.manager";
                    Intent embedded = new Intent(Intent.ACTION_MAIN).addCategory(pkg + ".LAUNCH_MANAGER")
                            .setClassName("com.android.shell", "com.android.shell.BugreportWarningActivity")
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    if (!open(embedded)) instructions("Open hook manager",
                            "Use your manager's pinned shortcut or notification to open its module list.",
                            "Open guide", this::openGuide);
                }).show();
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 21 && result == RESULT_OK && data != null && data.getComponent() != null)
            open(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(data.getComponent()));
    }

    private boolean open(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException ignored) {
            return false;
        }
    }

    private void openGuide() {
        if (!open(new Intent(Intent.ACTION_VIEW, Uri.parse(GUIDE)))) {
            Toast.makeText(this, "Browser unavailable", Toast.LENGTH_SHORT).show();
        }
    }

    private void instructions(String title, String text, String action, Runnable callback) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title).setMessage(text).setNegativeButton("Close", null)
                .setPositiveButton(action, (dialog, which) -> callback.run()).show();
    }

    private void row(String title, String status, String action, Runnable callback) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(12), 0, dp(12));
        cards.addView(row);
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        row.addView(details, new LinearLayout.LayoutParams(0, -2, 1));
        android.view.View divider = new android.view.View(this);
        divider.setBackgroundColor(0xff35483e);
        cards.addView(divider, -1, dp(1));
        label(details, title, 17, INK, true);
        label(details, status, 14, MUTED, false);
        if (action != null) button(row, action, callback);
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(16), dp(18), dp(16));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xff1c2a24);
        background.setCornerRadius(dp(18));
        background.setStroke(dp(1), 0xff35483e);
        card.setBackground(background);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.topMargin = dp(12);
        parent.addView(card, params);
        return card;
    }

    private void label(LinearLayout parent, String value, int size, int color, boolean bold) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextSize(size);
        text.setTextColor(color);
        if (bold) text.setTypeface(size >= 23 ? Typeface.SERIF : Typeface.DEFAULT, size >= 23 ? Typeface.NORMAL : Typeface.BOLD);
        text.setPadding(0, dp(2), 0, dp(3));
        parent.addView(text);
    }

    private void button(LinearLayout parent, String text, Runnable action) {
        MaterialButton button = new MaterialButton(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(MINT);
        button.setBackgroundTintList(ColorStateList.valueOf(0x00202b25));
        button.setCornerRadius(dp(12));
        button.setMinHeight(dp(48));
        button.setOnClickListener(view -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
