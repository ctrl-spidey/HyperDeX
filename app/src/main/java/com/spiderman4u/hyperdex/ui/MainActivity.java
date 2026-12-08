package com.spiderman4u.hyperdex.ui;

import android.os.Bundle;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.pm.ShortcutInfo;
import android.content.pm.ShortcutManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.Icon;
import android.graphics.drawable.RippleDrawable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AppCompatDelegate;

import com.google.android.material.button.MaterialButton;
import com.google.android.material.materialswitch.MaterialSwitch;
import com.spiderman4u.hyperdex.R;
import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.Constants;
import com.spiderman4u.hyperdex.views.DeXVectorDrawables;

public class MainActivity extends AppCompatActivity {

    private TextView tvModeTitle;
    private TextView tvModeDesc;
    private MaterialSwitch switchMainMode;
    private MaterialSwitch switchStartMenu;
    private MaterialSwitch switchNavButtons;
    private MaterialSwitch switchSearchButton;
    private MaterialSwitch switchFloatingPopups;
    private MaterialSwitch switchMediaWidget;
    private MaterialSwitch switchWindowControls;

    private TextView tvTaskbarHeightVal;
    private SeekBar seekTaskbarHeight;
    private TextView tvIconSizeVal;
    private SeekBar seekIconSize;
    private TextView tvIconSpacingVal;
    private SeekBar seekIconSpacing;
    private TextView tvTaskbarOpacityVal;
    private SeekBar seekTaskbarOpacity;
    private TextView tvTaskbarOffsetVal;
    private SeekBar seekTaskbarOffset;
    private TextView tvTaskbarRadiusVal;
    private SeekBar seekTaskbarRadius;
    private LinearLayout layoutThemeModes;
    private LinearLayout layoutAccentSwatches;
    private LinearLayout layoutSurfaceSwatches;
    private MaterialButton btnResetDefaults;

    private MaterialButton btnRestart;

    private static final int[] ACCENT_PRESETS = new int[]{
            0xFFABD9A7, // Sage Mint (Default)
            0xFF0A84FF, // DeX Blue
            0xFF6C7BFF, // Hyper Indigo
            0xFF38D4C2, // Teal
            0xFFFFB347, // Amber Gold
            0xFFFF6B6B, // Coral Red
            0xFFB57BFF, // Violet
            0xFFFF6CA8  // Rose Pink
    };

    private static final int[] SURFACE_PRESETS = new int[]{
            0xFF202825, // Forest Glass (Default)
            0xFF121418, // Obsidian
            0xFF161D2C, // Midnight Navy
            0xFF242228, // Warm Slate
            0xFF152822, // Deep Emerald
            0xFF261E1B  // Espresso
    };

    private static final int MIN_TASKBAR_HEIGHT = 36;
    private static final int MAX_TASKBAR_HEIGHT = 60;
    private static final int MIN_ICON_SIZE = 24;
    private static final int MAX_ICON_SIZE = 44;
    private static final int MIN_ICON_SPACING = 2;
    private static final int MAX_ICON_SPACING = 16;
    private static final int MIN_OPACITY = 40;
    private static final int MAX_OPACITY = 100;
    private static final int MIN_BOTTOM_OFFSET = -8;
    private static final int MAX_BOTTOM_OFFSET = 32;
    private static final int MIN_RADIUS = 0;
    private static final int MAX_RADIUS = 24;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        SharedPreferences uiPrefs = getSharedPreferences("hyperdex_app_ui", MODE_PRIVATE);
        boolean appDark = uiPrefs.getBoolean("app_dark_mode", false);
        AppCompatDelegate.setDefaultNightMode(appDark
                ? AppCompatDelegate.MODE_NIGHT_YES
                : AppCompatDelegate.MODE_NIGHT_NO);

        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        setupAppThemeToggle(uiPrefs);

        tvModeTitle = findViewById(R.id.tv_mode_title);
        tvModeDesc = findViewById(R.id.tv_mode_desc);

        switchMainMode = findViewById(R.id.switch_main_mode);
        switchStartMenu = findViewById(R.id.switch_start_menu);
        switchNavButtons = findViewById(R.id.switch_nav_buttons);
        switchSearchButton = findViewById(R.id.switch_search_button);
        switchFloatingPopups = findViewById(R.id.switch_floating_popups);
        switchMediaWidget = findViewById(R.id.switch_media_widget);
        switchWindowControls = findViewById(R.id.switch_window_controls);

