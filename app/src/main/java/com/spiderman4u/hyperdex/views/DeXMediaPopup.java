package com.spiderman4u.hyperdex.views;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.SeekBar;
import android.widget.TextView;

import com.spiderman4u.hyperdex.config.ConfigManager;
import com.spiderman4u.hyperdex.config.Constants;
import com.spiderman4u.hyperdex.config.ThemePalette;

import java.util.Locale;

/**
 * macOS-style Now Playing media popover and shared media state holder.
 */
public class DeXMediaPopup {

    public static class MediaState {
        public boolean active = false;
        public String packageName = "";
        public String title = "";
        public String artist = "";
        public boolean playing = false;
        public long durationMs = 0L;
        public long positionMs = 0L;
        public float speed = 1.0f;
        public long updateTimeMs = 0L;
        public Bitmap albumArt = null;

        public long getCurrentPositionMs() {
            long pos = positionMs;
            if (playing && updateTimeMs > 0L) {
                long delta = Math.max(0L, SystemClock.elapsedRealtime() - updateTimeMs);
                float rate = speed > 0f ? speed : 1.0f;
                pos += (long) (delta * rate);
            }
            if (pos < 0L) pos = 0L;
            if (durationMs > 0L && pos > durationMs) pos = durationMs;
            return pos;
        }
    }

    private static final MediaState sState = new MediaState();
    private static PopupWindow sCurrentPopup = null;
    private static ActivePopupViews sActiveViews = null;

    private static class ActivePopupViews {
        Context context;
        ImageView ivArt;
        TextView tvTitle;
        TextView tvArtist;
        TextView tvAppBadge;
        SeekBar seekBar;
        TextView tvElapsed;
        TextView tvDuration;
        ImageView ivPlayPause;
        Handler handler;
        Runnable ticker;
        boolean userScrubbing = false;
    }

    public static MediaState getState() {
        return sState;
    }

    public static void updateFromIntent(Intent intent) {
        if (intent == null) return;
        boolean active = intent.getBooleanExtra("active", false);
        sState.active = active;
        if (!active) {
            sState.packageName = "";
            sState.title = "";
            sState.artist = "";
            sState.playing = false;
            sState.durationMs = 0L;
            sState.positionMs = 0L;
            sState.updateTimeMs = 0L;
            sState.albumArt = null;
            dismiss();
            return;
        }

        sState.packageName = safeStr(intent.getStringExtra("pkg"));
        sState.title = safeStr(intent.getStringExtra("title"));
        sState.artist = safeStr(intent.getStringExtra("artist"));
        sState.playing = intent.getBooleanExtra("playing", false);
        sState.durationMs = Math.max(0L, intent.getLongExtra("duration", 0L));
        sState.positionMs = Math.max(0L, intent.getLongExtra("position", 0L));
        sState.speed = intent.getFloatExtra("speed", 1.0f);
        sState.updateTimeMs = intent.getLongExtra("update_time", SystemClock.elapsedRealtime());

        if (intent.getBooleanExtra("clear_art", false)) {
            sState.albumArt = null;
        } else {
            byte[] artBytes = intent.getByteArrayExtra("art_bytes");
            if (artBytes != null && artBytes.length > 0) {
                try {
                    sState.albumArt = BitmapFactory.decodeByteArray(artBytes, 0, artBytes.length);
                } catch (Throwable ignored) {}
            }
        }

        bindActivePopupViews();
    }

