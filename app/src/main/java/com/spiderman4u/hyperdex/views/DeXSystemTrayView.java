package com.spiderman4u.hyperdex.views;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.BatteryManager;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.AttributeSet;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.ThemePalette;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

public class DeXSystemTrayView extends LinearLayout {

    private TextView tvTime;
    private TextView tvDate;
    private TextView tvBattery;
    private ImageView ivBattery;
    private ImageView ivWifi;
    private ImageView ivNotification;
    private View vNotifBadge;
    private ImageView ivVolume;
    private ImageView ivScreenshot;
    private View vDesktopStrip;
    private LinearLayout mediaPill;
    private ImageView ivMediaArt;
    private TextView tvMediaTitle;
    private ImageView ivMediaPlayPause;
    private GradientDrawable mediaPillBg;
    private GradientDrawable notifBadgeBg;
    private GradientDrawable desktopStripBg;

    private DeXVectorDrawables.BatteryDrawable batteryDrawable;
    private boolean isReceiverRegistered = false;

    private final SimpleDateFormat timeFormat = new SimpleDateFormat("h:mm a", Locale.getDefault());
    private final SimpleDateFormat dateFormat = new SimpleDateFormat("EEE, MMM d", Locale.getDefault());

    private final BroadcastReceiver systemReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent != null ? intent.getAction() : null;
            if (Intent.ACTION_TIME_TICK.equals(action) || Intent.ACTION_TIME_CHANGED.equals(action) || Intent.ACTION_TIMEZONE_CHANGED.equals(action)) {
                updateClock();
            } else if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
                int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
                int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
                boolean isCharging = (status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL);

