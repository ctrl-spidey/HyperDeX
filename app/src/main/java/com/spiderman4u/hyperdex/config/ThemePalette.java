package com.spiderman4u.hyperdex.config;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;

/**
 * Resolves live theme colors and corner radii for the HyperDeX taskbar and popups.
 */
public final class ThemePalette {

    public final boolean isLight;
    public final int accent;
    public final int accentSoft;
    public final int accentChipBg;
    public final int accentChipStroke;
    public final int accentChipText;
    public final int onAccent;

    public final int taskbarBg;
    public final int popupBg;
    public final int toastBg;
    public final int cardBg;
    public final int cardCircleBg;
    public final int cardActiveBg;
    public final int cardActiveCircleBg;
    public final int onActiveTileText;
    public final int onActiveTileSub;
    public final int sliderTrack;
    public final int sliderFill;
    public final int sliderText;

    public final int border;
    public final int divider;
    public final int ripple;
    public final int textPrimary;
    public final int textSecondary;
    public final int textMuted;
    public final int iconPrimary;
    public final int dotVisible;
    public final int dotMinimized;
    public final int badgeStroke;
    public final int pillTrack;
    public final int stripColor;

    public final int taskbarRadiusDp;
    public final int popupRadiusDp;

    private ThemePalette(
            boolean isLight,
            int accent,
            int surfaceBase,
            int taskbarAlpha,
            int taskbarRadiusDp
    ) {
        this.isLight = isLight;
        this.accent = accent | 0xFF000000;
        this.taskbarRadiusDp = taskbarRadiusDp;
        this.popupRadiusDp = Math.max(12, Math.min(26, taskbarRadiusDp + 8));

        int r = Color.red(surfaceBase);
        int g = Color.green(surfaceBase);
        int b = Color.blue(surfaceBase);

        this.taskbarBg = Color.argb(taskbarAlpha, r, g, b);
        this.popupBg = Color.argb(isLight ? 0xF5 : 0xFA, r, g, b);
        this.toastBg = Color.argb(isLight ? 0xF0 : 0xEB, r, g, b);
        this.badgeStroke = Color.rgb(r, g, b);

        this.accentSoft = withAlpha(this.accent, 0x34);
        this.accentChipBg = withAlpha(this.accent, isLight ? 0x24 : 0x22);
        this.accentChipStroke = withAlpha(this.accent, 0x48);
        this.accentChipText = isLight
                ? blend(this.accent, Color.BLACK, 0.36f)
                : blend(this.accent, Color.WHITE, 0.25f);
        this.onAccent = isBright(this.accent) ? 0xFF141816 : 0xFFFFFFFF;

        this.cardBg = isLight
                ? blend(surfaceBase, Color.BLACK, 0.06f)
                : blend(surfaceBase, Color.WHITE, 0.09f);
        this.cardCircleBg = isLight
                ? blend(surfaceBase, Color.BLACK, 0.12f)
                : blend(surfaceBase, Color.WHITE, 0.16f);

        this.cardActiveBg = isLight
                ? blend(this.accent, surfaceBase, 0.18f)
                : blend(this.accent, surfaceBase, 0.52f);
        this.cardActiveCircleBg = isLight
                ? blend(this.accent, Color.WHITE, 0.22f)
                : blend(this.accent, surfaceBase, 0.36f);

        boolean activeBright = isBright(this.cardActiveBg);
        this.onActiveTileText = activeBright ? 0xFF141816 : 0xFFFFFFFF;
        this.onActiveTileSub = activeBright ? 0xFF2D3832 : 0xFFD4EAE0;

        this.sliderTrack = isLight
                ? blend(surfaceBase, Color.BLACK, 0.09f)
                : blend(surfaceBase, Color.WHITE, 0.11f);
        this.sliderFill = isLight
                ? blend(this.accent, surfaceBase, 0.24f)
                : blend(this.accent, surfaceBase, 0.42f);
        this.sliderText = isLight ? 0xFF1A221E : 0xFFDCE2F0;

        this.border = isLight ? 0x20000000 : 0x24FFFFFF;
        this.divider = isLight ? 0x22000000 : 0x42FFFFFF;
        this.ripple = isLight ? 0x1E000000 : 0x33FFFFFF;
        this.textPrimary = isLight ? 0xFF141816 : 0xFFFFFFFF;
        this.textSecondary = isLight ? 0xFF4F5954 : 0xFFA5B0AA;
        this.textMuted = isLight ? 0xFF727C77 : 0xFF808A85;
        this.iconPrimary = isLight ? 0xFF1F2622 : 0xFFE1E2E8;
        this.dotVisible = isLight ? 0xFF3E4A44 : 0xFFDBE6DE;
        this.dotMinimized = isLight ? 0x803E4A44 : 0xA6DBE6DE;
        this.pillTrack = isLight ? 0x26000000 : 0x30FFFFFF;
        this.stripColor = isLight ? 0x48000000 : 0x59FFFFFF;
    }

    public static ThemePalette resolve(Context context) {
        int mode = ConfigManager.getThemeMode(context);
        boolean isLight;
        if (mode == Constants.THEME_MODE_LIGHT) {
            isLight = true;
        } else if (mode == Constants.THEME_MODE_AUTO) {
            int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
            isLight = night != Configuration.UI_MODE_NIGHT_YES;
        } else {
            isLight = false;
        }

        int rawSurface = ConfigManager.getSurfaceColor(context);
        int surfaceBase = isLight
                ? blend(0xFFF3F5F4, rawSurface, 0.14f)
                : rawSurface;

        int opacity = ConfigManager.getTaskbarOpacity(context);
        int alpha = Math.round(opacity * 255 / 100f);
        int accent = ConfigManager.getAccentColor(context);
        int radiusDp = ConfigManager.getTaskbarRadius(context);

        return new ThemePalette(isLight, accent, surfaceBase, alpha, radiusDp);
    }

    public static int withAlpha(int color, int alpha) {
        return Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color));
    }

    public static int blend(int c1, int c2, float ratioC2) {
        float t = Math.max(0f, Math.min(1f, ratioC2));
        float inv = 1f - t;
        int r = Math.round(Color.red(c1) * inv + Color.red(c2) * t);
        int g = Math.round(Color.green(c1) * inv + Color.green(c2) * t);
        int b = Math.round(Color.blue(c1) * inv + Color.blue(c2) * t);
        return Color.rgb(r, g, b);
    }

    public static boolean isBright(int color) {
        double lum = (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
        return lum > 0.62;
    }
}