        tvTaskbarHeightVal = findViewById(R.id.tv_taskbar_height_val);
        seekTaskbarHeight = findViewById(R.id.seek_taskbar_height);
        tvIconSizeVal = findViewById(R.id.tv_icon_size_val);
        seekIconSize = findViewById(R.id.seek_icon_size);
        tvIconSpacingVal = findViewById(R.id.tv_icon_spacing_val);
        seekIconSpacing = findViewById(R.id.seek_icon_spacing);
        tvTaskbarOpacityVal = findViewById(R.id.tv_taskbar_opacity_val);
        seekTaskbarOpacity = findViewById(R.id.seek_taskbar_opacity);
        tvTaskbarOffsetVal = findViewById(R.id.tv_taskbar_offset_val);
        seekTaskbarOffset = findViewById(R.id.seek_taskbar_offset);
        tvTaskbarRadiusVal = findViewById(R.id.tv_taskbar_radius_val);
        seekTaskbarRadius = findViewById(R.id.seek_taskbar_radius);
        layoutThemeModes = findViewById(R.id.layout_theme_modes);
        layoutAccentSwatches = findViewById(R.id.layout_accent_swatches);
        layoutSurfaceSwatches = findViewById(R.id.layout_surface_swatches);
        btnResetDefaults = findViewById(R.id.btn_reset_defaults);

        btnRestart = findViewById(R.id.btn_restart);
        TextView tvFooterCredit = findViewById(R.id.tv_footer_credit);
        if (tvFooterCredit != null) {
            tvFooterCredit.setText(getString(R.string.footer_credit, getCurrentVersionName()));
        }

        seekTaskbarHeight.setMax(MAX_TASKBAR_HEIGHT - MIN_TASKBAR_HEIGHT);
        seekIconSize.setMax(MAX_ICON_SIZE - MIN_ICON_SIZE);
        seekIconSpacing.setMax(MAX_ICON_SPACING - MIN_ICON_SPACING);
        seekTaskbarOpacity.setMax(MAX_OPACITY - MIN_OPACITY);
        seekTaskbarOffset.setMax(MAX_BOTTOM_OFFSET - MIN_BOTTOM_OFFSET);
        seekTaskbarRadius.setMax(MAX_RADIUS - MIN_RADIUS);

        loadPreferences();
        setupListeners();

