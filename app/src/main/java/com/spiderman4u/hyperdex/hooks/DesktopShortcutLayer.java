package com.spiderman4u.hyperdex.hooks;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import com.spiderman4u.hyperdex.HyperDeXHook;

import java.util.ArrayList;
import java.util.IdentityHashMap;

import de.robv.android.xposed.XposedHelpers;

/** Classic desktop positions are private to this layer. Xiaomi owns the underlying items. */
final class DesktopShortcutLayer extends FrameLayout {
    private final ViewGroup page;
    private final SharedPreferences positions;
    private final IdentityHashMap<View, Tile> tiles = new IdentityHashMap<>();
    private int originX, originY, pitchX, pitchY, rows, columns;

    DesktopShortcutLayer(ViewGroup page) {
        super(page.getContext());
        this.page = page;
        positions = getContext().getSharedPreferences("hyperdex_desktop_cells", Context.MODE_PRIVATE);
        setClipChildren(false);
    }

    private final android.view.ViewTreeObserver.OnPreDrawListener compactPage = () -> {
        if (pageNeedsScaling()) {
            restoreCompactScale();
        }
        return true;
    };

    private void restoreCompactScale() {
        page.setScaleX(0.72f);
        page.setScaleY(0.72f);
    }

    private boolean pageNeedsScaling() {
        return page.getScaleX() != 0.72f || page.getScaleY() != 0.72f;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        getViewTreeObserver().addOnPreDrawListener(compactPage);
    }

    @Override protected void onDetachedFromWindow() {
        getViewTreeObserver().removeOnPreDrawListener(compactPage);
        super.onDetachedFromWindow();
    }

    void sync(int[] first, int[] next, int dockHeight) {
        FrameLayout host = (FrameLayout) page.getParent();
        float scale = page.getScaleX();
        originX = Math.round(page.getX() + first[0] * scale);
        originY = Math.round(page.getY() + first[1] * scale);
        pitchX = Math.round((next[0] - first[0]) * scale);
        pitchY = Math.round((next[1] - first[1]) * scale);
        if (pitchX <= 0 || pitchY <= 0) return;
        rows = (host.getHeight() - dockHeight - originY) / pitchY;
        columns = (host.getWidth() - originX) / pitchX;
        for (View source : new ArrayList<>(tiles.keySet())) {
            if (source.getParent() != page || source.getTag() != tiles.get(source).info) remove(source);
        }
        for (int i = 0; i < page.getChildCount(); i++) {
            View source = page.getChildAt(i);
            Object info = source.getTag();
            if (info == null || !info.getClass().getSimpleName().contains("ShortcutInfo")) continue;
            Tile tile = tiles.get(source);
            if (tile == null) {
                long id = XposedHelpers.getLongField(info, "id");
                if (id < 0) continue;
                tile = new Tile(source, info, id);
                tiles.put(source, tile);
                addView(tile, new LayoutParams(pitchX, pitchY, Gravity.TOP | Gravity.LEFT));

            }
            if (!tile.dragging) tile.place();
        }
    }