                if (level >= 0 && scale > 0) {
                    int percent = (level * 100) / scale;
                    if (tvBattery != null) {
                        tvBattery.setText(percent + "%");
                    }
                    if (batteryDrawable != null) {
                        batteryDrawable.setLevelAndCharging(percent, isCharging);
                    }
                }
            }
        }
    };

    public DeXSystemTrayView(Context context) {
        super(context);
        init(context);
    }

    public DeXSystemTrayView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    private void init(Context context) {
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        setPadding(dp(6), 0, dp(4), 0);

        int iconColor = Color.parseColor("#E1E2E8");
        int btnSize = dp(28);

        // 0. macOS-style Now Playing Media Pill (visible when media session is active)
        mediaPill = createMediaPill(context, iconColor);
        LayoutParams lpMedia = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26));
        lpMedia.setMarginEnd(dp(6));
        addView(mediaPill, lpMedia);

        // 1. Screenshot Quick Capture Icon [ • ]
        ivScreenshot = new ImageView(context);
        ivScreenshot.setPadding(dp(4), dp(4), dp(4), dp(4));
        ivScreenshot.setImageDrawable(DeXVectorDrawables.createScreenshotDrawable(iconColor));
        ivScreenshot.setOnClickListener(v -> {
            animateTapBounce(v);
            DeXNavButtonsView.sendNavAction(context, "screenshot");
        });
        addView(ivScreenshot, new LayoutParams(btnSize, btnSize));

        // 2. Volume Speaker Icon
        ivVolume = new ImageView(context);
        ivVolume.setPadding(dp(4), dp(4), dp(4), dp(4));
        ivVolume.setImageDrawable(DeXVectorDrawables.createVolumeDrawable(iconColor, false));
        ivVolume.setOnClickListener(v -> {
            animateTapBounce(v);
            onQuickSettingsClicked(context, v);
        });
        LayoutParams lpVol = new LayoutParams(btnSize, btnSize);
        lpVol.setMarginStart(dp(2));
        addView(ivVolume, lpVol);

        // 3. Notification Bell Button + Unread Badge
        FrameLayout notifWrapper = new FrameLayout(context);
        notifWrapper.setId(com.spiderman4u.hyperdex.R.id.dex_tray_notification);
        ivNotification = new ImageView(context);
        ivNotification.setPadding(dp(4), dp(4), dp(4), dp(4));
        ivNotification.setImageDrawable(DeXVectorDrawables.createBellDrawable(iconColor));
        notifWrapper.addView(ivNotification, new FrameLayout.LayoutParams(btnSize, btnSize));

        vNotifBadge = new View(context);
        vNotifBadge.setId(com.spiderman4u.hyperdex.R.id.dex_tray_notif_badge);
        notifBadgeBg = new GradientDrawable();
        notifBadgeBg.setShape(GradientDrawable.OVAL);
        notifBadgeBg.setColor(Color.parseColor("#0A84FF"));
        notifBadgeBg.setStroke(dp(1), Color.parseColor("#FF141518"));
        vNotifBadge.setBackground(notifBadgeBg);
        FrameLayout.LayoutParams lpBadge = new FrameLayout.LayoutParams(dp(7), dp(7));
        lpBadge.gravity = Gravity.TOP | Gravity.END;
        lpBadge.topMargin = dp(4);
        lpBadge.rightMargin = dp(4);
        vNotifBadge.setVisibility(DeXNotificationPopup.getCount() > 0 ? View.VISIBLE : View.GONE);
        notifWrapper.addView(vNotifBadge, lpBadge);

        notifWrapper.setOnClickListener(v -> {
            animateTapBounce(v);
            onNotificationClicked(context, v);
        });
        LayoutParams lpNotif = new LayoutParams(btnSize, btnSize);
        lpNotif.setMarginStart(dp(2));
        addView(notifWrapper, lpNotif);

        // 4. Wi-Fi Icon
        ivWifi = new ImageView(context);
        ivWifi.setPadding(dp(4), dp(4), dp(4), dp(4));
        ivWifi.setImageDrawable(DeXVectorDrawables.createWifiDrawable(iconColor));
        ivWifi.setOnClickListener(v -> onQuickSettingsClicked(context, v));
        LayoutParams lpWifi = new LayoutParams(btnSize, btnSize);
        lpWifi.setMarginStart(dp(2));
        addView(ivWifi, lpWifi);

        // 5. Battery Group (Horizontal Pill + Percentage)
        LinearLayout batteryLayout = new LinearLayout(context);
        batteryLayout.setOrientation(HORIZONTAL);
        batteryLayout.setGravity(Gravity.CENTER_VERTICAL);
        batteryLayout.setPadding(dp(4), 0, dp(2), 0);
        batteryLayout.setOnClickListener(v -> onQuickSettingsClicked(context, v));

        ivBattery = new ImageView(context);
        batteryDrawable = new DeXVectorDrawables.BatteryDrawable(iconColor);
        ivBattery.setImageDrawable(batteryDrawable);
        batteryLayout.addView(ivBattery, new LayoutParams(dp(22), dp(13)));

        tvBattery = new TextView(context);
        tvBattery.setTextColor(iconColor);
        tvBattery.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        tvBattery.setTypeface(null, Typeface.BOLD);
        tvBattery.setText("100%");
        tvBattery.setPadding(dp(4), 0, dp(2), 0);
        batteryLayout.addView(tvBattery);

        LayoutParams lpBattery = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        lpBattery.setMarginStart(dp(2));
        addView(batteryLayout, lpBattery);

        // 6. Clock and Date Group (2-line clean DeX typography without font padding clipping)
        LinearLayout clockLayout = new LinearLayout(context);
        clockLayout.setOrientation(VERTICAL);
        clockLayout.setGravity(Gravity.CENTER_VERTICAL | Gravity.END);
        clockLayout.setPadding(dp(6), 0, dp(4), 0);
        clockLayout.setOnClickListener(v -> {
            animateTapBounce(v);
            openClock(context, v);
        });

        tvTime = new TextView(context);
        tvTime.setTextColor(Color.WHITE);
        tvTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvTime.setTypeface(null, Typeface.BOLD);
        tvTime.setIncludeFontPadding(false);
        clockLayout.addView(tvTime);

        tvDate = new TextView(context);
        tvDate.setTextColor(Color.parseColor("#A0A2AA"));
        tvDate.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
        tvDate.setIncludeFontPadding(false);
        LinearLayout.LayoutParams lpDate = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpDate.topMargin = dp(1);
        clockLayout.addView(tvDate, lpDate);

        addView(clockLayout, new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 7. Far right "Show Desktop" touch zone + pill strip
        FrameLayout desktopStripBtn = new FrameLayout(context);
        desktopStripBtn.setPadding(dp(4), 0, dp(3), 0);
        desktopStripBtn.setOnClickListener(v -> {
            animateTapBounce(v);
            DeXNavButtonsView.sendNavAction(context, "minimize_all");
            triggerHome(context);
        });

        vDesktopStrip = new View(context);
        desktopStripBg = new GradientDrawable();
        desktopStripBg.setColor(Color.parseColor("#59FFFFFF"));
        desktopStripBg.setCornerRadius(dp(1.5f));
        vDesktopStrip.setBackground(desktopStripBg);
        FrameLayout.LayoutParams lpPill = new FrameLayout.LayoutParams(dp(2.5f), dp(20));
        lpPill.gravity = Gravity.CENTER;
        desktopStripBtn.addView(vDesktopStrip, lpPill);

        addView(desktopStripBtn, new LayoutParams(dp(12), ViewGroup.LayoutParams.MATCH_PARENT));

        updateResponsiveLayout();
        updateClock();
        applyTheme(context);
        updateMediaWidget();
    }

    public void applyTheme(Context context) {
        if (context == null) return;
        ThemePalette palette = ThemePalette.resolve(context);

        ImageView[] icons = new ImageView[]{ivScreenshot, ivVolume, ivNotification, ivWifi};
        for (ImageView iv : icons) {
            if (iv != null && iv.getDrawable() instanceof DeXVectorDrawables.SvgPathDrawable) {
                ((DeXVectorDrawables.SvgPathDrawable) iv.getDrawable()).setColor(palette.iconPrimary);
            }
        }
        if (batteryDrawable != null) {
            batteryDrawable.setColor(palette.iconPrimary);
        }
        if (tvBattery != null) tvBattery.setTextColor(palette.iconPrimary);
        if (tvTime != null) tvTime.setTextColor(palette.textPrimary);
        if (tvDate != null) tvDate.setTextColor(palette.textSecondary);
        if (notifBadgeBg != null) {
            notifBadgeBg.setColor(palette.accent);
            notifBadgeBg.setStroke(dp(1), palette.badgeStroke);
        }
        if (desktopStripBg != null) {
            desktopStripBg.setColor(palette.stripColor);
        }
        if (mediaPillBg != null) {
            mediaPillBg.setColor(palette.cardBg);
            mediaPillBg.setStroke(dp(1), palette.border);
        }
        if (mediaPill != null && mediaPill.getBackground() instanceof RippleDrawable) {
            ((RippleDrawable) mediaPill.getBackground()).setColor(ColorStateList.valueOf(palette.ripple));
        }
        if (tvMediaTitle != null) {
            tvMediaTitle.setTextColor(palette.textPrimary);
        }
        if (ivMediaPlayPause != null) {
            boolean playing = DeXMediaPopup.getState().playing;
            ivMediaPlayPause.setImageDrawable(playing
                    ? DeXVectorDrawables.createPauseDrawable(palette.textPrimary)
                    : DeXVectorDrawables.createPlayDrawable(palette.iconPrimary));
        }
    }

    private LinearLayout createMediaPill(Context context, int iconColor) {
        LinearLayout pill = new LinearLayout(context);
        pill.setOrientation(HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(dp(5), 0, dp(4), 0);
        pill.setVisibility(View.GONE);

        mediaPillBg = new GradientDrawable();
        mediaPillBg.setColor(Color.parseColor("#2E3834"));
        mediaPillBg.setCornerRadius(dp(13));
        mediaPillBg.setStroke(dp(1), Color.parseColor("#24FFFFFF"));
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(Color.parseColor("#33FFFFFF")), mediaPillBg, null);
        pill.setBackground(ripple);
        pill.setOnClickListener(v -> {
            animateTapBounce(v);
            if (ConfigManager.isFloatingPopupsEnabled(context)) {
                DeXMediaPopup.show(context, v);
            }
        });

        final int artRadius = dp(5);
        ivMediaArt = new ImageView(context);
        ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivMediaArt.setClipToOutline(true);
        ivMediaArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), artRadius);
            }
        });
        GradientDrawable artBg = new GradientDrawable();
        artBg.setColor(Color.parseColor("#2C323E"));
        artBg.setCornerRadius(artRadius);
        ivMediaArt.setBackground(artBg);
        ivMediaArt.setImageDrawable(DeXVectorDrawables.createMusicNoteDrawable(iconColor));
        pill.addView(ivMediaArt, new LayoutParams(dp(18), dp(18)));

        tvMediaTitle = new TextView(context);
        tvMediaTitle.setTextColor(Color.WHITE);
        tvMediaTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvMediaTitle.setTypeface(null, Typeface.BOLD);
        tvMediaTitle.setSingleLine(true);
        tvMediaTitle.setEllipsize(TextUtils.TruncateAt.END);
        tvMediaTitle.setMaxWidth(dp(106));
        tvMediaTitle.setIncludeFontPadding(false);
        LayoutParams lpTitle = new LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTitle.setMarginStart(dp(6));
        lpTitle.setMarginEnd(dp(2));
        pill.addView(tvMediaTitle, lpTitle);

        ivMediaPlayPause = new ImageView(context);
        ivMediaPlayPause.setPadding(dp(3), dp(3), dp(3), dp(3));
        ivMediaPlayPause.setImageDrawable(DeXVectorDrawables.createPlayDrawable(iconColor));
        ivMediaPlayPause.setOnClickListener(v -> {
            animateTapBounce(v);
            DeXMediaPopup.sendCommand(context, "play_pause");
        });
        LayoutParams lpPlay = new LayoutParams(dp(22), dp(22));
        lpPlay.setMarginStart(dp(2));
        pill.addView(ivMediaPlayPause, lpPlay);

        return pill;
    }

    public void updateMediaWidget() {
        post(() -> {
            if (mediaPill == null) return;
            DeXMediaPopup.MediaState state = DeXMediaPopup.getState();
            boolean enabled = ConfigManager.isMediaWidgetEnabled(getContext());
            if (!enabled || !state.active) {
                mediaPill.setVisibility(View.GONE);
                return;
            }
            mediaPill.setVisibility(View.VISIBLE);
            if (tvMediaTitle != null) {
                tvMediaTitle.setText(!TextUtils.isEmpty(state.title) ? state.title : "Now Playing");
            }
            if (ivMediaArt != null) {
                if (state.albumArt != null && !state.albumArt.isRecycled()) {
                    ivMediaArt.setPadding(0, 0, 0, 0);
                    ivMediaArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
                    ivMediaArt.setImageBitmap(state.albumArt);
                } else {
                    Drawable appIcon = null;
                    if (!TextUtils.isEmpty(state.packageName)) {
                        try {
                            appIcon = getContext().getPackageManager().getApplicationIcon(state.packageName);
                        } catch (Throwable ignored) {}
                    }
                    if (appIcon != null) {
                        ivMediaArt.setPadding(dp(1), dp(1), dp(1), dp(1));
                        ivMediaArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        ivMediaArt.setImageDrawable(appIcon);
                    } else {
                        ivMediaArt.setPadding(dp(3), dp(3), dp(3), dp(3));
                        ivMediaArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        ivMediaArt.setImageDrawable(DeXVectorDrawables.createMusicNoteDrawable(Color.parseColor("#E1E2E8")));
                    }
                }
            }
            if (ivMediaPlayPause != null) {
                ThemePalette palette = ThemePalette.resolve(getContext());
                ivMediaPlayPause.setImageDrawable(state.playing
                        ? DeXVectorDrawables.createPauseDrawable(palette.textPrimary)
                        : DeXVectorDrawables.createPlayDrawable(palette.iconPrimary));
            }
        });
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        updateResponsiveLayout();
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void updateResponsiveLayout() {
        boolean isPortrait = getResources().getConfiguration().orientation == android.content.res.Configuration.ORIENTATION_PORTRAIT;
        if (ivScreenshot != null) {
            ivScreenshot.setVisibility(isPortrait ? View.GONE : View.VISIBLE);
        }
        if (ivVolume != null) {
            ivVolume.setVisibility(isPortrait ? View.GONE : View.VISIBLE);
        }
        if (tvDate != null) {
            tvDate.setVisibility(isPortrait ? View.GONE : View.VISIBLE);
        }
        if (tvMediaTitle != null) {
            tvMediaTitle.setVisibility(isPortrait ? View.GONE : View.VISIBLE);
        }
    }

    @Override
    protected void onConfigurationChanged(android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        updateResponsiveLayout();
    }

    private void updateClock() {
        Date now = new Date();
        if (tvTime != null) {
            tvTime.setText(timeFormat.format(now));
        }
        if (tvDate != null) {
            tvDate.setText(dateFormat.format(now));
        }
    }

    public View getNotificationIcon() {
        return ivNotification;
    }

    private void animateTapBounce(View v) {
        if (v == null) return;
        v.animate().cancel();
        v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(80).withEndAction(() ->
                v.animate().scaleX(1.0f).scaleY(1.0f).setDuration(140)
                        .setInterpolator(new OvershootInterpolator(1.6f)).start()
        ).start();
    }

    public void updateNotificationBadge(int count) {
        post(() -> {
            if (vNotifBadge != null) {
                vNotifBadge.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
            }
            if (getParent() instanceof ViewGroup) {
                View dock = ((ViewGroup) getParent()).findViewById(com.spiderman4u.hyperdex.R.id.dex_dock_apps);
                if (dock instanceof DeXDockAppsView) {
                    ((DeXDockAppsView) dock).updateNotificationBadges();
                }
            }
        });
    }

    public void pulseNotificationBell() {
        updateNotificationBadge(DeXNotificationPopup.getCount());
        if (ivNotification == null) return;
        ivNotification.animate()
                .scaleX(1.32f)
                .scaleY(1.32f)
                .setDuration(150)
                .withEndAction(() -> {
                    if (ivNotification != null) {
                        ivNotification.animate()
                                .scaleX(1.0f)
                                .scaleY(1.0f)
                                .setDuration(220)
                                .setInterpolator(new OvershootInterpolator(1.8f))
                                .start();
                    }
                })
                .start();
    }

    private void onNotificationClicked(Context context, View v) {
        if (ConfigManager.isFloatingPopupsEnabled(context)) {
            DeXNotificationPopup.show(context, v, this);
        } else {
            expandNotifications(context);
        }
    }

    private void onQuickSettingsClicked(Context context, View v) {
        if (ConfigManager.isFloatingPopupsEnabled(context)) {
            DeXQuickSettingsPopup.show(context, v);
        } else {
            openWifiSettings(context);
        }
    }

    private void expandNotifications(Context context) {
        try {
            Object sbservice = context.getSystemService("statusbar");
            if (sbservice != null) {
                sbservice.getClass().getMethod("expandNotificationsPanel").invoke(sbservice);
                return;
            }
        } catch (Throwable ignored) {}
        try {
            Runtime.getRuntime().exec(new String[]{"su", "-c", "cmd statusbar expand-notifications"});
        } catch (Throwable ignored) {}
    }

    private void openWifiSettings(Context context) {
        try {
            Intent intent = new Intent(Settings.ACTION_WIFI_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable ignored) {}
    }

    private void openClock(Context context, View anchorView) {
        DeXClockPopup.show(context, anchorView);
    }

    private void triggerScreenshot(Context context) {
        try {
            Runtime.getRuntime().exec(new String[]{"su", "-c", "input keyevent 120"}); // KEYCODE_SYSRQ (Take Screenshot)
        } catch (Throwable t) {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "screencap -p /sdcard/Pictures/Screenshots/Screenshot_$(date +%Y%m%d_%H%M%S).png"});
            } catch (Throwable ignored) {}
        }
    }

    private void triggerHome(Context context) {
        try {
            Intent intent = new Intent(Intent.ACTION_MAIN);
            intent.addCategory(Intent.CATEGORY_HOME);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(intent);
        } catch (Throwable t) {
            try {
                Runtime.getRuntime().exec(new String[]{"su", "-c", "input keyevent KEYCODE_HOME"});
            } catch (Throwable ignored) {}
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!isReceiverRegistered && getContext() != null) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(Intent.ACTION_TIME_TICK);
            filter.addAction(Intent.ACTION_TIME_CHANGED);
            filter.addAction(Intent.ACTION_TIMEZONE_CHANGED);
            filter.addAction(Intent.ACTION_BATTERY_CHANGED);
            getContext().registerReceiver(systemReceiver, filter);
            isReceiverRegistered = true;
            updateClock();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (isReceiverRegistered && getContext() != null) {
            try {
                getContext().unregisterReceiver(systemReceiver);
            } catch (Throwable ignored) {}
            isReceiverRegistered = false;
        }
    }

    private int dp(float val) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, val, getResources().getDisplayMetrics());
    }
}