    public static void sendCommand(Context context, String cmd) {
        if (context == null || TextUtils.isEmpty(cmd)) return;
        try {
            Intent intent = new Intent(Constants.ACTION_MEDIA_COMMAND);
            intent.setPackage(Constants.PKG_SYSTEMUI);
            intent.putExtra("cmd", cmd);
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    public static void sendSeekCommand(Context context, long posMs) {
        if (context == null) return;
        try {
            Intent intent = new Intent(Constants.ACTION_MEDIA_COMMAND);
            intent.setPackage(Constants.PKG_SYSTEMUI);
            intent.putExtra("cmd", "seek");
            intent.putExtra("seek_pos", Math.max(0L, posMs));
            context.sendBroadcast(intent);
        } catch (Throwable ignored) {}
    }

    public static void show(Context context, View anchorView) {
        if (sCurrentPopup != null && sCurrentPopup.isShowing()) {
            dismiss();
            return;
        }
        if (!sState.active) return;

        DeXQuickSettingsPopup.dismiss();
        DeXNotificationPopup.dismiss();
        DeXClockPopup.dismiss();

        ThemePalette palette = ThemePalette.resolve(context);
        int width = Math.min(dp(context, 316), anchorView.getRootView().getWidth() - dp(context, 24));
        if (width <= 0) return;

        LinearLayout root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(context, 16), dp(context, 16), dp(context, 16), dp(context, 14));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(palette.popupBg);
        bg.setCornerRadius(dp(context, palette.popupRadiusDp));
        bg.setStroke(dp(context, 1), palette.border);
        root.setBackground(bg);

        ActivePopupViews views = new ActivePopupViews();
        views.context = context;
        views.handler = new Handler(Looper.getMainLooper());

        // 1. Track Info Row (Album Art + App Chip + Title/Artist)
        LinearLayout topRow = new LinearLayout(context);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);

        final int artRadius = dp(context, 12);
        ImageView ivArt = new ImageView(context);
        ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
        ivArt.setClipToOutline(true);
        ivArt.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), artRadius);
            }
        });
        GradientDrawable artFallbackBg = new GradientDrawable();
        artFallbackBg.setColor(palette.cardBg);
        artFallbackBg.setCornerRadius(artRadius);
        ivArt.setBackground(artFallbackBg);
        topRow.addView(ivArt, new LinearLayout.LayoutParams(dp(context, 60), dp(context, 60)));
        views.ivArt = ivArt;

        LinearLayout metaCol = new LinearLayout(context);
        metaCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lpMeta = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lpMeta.setMarginStart(dp(context, 14));

        TextView tvAppBadge = new TextView(context);
        tvAppBadge.setTextColor(palette.textSecondary);
        tvAppBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
        tvAppBadge.setTypeface(null, Typeface.BOLD);
        tvAppBadge.setSingleLine(true);
        tvAppBadge.setEllipsize(TextUtils.TruncateAt.END);
        tvAppBadge.setPadding(dp(context, 7), dp(context, 2), dp(context, 7), dp(context, 2));
        GradientDrawable chipBg = new GradientDrawable();
        chipBg.setColor(palette.cardBg);
        chipBg.setCornerRadius(dp(context, 8));
        tvAppBadge.setBackground(chipBg);
        LinearLayout.LayoutParams lpChip = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        metaCol.addView(tvAppBadge, lpChip);
        views.tvAppBadge = tvAppBadge;

        TextView tvTitle = new TextView(context);
        tvTitle.setTextColor(palette.textPrimary);
        tvTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        tvTitle.setTypeface(null, Typeface.BOLD);
        tvTitle.setSingleLine(true);
        tvTitle.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lpTitle = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTitle.topMargin = dp(context, 5);
        metaCol.addView(tvTitle, lpTitle);
        views.tvTitle = tvTitle;

        TextView tvArtist = new TextView(context);
        tvArtist.setTextColor(palette.textSecondary);
        tvArtist.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        tvArtist.setSingleLine(true);
        tvArtist.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams lpArtist = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpArtist.topMargin = dp(context, 2);
        metaCol.addView(tvArtist, lpArtist);
        views.tvArtist = tvArtist;

        topRow.addView(metaCol, lpMeta);
        topRow.setOnClickListener(v -> {
            if (!TextUtils.isEmpty(sState.packageName)) {
                dismiss();
                try {
                    Intent launch = context.getPackageManager().getLaunchIntentForPackage(sState.packageName);
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        context.startActivity(launch);
                    }
                } catch (Throwable ignored) {}
            }
        });
        root.addView(topRow);

        // 2. macOS Progress SeekBar + Time Labels
        SeekBar seekBar = new SeekBar(context);
        styleMacSeekBar(context, seekBar, palette);
        LinearLayout.LayoutParams lpSeek = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 20));
        lpSeek.topMargin = dp(context, 14);
        root.addView(seekBar, lpSeek);
        views.seekBar = seekBar;

        LinearLayout timeRow = new LinearLayout(context);
        timeRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lpTimeRow = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpTimeRow.topMargin = dp(context, 2);
        TextView tvElapsed = new TextView(context);
        tvElapsed.setTextColor(palette.textMuted);
        tvElapsed.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvElapsed.setFontFeatureSettings("tnum");
        timeRow.addView(tvElapsed, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        views.tvElapsed = tvElapsed;

        TextView tvDuration = new TextView(context);
        tvDuration.setTextColor(palette.textMuted);
        tvDuration.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tvDuration.setFontFeatureSettings("tnum");
        tvDuration.setGravity(Gravity.END);
        timeRow.addView(tvDuration, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        views.tvDuration = tvDuration;
        root.addView(timeRow, lpTimeRow);

        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (fromUser && sState.durationMs > 0L) {
                    long targetMs = (sState.durationMs * progress) / 1000L;
                    tvElapsed.setText(formatTime(targetMs));
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar sb) {
                views.userScrubbing = true;
            }

            @Override
            public void onStopTrackingTouch(SeekBar sb) {
                views.userScrubbing = false;
                if (sState.durationMs > 0L) {
                    long targetMs = (sState.durationMs * sb.getProgress()) / 1000L;
                    sState.positionMs = targetMs;
                    sState.updateTimeMs = SystemClock.elapsedRealtime();
                    sendSeekCommand(context, targetMs);
                }
            }
        });

        // 3. Transport Controls (Prev / Play-Pause / Next)
        LinearLayout controlsRow = new LinearLayout(context);
        controlsRow.setOrientation(LinearLayout.HORIZONTAL);
        controlsRow.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams lpControls = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lpControls.topMargin = dp(context, 10);

        ImageView btnPrev = createTransportButton(context, DeXVectorDrawables.createSkipPrevDrawable(palette.textPrimary), dp(context, 38), dp(context, 8), false, palette);
        btnPrev.setOnClickListener(v -> {
            bounce(v);
            sendCommand(context, "prev");
        });
        controlsRow.addView(btnPrev);

        View sp1 = new View(context);
        controlsRow.addView(sp1, new LinearLayout.LayoutParams(dp(context, 20), 1));

        ImageView btnPlayPause = createTransportButton(context, DeXVectorDrawables.createPauseDrawable(palette.onActiveTileText), dp(context, 46), dp(context, 11), true, palette);
        btnPlayPause.setOnClickListener(v -> {
            bounce(v);
            sendCommand(context, "play_pause");
        });
        controlsRow.addView(btnPlayPause);
        views.ivPlayPause = btnPlayPause;

        View sp2 = new View(context);
        controlsRow.addView(sp2, new LinearLayout.LayoutParams(dp(context, 20), 1));

        ImageView btnNext = createTransportButton(context, DeXVectorDrawables.createSkipNextDrawable(palette.textPrimary), dp(context, 38), dp(context, 8), false, palette);
        btnNext.setOnClickListener(v -> {
            bounce(v);
            sendCommand(context, "next");
        });
        controlsRow.addView(btnNext);

        root.addView(controlsRow, lpControls);

        sActiveViews = views;
        bindActivePopupViews();

        views.ticker = new Runnable() {
            @Override
            public void run() {
                if (sCurrentPopup == null || !sCurrentPopup.isShowing() || sActiveViews != views) return;
                if (sState.playing && !views.userScrubbing) {
                    updateProgressViews(views);
                }
                views.handler.postDelayed(this, 1000L);
            }
        };
        views.handler.postDelayed(views.ticker, 1000L);

        PopupWindow popup = new PopupWindow(root, width, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        popup.setOutsideTouchable(true);
        popup.setFocusable(true);
        popup.setElevation(dp(context, 16));
        popup.setOnDismissListener(() -> {
            if (sActiveViews == views) {
                views.handler.removeCallbacks(views.ticker);
                sActiveViews = null;
            }
            if (sCurrentPopup == popup) {
                sCurrentPopup = null;
            }
        });

        int xOffset = dp(context, 12);
        int yOffset = dp(context, ConfigManager.getTaskbarHeight(context) + Math.max(0, ConfigManager.getTaskbarBottomOffset(context)) + 8);

        popup.showAtLocation(anchorView, Gravity.BOTTOM | Gravity.END, xOffset, yOffset);
        sCurrentPopup = popup;

        root.setAlpha(0f);
        root.setScaleX(0.92f);
        root.setScaleY(0.92f);
        root.setTranslationY(dp(context, 14));
        root.animate()
                .alpha(1.0f)
                .scaleX(1.0f)
                .scaleY(1.0f)
                .translationY(0f)
                .setDuration(220)
                .setInterpolator(new PathInterpolator(0.22f, 1.0f, 0.36f, 1.0f))
                .start();
    }

    public static void dismiss() {
        if (sCurrentPopup != null) {
            try {
                sCurrentPopup.dismiss();
            } catch (Throwable ignored) {}
            sCurrentPopup = null;
        }
        sActiveViews = null;
    }

    private static void bindActivePopupViews() {
        ActivePopupViews views = sActiveViews;
        if (views == null || views.context == null) return;
        Context context = views.context;

        views.tvTitle.setText(!TextUtils.isEmpty(sState.title) ? sState.title : "Now Playing");
        views.tvArtist.setText(!TextUtils.isEmpty(sState.artist) ? sState.artist : getAppLabel(context, sState.packageName));
        views.tvAppBadge.setText(getAppLabel(context, sState.packageName));

        if (sState.albumArt != null && !sState.albumArt.isRecycled()) {
            views.ivArt.setPadding(0, 0, 0, 0);
            views.ivArt.setScaleType(ImageView.ScaleType.CENTER_CROP);
            views.ivArt.setImageBitmap(sState.albumArt);
        } else {
            Drawable appIcon = getAppIcon(context, sState.packageName);
            if (appIcon != null) {
                views.ivArt.setPadding(dp(context, 8), dp(context, 8), dp(context, 8), dp(context, 8));
                views.ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                views.ivArt.setImageDrawable(appIcon);
            } else {
                views.ivArt.setPadding(dp(context, 14), dp(context, 14), dp(context, 14), dp(context, 14));
                views.ivArt.setScaleType(ImageView.ScaleType.FIT_CENTER);
                views.ivArt.setImageDrawable(DeXVectorDrawables.createMusicNoteDrawable(Color.parseColor("#B0B6C2")));
            }
        }

        ThemePalette palette = ThemePalette.resolve(context);
        views.ivPlayPause.setImageDrawable(sState.playing
                ? DeXVectorDrawables.createPauseDrawable(palette.onActiveTileText)
                : DeXVectorDrawables.createPlayDrawable(palette.onActiveTileText));

        updateProgressViews(views);
    }

    private static void updateProgressViews(ActivePopupViews views) {
        if (views == null) return;
        if (sState.durationMs > 0L) {
            long pos = sState.getCurrentPositionMs();
            int progress = (int) Math.min(1000L, Math.max(0L, (pos * 1000L) / sState.durationMs));
            views.seekBar.setEnabled(true);
            views.seekBar.setMax(1000);
            views.seekBar.setProgress(progress);
            views.tvElapsed.setText(formatTime(pos));
            views.tvDuration.setText(formatTime(sState.durationMs));
        } else {
            views.seekBar.setEnabled(false);
            views.seekBar.setMax(1000);
            views.seekBar.setProgress(0);
            views.tvElapsed.setText("0:00");
            views.tvDuration.setText("--:--");
        }
    }

    private static ImageView createTransportButton(Context context, Drawable icon, int sizePx, int paddingPx, boolean primary, ThemePalette palette) {
        ImageView btn = new ImageView(context);
        btn.setPadding(paddingPx, paddingPx, paddingPx, paddingPx);
        btn.setImageDrawable(icon);
        btn.setLayoutParams(new LinearLayout.LayoutParams(sizePx, sizePx));

        GradientDrawable shape = new GradientDrawable();
        shape.setShape(GradientDrawable.OVAL);
        if (primary) {
            shape.setColor(palette.cardActiveBg);
            shape.setStroke(dp(context, 1), palette.border);
        } else {
            shape.setColor(Color.TRANSPARENT);
        }
        RippleDrawable ripple = new RippleDrawable(ColorStateList.valueOf(palette.ripple), shape, null);
        btn.setBackground(ripple);
        return btn;
    }

    private static void styleMacSeekBar(Context context, SeekBar seekBar, ThemePalette palette) {
        seekBar.setPadding(dp(context, 6), 0, dp(context, 6), 0);
        seekBar.setSplitTrack(false);

        int trackHeight = dp(context, 4);

        GradientDrawable trackBg = new GradientDrawable();
        trackBg.setColor(palette.pillTrack);
        trackBg.setCornerRadius(dp(context, 2));

        GradientDrawable progressFill = new GradientDrawable();
        progressFill.setColor(palette.accent);
        progressFill.setCornerRadius(dp(context, 2));
        ClipDrawable clip = new ClipDrawable(progressFill, Gravity.START, ClipDrawable.HORIZONTAL);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{trackBg, clip});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        layers.setLayerHeight(0, trackHeight);
        layers.setLayerGravity(0, Gravity.CENTER_VERTICAL);
        layers.setLayerHeight(1, trackHeight);
        layers.setLayerGravity(1, Gravity.CENTER_VERTICAL);
        seekBar.setProgressDrawable(layers);

        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(palette.isLight ? palette.textPrimary : Color.WHITE);
        thumb.setSize(dp(context, 12), dp(context, 12));
        seekBar.setThumb(thumb);
        seekBar.setThumbOffset(dp(context, 6));
    }

    private static String getAppLabel(Context context, String pkg) {
        if (TextUtils.isEmpty(pkg)) return "Media";
        try {
            PackageManager pm = context.getPackageManager();
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            return pm.getApplicationLabel(ai).toString();
        } catch (Throwable t) {
            return "Media";
        }
    }

    private static Drawable getAppIcon(Context context, String pkg) {
        if (TextUtils.isEmpty(pkg)) return null;
        try {
            return context.getPackageManager().getApplicationIcon(pkg);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String formatTime(long ms) {
        long totalSec = Math.max(0L, ms / 1000L);
        long hours = totalSec / 3600L;
        long mins = (totalSec % 3600L) / 60L;
        long secs = totalSec % 60L;
        if (hours > 0L) {
            return String.format(Locale.US, "%d:%02d:%02d", hours, mins, secs);
        }
        return String.format(Locale.US, "%d:%02d", mins, secs);
    }

    private static void bounce(View v) {
        v.animate().cancel();
        v.animate().scaleX(0.86f).scaleY(0.86f).setDuration(75).withEndAction(() ->
                v.animate().scaleX(1f).scaleY(1f).setDuration(140)
                        .setInterpolator(new OvershootInterpolator(1.6f)).start()
        ).start();
    }

    private static String safeStr(String s) {
        return s != null ? s : "";
    }

    private static int dp(Context context, float val) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, val, context.getResources().getDisplayMetrics());
    }
}