    private int[] preview;
    private final android.graphics.Paint guide = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);

    int[] incomingCell(Object drag) {
        if (pitchX <= 0 || pitchY <= 0) return null;
        Object info = XposedHelpers.callMethod(drag, "getDragInfo");
        if (info == null || !info.getClass().getSimpleName().contains("ShortcutInfo")) return null;
        for (Tile tile : tiles.values()) if (tile.info == info) return null;
        View icon = (View) XposedHelpers.callMethod(drag, "getDragView");
        if (icon == null || !icon.isAttachedToWindow()) return null;
        int[] iconPos = new int[2], layerPos = new int[2];
        icon.getLocationOnScreen(iconPos);
        getLocationOnScreen(layerPos);
        int x = Math.floorDiv(iconPos[0] + icon.getWidth()/2 - layerPos[0] - originX, pitchX);
        int y = Math.floorDiv(iconPos[1] + icon.getHeight()/2 - layerPos[1] - originY, pitchY);
        if (x < 0 || y < 0 || x >= columns || y >= rows) return null;
        for (Tile tile : tiles.values()) if (tile.col == x && tile.row == y) return null;
        for (int i = 0; i < page.getChildCount(); i++) {
            View child = page.getChildAt(i);
            if (tiles.containsKey(child) || child.getVisibility() != VISIBLE) continue;
            float cx = (originX + (x + .5f)*pitchX - page.getX()) / page.getScaleX();
            float cy = (originY + (y + .5f)*pitchY - page.getY()) / page.getScaleY();
            if (cx >= child.getLeft() && cx < child.getRight() && cy >= child.getTop() && cy < child.getBottom()) return null;
        }
        return new int[]{x,y};
    }

    void preview(int[] cell) {
        if (!java.util.Arrays.equals(preview, cell)) {
            preview = cell;
            invalidate();
        }
    }

    boolean hasPreview() { return preview != null; }

    @Override protected void dispatchDraw(Canvas canvas) {
        if (preview != null) {
            guide.setColor(0x55ffffff);
            float x = originX + (preview[0]+.5f)*pitchX;
            float y = originY + (preview[1]+.5f)*pitchY;
            float half = Math.min(pitchX, pitchY)*.21f;
            canvas.drawRoundRect(x-half,y-half,x+half,y+half,half*.35f,half*.35f,guide);
        }
        super.dispatchDraw(canvas);
    }

    void saveDrop(View child, int[] cell) {
        Object info = child.getTag();
        if (info == null || child.getParent() != page) return;
        long id = XposedHelpers.getLongField(info, "id");
        if (id < 0) return;
        positions.edit().putLong(Long.toString(id), ((long)cell[0] << 32) | cell[1]).apply();
        page.requestLayout();
    }

    private Tile touched;

    boolean routeShortcutTouch(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            touched = null;
            android.graphics.Rect bounds = new android.graphics.Rect();
            for (Tile tile : tiles.values()) {
                if (tile.getGlobalVisibleRect(bounds)
                        && bounds.contains((int)event.getRawX(), (int)event.getRawY())) {
                    touched = tile;
                    break;
                }
            }
        }
        if (touched == null) return false;
        touched.onTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) touched = null;
        return true;
    }

    private void remove(View source) {
        Tile tile = tiles.remove(source);
        source.setVisibility(tile.visibility);
        removeView(tile);
    }

    void dispose() {
        for (View source : new ArrayList<>(tiles.keySet())) remove(source);
        if (getParent() instanceof ViewGroup) ((ViewGroup) getParent()).removeView(this);
    }

    private final class Tile extends View {
        final View source;
        final Object info;
        final String key;
        final int visibility;
        int col, row;
        float downX, downY, startX, startY;
        boolean armed, dragging, moved, removing;
        final Runnable arm = () -> {
            armed = true;
            getParent().requestDisallowInterceptTouchEvent(true);
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
        };

        Tile(View source, Object info, long id) {
            super(source.getContext());
            this.source = source;
            this.info = info;
            visibility = source.getVisibility();
            key = Long.toString(id);
            setContentDescription(source.getContentDescription());
            setClickable(true);
            setLongClickable(true);
        }

        void place() {
            long saved = positions.getLong(key, -1L);
            col = XposedHelpers.getIntField(info, "cellX");
            row = XposedHelpers.getIntField(info, "cellY");
            if (saved >= 0 && (saved >>> 32) < columns && (int)saved < rows) {
                col = (int)(saved >>> 32);
                row = (int)saved;
            }
            LayoutParams lp = (LayoutParams)getLayoutParams();
            if (lp.width != pitchX || lp.height != pitchY) {
                lp.width = pitchX;
                lp.height = pitchY;
                setLayoutParams(lp);
            }
            moved = col != XposedHelpers.getIntField(info, "cellX") || row != XposedHelpers.getIntField(info, "cellY");
            source.setVisibility(moved ? INVISIBLE : visibility);
            setImportantForAccessibility(moved ? IMPORTANT_FOR_ACCESSIBILITY_YES : IMPORTANT_FOR_ACCESSIBILITY_NO);
            invalidate();
            setTranslationX(originX + col * pitchX);
            setTranslationY(originY + row * pitchY);
        }

        @Override protected void onDraw(Canvas canvas) {
            if (!moved && !dragging && !removing) return;
            canvas.save();
            canvas.scale(page.getScaleX(), page.getScaleY());
            source.draw(canvas);
            canvas.restore();
        }

        @Override public boolean performClick() {
            super.performClick();
            android.content.Intent intent = (android.content.Intent)XposedHelpers.callMethod(info, "getIntent");
            if (intent != null && android.content.Intent.ACTION_MAIN.equals(intent.getAction())
                    && intent.getComponent() != null && intent.hasCategory(android.content.Intent.CATEGORY_LAUNCHER)) {
                try {
                    android.os.UserHandle user = (android.os.UserHandle)XposedHelpers.callMethod(info, "getUser");
                    getContext().getSystemService(android.content.pm.LauncherApps.class)
                            .startMainActivity(intent.getComponent(), user, null, null);
                    return true;
                } catch (RuntimeException | NoSuchMethodError ignored) {
                    // Let Xiaomi handle shortcuts with a different launcher contract.
                }
            }
            return source.performClick();
        }

        @Override public boolean performLongClick() {
            float density = getResources().getDisplayMetrics().density;
            android.widget.TextView action = new android.widget.TextView(getContext());
            action.setText("Remove from Home screen");
            action.setTextColor(0xFFF3F5F4);
            action.setTextSize(14);
            action.setGravity(Gravity.CENTER_VERTICAL);
            action.setMinHeight(Math.round(48 * density));
            action.setPadding(Math.round(16 * density), 0, Math.round(16 * density), 0);
            android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
            surface.setColor(0xFF202826);
            surface.setCornerRadius(12 * density);
            surface.setStroke(Math.round(density), 0xFF495653);
            android.widget.PopupWindow menu = new android.widget.PopupWindow(action,
                    LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, true);
            menu.setBackgroundDrawable(surface);
            menu.setOutsideTouchable(true);
            menu.setElevation(8 * density);
            action.setBackground(new android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x33FFFFFF), null,
                    surface.getConstantState().newDrawable()));
            action.setOnClickListener(view -> {
                menu.dismiss();
                if (removing || source.getParent() != page || source.getTag() != info) return;
                removing = true;
                source.setVisibility(INVISIBLE);
                invalidate();
                animate().alpha(0f).scaleX(.65f).scaleY(.65f).setDuration(210)
                        .setInterpolator(new android.view.animation.AccelerateInterpolator())
                        .withEndAction(this::finishRemoval).start();
            });
            menu.showAsDropDown(this, 0, -Math.round(8 * density), Gravity.START);
            return true;
        }

        private void finishRemoval() {
            try {
                if (!isAttachedToWindow() || source.getParent() != page || source.getTag() != info) return;
                Object launcher = getContext();
                while (launcher instanceof android.content.ContextWrapper
                        && !(launcher instanceof android.app.Activity)) {
                    launcher = ((android.content.ContextWrapper)launcher).getBaseContext();
                }
                Class<?> shortcutInfo = HyperDeXHook.findLauncherClass(
                        info.getClass().getClassLoader(), "com.miui.home.launcher.ShortcutInfo");
                if (shortcutInfo == null) throw new IllegalStateException("ShortcutInfo class not found");
                XposedHelpers.callMethod(launcher, "removeShortcutIcon",
                        new Class<?>[]{shortcutInfo, boolean.class}, info, true);
                positions.edit().remove(key).apply();
                page.requestLayout();
            } catch (RuntimeException | LinkageError | XposedHelpers.ClassNotFoundError error) {
                android.widget.Toast.makeText(getContext(), "Could not remove this shortcut",
                        android.widget.Toast.LENGTH_SHORT).show();
            } finally {
                removing = false;
                setAlpha(1f);
                setScaleX(1f);
                setScaleY(1f);
                if (source.getParent() == page) source.setVisibility(moved ? INVISIBLE : visibility);
                invalidate();
            }
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            float dx = e.getRawX() - downX, dy = e.getRawY() - downY;
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = e.getRawX();
                    downY = e.getRawY();
                    startX = getX();
                    startY = getY();
                    armed = dragging = false;
                    postDelayed(arm, ViewConfiguration.getLongPressTimeout());
                    return true;
                case MotionEvent.ACTION_MOVE:
                    if (Math.hypot(dx, dy) > ViewConfiguration.get(getContext()).getScaledTouchSlop()) {
                        if (armed) dragging = true;
                        else removeCallbacks(arm);
                    }
                    if (dragging) {
                        source.setVisibility(INVISIBLE);
                        invalidate();
                        setTranslationX(startX + dx);
                        setTranslationY(startY + dy);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (dragging) {
                        int x = Math.round((getX() - originX) / pitchX);
                        int y = Math.round((getY() - originY) / pitchY);
                        boolean vacant = x >= 0 && x < columns && y >= 0 && y < rows;
                        for (Tile other : tiles.values()) {
                            if (other != this && other.col == x && other.row == y) vacant = false;
                        }
                        for (int i = 0; vacant && i < page.getChildCount(); i++) {
                            View child = page.getChildAt(i);
                            if (tiles.containsKey(child) || child.getVisibility() != VISIBLE) continue;
                            float px = page.getX() + child.getLeft() * page.getScaleX();
                            float py = page.getY() + child.getTop() * page.getScaleY();
                            int cx = originX + x * pitchX + pitchX / 2;
                            int cy = originY + y * pitchY + pitchY / 2;
                            vacant = cx < px || cy < py || cx >= px + child.getWidth() * page.getScaleX()
                                    || cy >= py + child.getHeight() * page.getScaleY();
                        }
                        if (vacant) positions.edit().putLong(key, ((long)x << 32) | y).apply();
                    } else if (armed) performLongClick();
                    else if (Math.hypot(dx, dy) <= ViewConfiguration.get(getContext()).getScaledTouchSlop()) performClick();
                    // fall through to gesture cleanup
                case MotionEvent.ACTION_CANCEL:
                    removeCallbacks(arm);
                    dragging = armed = false;
                    getParent().requestDisallowInterceptTouchEvent(false);
                    place();
                    return true;
                default: return true;
            }
        }
    }
}