        ReleaseUpdates updates = new ReleaseUpdates(this, getCurrentVersionName());
        findViewById(R.id.btn_check_updates).setOnClickListener(view -> updates.check(true));
        findViewById(R.id.btn_pin_home).setOnClickListener(view -> pinHomeShortcut());
        findViewById(R.id.btn_compatibility).setOnClickListener(view ->
                startActivity(new Intent(this, CompatibilityActivity.class)));
        findViewById(R.id.btn_window_prefs).setOnClickListener(view -> showWindowPrefsDialog());
        if (savedInstanceState == null) {
            android.content.SharedPreferences onboarding = getSharedPreferences("onboarding", MODE_PRIVATE);
            if (!onboarding.getBoolean("openedCompatibility", false)) {
                onboarding.edit().putBoolean("openedCompatibility", true).apply();
                startActivity(new Intent(this, CompatibilityActivity.class));
            } else {
                updates.check(false);
            }
        }
    }

    private void pinHomeShortcut() {
        ShortcutManager shortcuts = getSystemService(ShortcutManager.class);
        if (shortcuts != null && shortcuts.isRequestPinShortcutSupported()) {
            ShortcutInfo shortcut = new ShortcutInfo.Builder(this, "hyperdex-settings")
                    .setShortLabel(getString(R.string.app_name))
                    .setIcon(Icon.createWithResource(this, R.drawable.ic_hyperdex_logo))
                    .setIntent(new Intent(this, MainActivity.class).setAction(Intent.ACTION_VIEW))
                    .build();
            if (shortcuts.requestPinShortcut(shortcut, null)) return;
        }
        Toast.makeText(this, "This launcher cannot pin a shortcut in the current mode.",
                Toast.LENGTH_LONG).show();
    }

    private void loadPreferences() {
        boolean isDeX = ConfigManager.isDeXModeEnabled(this);
        switchMainMode.setChecked(isDeX);
        updateModeText(isDeX);

        switchStartMenu.setChecked(ConfigManager.isStartMenuEnabled(this));
        switchNavButtons.setChecked(ConfigManager.isShowNavButtons(this));
        switchSearchButton.setChecked(ConfigManager.isShowSearchButton(this));
        switchFloatingPopups.setChecked(ConfigManager.isFloatingPopupsEnabled(this));
        switchMediaWidget.setChecked(ConfigManager.isMediaWidgetEnabled(this));
        switchWindowControls.setChecked(ConfigManager.isClassicWindowControlsEnabled(this));

        // Load Sliders
        int height = ConfigManager.getTaskbarHeight(this);
        seekTaskbarHeight.setProgress(Math.max(0, height - MIN_TASKBAR_HEIGHT));
        tvTaskbarHeightVal.setText(height + " dp");

        int iconSize = ConfigManager.getIconSize(this);
        seekIconSize.setProgress(Math.max(0, iconSize - MIN_ICON_SIZE));
        tvIconSizeVal.setText(iconSize + " dp");

        int spacing = ConfigManager.getIconSpacing(this);
        seekIconSpacing.setProgress(Math.max(0, spacing - MIN_ICON_SPACING));
        tvIconSpacingVal.setText(spacing + " dp");

        int opacity = ConfigManager.getTaskbarOpacity(this);
        seekTaskbarOpacity.setProgress(Math.max(0, opacity - MIN_OPACITY));
        tvTaskbarOpacityVal.setText(opacity + "%");

        int offset = ConfigManager.getTaskbarBottomOffset(this);
        seekTaskbarOffset.setProgress(Math.max(0, Math.min(MAX_BOTTOM_OFFSET - MIN_BOTTOM_OFFSET, offset - MIN_BOTTOM_OFFSET)));
        tvTaskbarOffsetVal.setText(formatOffsetText(offset));

        int radius = ConfigManager.getTaskbarRadius(this);
        seekTaskbarRadius.setProgress(Math.max(0, Math.min(MAX_RADIUS - MIN_RADIUS, radius - MIN_RADIUS)));
        tvTaskbarRadiusVal.setText(radius + " dp");

        renderThemeControls();

        updateSubSwitchesEnabled(isDeX);
    }

    private void setupListeners() {
        switchMainMode.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setDeXModeEnabled(this, isChecked);
            updateModeText(isChecked);
            updateSubSwitchesEnabled(isChecked);
            Toast.makeText(this, "DeX Mode " + (isChecked ? "Enabled" : "Disabled") + " • @spideyHyperOS", Toast.LENGTH_SHORT).show();
        });

        switchStartMenu.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_START_MENU, isChecked);
        });

        switchNavButtons.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_SHOW_NAV_BUTTONS, isChecked);
        });

        switchSearchButton.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_SHOW_SEARCH_BUTTON, isChecked);
        });

        switchFloatingPopups.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_FLOATING_POPUPS, isChecked);
        });

        switchMediaWidget.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_MEDIA_WIDGET, isChecked);
        });

        switchWindowControls.setOnCheckedChangeListener((btn, isChecked) -> {
            ConfigManager.setBoolean(this, Constants.PREF_WINDOW_CONTROLS, isChecked);
        });

        // Sliders Listeners
        seekTaskbarHeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = MIN_TASKBAR_HEIGHT + progress;
                tvTaskbarHeightVal.setText(val + " dp");
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_TASKBAR_HEIGHT, val);
                }
                int maxAllowedIcon = Math.max(MIN_ICON_SIZE, val - 8);
                seekIconSize.setMax(Math.max(1, maxAllowedIcon - MIN_ICON_SIZE));
                int currentIcon = ConfigManager.getIconSize(MainActivity.this);
                if (currentIcon > maxAllowedIcon) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_ICON_SIZE, maxAllowedIcon);
                    seekIconSize.setProgress(maxAllowedIcon - MIN_ICON_SIZE);
                    tvIconSizeVal.setText(maxAllowedIcon + " dp");
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekIconSize.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int currentH = ConfigManager.getTaskbarHeight(MainActivity.this);
                int maxAllowedIcon = Math.max(MIN_ICON_SIZE, currentH - 8);
                int val = Math.min(maxAllowedIcon, MIN_ICON_SIZE + progress);
                tvIconSizeVal.setText(val + " dp");
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_ICON_SIZE, val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekIconSpacing.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = MIN_ICON_SPACING + progress;
                tvIconSpacingVal.setText(val + " dp");
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_ICON_SPACING, val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekTaskbarOpacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = MIN_OPACITY + progress;
                tvTaskbarOpacityVal.setText(val + "%");
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_TASKBAR_OPACITY, val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekTaskbarOffset.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = MIN_BOTTOM_OFFSET + progress;
                tvTaskbarOffsetVal.setText(formatOffsetText(val));
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_TASKBAR_BOTTOM_OFFSET, val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        seekTaskbarRadius.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int val = MIN_RADIUS + progress;
                tvTaskbarRadiusVal.setText(val + " dp");
                if (fromUser) {
                    ConfigManager.setInt(MainActivity.this, Constants.PREF_TASKBAR_RADIUS, val);
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        btnResetDefaults.setOnClickListener(v -> {
            ConfigManager.resetTaskbarDefaults(this);
            loadPreferences();
            Toast.makeText(this, R.string.toast_reset_defaults, Toast.LENGTH_SHORT).show();
        });

        btnRestart.setOnClickListener(v -> restartLauncher());
    }

    private void updateModeText(boolean isDeX) {
        if (isDeX) {
            tvModeTitle.setText(R.string.title_active_mode);
            tvModeDesc.setText(R.string.desc_mode_dex);
        } else {
            tvModeTitle.setText("Workstation");
            tvModeDesc.setText(R.string.desc_mode_workstation);
        }
    }

    private void updateSubSwitchesEnabled(boolean enabled) {
        switchStartMenu.setEnabled(enabled);
        switchNavButtons.setEnabled(enabled);
        switchSearchButton.setEnabled(enabled);
        switchFloatingPopups.setEnabled(enabled);
        switchMediaWidget.setEnabled(enabled);
        switchWindowControls.setEnabled(enabled);
        seekTaskbarHeight.setEnabled(enabled);
        seekIconSize.setEnabled(enabled);
        seekIconSpacing.setEnabled(enabled);
        seekTaskbarOpacity.setEnabled(enabled);
        seekTaskbarOffset.setEnabled(enabled);
        seekTaskbarRadius.setEnabled(enabled);
        setGroupEnabled(layoutThemeModes, enabled);
        setGroupEnabled(layoutAccentSwatches, enabled);
        setGroupEnabled(layoutSurfaceSwatches, enabled);
        btnResetDefaults.setEnabled(enabled);
    }

    private void setGroupEnabled(LinearLayout group, boolean enabled) {
        if (group == null) return;
        group.setAlpha(enabled ? 1f : 0.45f);
        for (int i = 0; i < group.getChildCount(); i++) {
            group.getChildAt(i).setEnabled(enabled);
        }
    }

    private void renderThemeControls() {
        renderThemeModePills();
        renderSwatchRow(layoutAccentSwatches, ACCENT_PRESETS, ConfigManager.getAccentColor(this), color -> {
            ConfigManager.setInt(this, Constants.PREF_ACCENT_COLOR, color);
            renderThemeControls();
        });
        renderSwatchRow(layoutSurfaceSwatches, SURFACE_PRESETS, ConfigManager.getSurfaceColor(this), color -> {
            ConfigManager.setInt(this, Constants.PREF_SURFACE_COLOR, color);
            renderThemeControls();
        });
    }

    private boolean isAppNightActive() {
        int night = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }

    private void setupAppThemeToggle(SharedPreferences uiPrefs) {
        ImageView btnAppTheme = findViewById(R.id.btn_app_theme);
        if (btnAppTheme == null) return;

        boolean dark = isAppNightActive();
        btnAppTheme.setImageDrawable(dark
                ? DeXVectorDrawables.createBrightnessDrawable(Color.parseColor("#EDF4F0"))
                : DeXVectorDrawables.createDarkModeDrawable(Color.parseColor("#262820")));

        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(Color.parseColor(dark ? "#1C2A24" : "#EAE7DB"));
        circle.setStroke(dp(1), Color.parseColor(dark ? "#2B3B33" : "#CAC8BC"));
        RippleDrawable ripple = new RippleDrawable(
                ColorStateList.valueOf(Color.parseColor(dark ? "#28FFFFFF" : "#20000000")),
                circle, null);
        btnAppTheme.setBackground(ripple);

        btnAppTheme.setOnClickListener(v -> {
            boolean nextDark = !isAppNightActive();
            uiPrefs.edit().putBoolean("app_dark_mode", nextDark).apply();
            AppCompatDelegate.setDefaultNightMode(nextDark
                    ? AppCompatDelegate.MODE_NIGHT_YES
                    : AppCompatDelegate.MODE_NIGHT_NO);
        });
    }

    private void renderThemeModePills() {
        if (layoutThemeModes == null) return;
        layoutThemeModes.removeAllViews();
        int currentMode = ConfigManager.getThemeMode(this);
        boolean appDark = isAppNightActive();
        String[] labels = new String[]{"Dark", "Light", "Auto"};
        int[] modes = new int[]{Constants.THEME_MODE_DARK, Constants.THEME_MODE_LIGHT, Constants.THEME_MODE_AUTO};

        for (int i = 0; i < modes.length; i++) {
            final int mode = modes[i];
            boolean selected = (mode == currentMode);
            TextView pill = new TextView(this);
            pill.setText(labels[i]);
            pill.setGravity(Gravity.CENTER);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            pill.setTypeface(null, selected ? Typeface.BOLD : Typeface.NORMAL);
            if (selected) {
                pill.setTextColor(appDark ? Color.parseColor("#0F2418") : Color.WHITE);
            } else {
                pill.setTextColor(Color.parseColor(appDark ? "#D6E3DC" : "#354133"));
            }

            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(dp(14));
            if (selected) {
                bg.setColor(Color.parseColor(appDark ? "#8FD4A4" : "#405A3D"));
            } else {
                bg.setColor(Color.parseColor(appDark ? "#1C2A24" : "#EAE7DB"));
                bg.setStroke(dp(1), Color.parseColor(appDark ? "#2B3B33" : "#CAC8BC"));
            }
            pill.setBackground(bg);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) lp.setMarginStart(dp(8));
            pill.setOnClickListener(v -> {
                ConfigManager.setInt(this, Constants.PREF_THEME_MODE, mode);
                renderThemeModePills();
            });
            layoutThemeModes.addView(pill, lp);
        }
    }

    private interface OnColorPick {
        void onPick(int color);
    }

    private void renderSwatchRow(LinearLayout container, int[] colors, int selectedColor, OnColorPick listener) {
        if (container == null) return;
        container.removeAllViews();
        int normSelected = selectedColor | 0xFF000000;

        for (int i = 0; i < colors.length; i++) {
            final int color = colors[i] | 0xFF000000;
            boolean isSelected = (color == normSelected);

            FrameLayout ring = new FrameLayout(this);
            GradientDrawable ringBg = new GradientDrawable();
            ringBg.setShape(GradientDrawable.OVAL);
            ringBg.setColor(Color.TRANSPARENT);
            boolean appDark = isAppNightActive();
            if (isSelected) {
                ringBg.setStroke(dp(2.5f), Color.parseColor(appDark ? "#8FD4A4" : "#405A3D"));
            } else {
                ringBg.setStroke(dp(1), Color.parseColor(appDark ? "#33FFFFFF" : "#28000000"));
            }
            ring.setBackground(ringBg);

            View dot = new View(this);
            GradientDrawable dotBg = new GradientDrawable();
            dotBg.setShape(GradientDrawable.OVAL);
            dotBg.setColor(color);
            dotBg.setStroke(dp(1), Color.parseColor(appDark ? "#33FFFFFF" : "#22000000"));
            dot.setBackground(dotBg);

            FrameLayout.LayoutParams lpDot = new FrameLayout.LayoutParams(dp(32), dp(32));
            lpDot.gravity = Gravity.CENTER;
            ring.addView(dot, lpDot);

            LinearLayout.LayoutParams lpRing = new LinearLayout.LayoutParams(dp(42), dp(42));
            if (i > 0) lpRing.setMarginStart(dp(10));
            ring.setOnClickListener(v -> listener.onPick(color));
            container.addView(ring, lpRing);
        }
    }

    private int dp(float val) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics()
        ));
    }

    private static class AppEntry {
        final String pkg;
        final String label;
        final Drawable icon;

        AppEntry(String pkg, String label, Drawable icon) {
            this.pkg = pkg;
            this.label = label;
            this.icon = icon;
        }
    }

    private void showWindowPrefsDialog() {
        final boolean dark = isAppNightActive();
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(18), dp(12), dp(18), dp(8));

        EditText searchInput = new EditText(this);
        searchInput.setHint("Search apps...");
        searchInput.setSingleLine(true);
        searchInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchInput.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable searchBg = new GradientDrawable();
        searchBg.setCornerRadius(dp(10));
        searchBg.setColor(Color.parseColor(dark ? "#1C2A24" : "#EAE7DB"));
        searchBg.setStroke(dp(1), Color.parseColor(dark ? "#2B3B33" : "#CAC8BC"));
        searchInput.setBackground(searchBg);
        container.addView(searchInput, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView tvLoading = new TextView(this);
        tvLoading.setText("Loading installed apps...");
        tvLoading.setPadding(0, dp(16), 0, dp(8));
        tvLoading.setGravity(Gravity.CENTER);
        container.addView(tvLoading);

        ListView listView = new ListView(this);
        listView.setDividerHeight(dp(1));
        listView.setVisibility(View.GONE);
        LinearLayout.LayoutParams lpList = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(360));
        lpList.topMargin = dp(10);
        container.addView(listView, lpList);

        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle("Per-app window launch rules")
                .setView(container)
                .setNegativeButton("Close", null)
                .create();
        dialog.show();

        final java.util.List<AppEntry> allApps = new java.util.ArrayList<>();
        final java.util.List<AppEntry> filteredApps = new java.util.ArrayList<>();
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return filteredApps.size(); }
            @Override public AppEntry getItem(int position) { return filteredApps.get(position); }
            @Override public long getItemId(int position) { return position; }

            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                LinearLayout row;
                ImageView iv;
                TextView tvName;
                TextView tvRule;
                if (convertView instanceof LinearLayout) {
                    row = (LinearLayout) convertView;
                    iv = (ImageView) row.getChildAt(0);
                    LinearLayout col = (LinearLayout) row.getChildAt(1);
                    tvName = (TextView) col.getChildAt(0);
                    tvRule = (TextView) col.getChildAt(1);
                } else {
                    row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(4), dp(10), dp(4), dp(10));

                    iv = new ImageView(MainActivity.this);
                    row.addView(iv, new LinearLayout.LayoutParams(dp(34), dp(34)));

                    LinearLayout col = new LinearLayout(MainActivity.this);
                    col.setOrientation(LinearLayout.VERTICAL);
                    LinearLayout.LayoutParams lpCol = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                    lpCol.setMarginStart(dp(12));

                    tvName = new TextView(MainActivity.this);
                    tvName.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    tvName.setTypeface(null, Typeface.BOLD);
                    tvName.setSingleLine(true);
                    col.addView(tvName);

                    tvRule = new TextView(MainActivity.this);
                    tvRule.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    col.addView(tvRule);

                    row.addView(col, lpCol);
                }

                AppEntry entry = getItem(position);
                iv.setImageDrawable(entry.icon);
                tvName.setText(entry.label);

                ConfigManager.AppWindowPref pref = ConfigManager.getAppWindowPref(MainActivity.this, entry.pkg);
                int mode = pref != null ? pref.mode : Constants.WINDOW_PREF_DEFAULT;
                String label = ConfigManager.getWindowPrefLabel(mode);
                if (mode == Constants.WINDOW_PREF_SAVED_SIZE && pref != null && pref.hasBounds()) {
                    label += " (" + pref.toRect().width() + "×" + pref.toRect().height() + ")";
                }
                tvRule.setText(label);
                if (mode != Constants.WINDOW_PREF_DEFAULT) {
                    tvRule.setTextColor(Color.parseColor(dark ? "#8FD4A4" : "#405A3D"));
                    tvRule.setTypeface(null, Typeface.BOLD);
                } else {
                    tvRule.setTextColor(Color.parseColor(dark ? "#8EA298" : "#687065"));
                    tvRule.setTypeface(null, Typeface.NORMAL);
                }
                return row;
            }
        };
        listView.setAdapter(adapter);

        Runnable applyFilter = () -> {
            String q = searchInput.getText() != null ? searchInput.getText().toString().trim().toLowerCase(java.util.Locale.ROOT) : "";
            java.util.Map<String, ConfigManager.AppWindowPref> currentPrefs = ConfigManager.getAllAppWindowPrefs(MainActivity.this);
            filteredApps.clear();
            for (AppEntry e : allApps) {
                if (q.isEmpty() || e.label.toLowerCase(java.util.Locale.ROOT).contains(q)
                        || e.pkg.toLowerCase(java.util.Locale.ROOT).contains(q)) {
                    filteredApps.add(e);
                }
            }
            java.util.Collections.sort(filteredApps, (a, b) -> {
                ConfigManager.AppWindowPref pa = currentPrefs.get(a.pkg);
                ConfigManager.AppWindowPref pb = currentPrefs.get(b.pkg);
                boolean ca = pa != null && pa.mode != Constants.WINDOW_PREF_DEFAULT;
                boolean cb = pb != null && pb.mode != Constants.WINDOW_PREF_DEFAULT;
                if (ca != cb) return ca ? -1 : 1;
                return a.label.compareToIgnoreCase(b.label);
            });
            adapter.notifyDataSetChanged();
        };

        searchInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilter.run(); }
            @Override public void afterTextChanged(Editable s) {}
        });

        listView.setOnItemClickListener((parent, view, position, id) -> {
            AppEntry entry = filteredApps.get(position);
            String[] options = new String[]{
                    "Default (HyperOS)",
                    "Always Maximized",
                    "Always Freeform",
                    "Saved Window Size"
            };
            ConfigManager.AppWindowPref cur = ConfigManager.getAppWindowPref(MainActivity.this, entry.pkg);
            int checked = cur != null ? cur.mode : 0;
            new AlertDialog.Builder(MainActivity.this)
                    .setTitle(entry.label)
                    .setSingleChoiceItems(options, checked, (d, which) -> {
                        ConfigManager.setAppWindowMode(MainActivity.this, entry.pkg, which);
                        d.dismiss();
                        applyFilter.run();
                    })
                    .setNegativeButton("Cancel", null)
                    .show();
        });

        java.util.concurrent.Executors.newSingleThreadExecutor().execute(() -> {
            PackageManager pm = getPackageManager();
            Intent mainIntent = new Intent(Intent.ACTION_MAIN, null);
            mainIntent.addCategory(Intent.CATEGORY_LAUNCHER);
            java.util.List<ResolveInfo> list = pm.queryIntentActivities(mainIntent, 0);
            java.util.Map<String, AppEntry> dedup = new java.util.HashMap<>();
            if (list != null) {
                for (ResolveInfo ri : list) {
                    if (ri.activityInfo == null) continue;
                    String pkg = ri.activityInfo.packageName;
                    if (dedup.containsKey(pkg) || Constants.isLauncherPackage(pkg)) continue;
                    String label = ri.loadLabel(pm).toString();
                    Drawable icon = ri.loadIcon(pm);
                    dedup.put(pkg, new AppEntry(pkg, label, icon));
                }
            }
            allApps.addAll(dedup.values());
            runOnUiThread(() -> {
                if (dialog.isShowing()) {
                    tvLoading.setVisibility(View.GONE);
                    listView.setVisibility(View.VISIBLE);
                    applyFilter.run();
                }
            });
        });
    }

    private String formatOffsetText(int offsetDp) {
        if (offsetDp == 0) return "0 dp (Flush)";
        return (offsetDp > 0 ? "+" : "") + offsetDp + " dp";
    }

    private String getCurrentVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable ignored) {
            return Constants.APP_VERSION_NAME;
        }
    }

    private void restartLauncher() {
        Toast.makeText(this, getString(R.string.toast_restarted, getCurrentVersionName()), Toast.LENGTH_LONG).show();

        new Thread(() -> {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "pkill -f com.miui.home; pkill -f com.mi.android.globallauncher"});
            } catch (Throwable ignored) {}
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "pkill -f com.android.systemui"});
            } catch (Throwable ignored) {}
        }).start();
    }
}
