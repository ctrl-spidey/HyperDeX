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
        boolean armed, dragging, moved;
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
            if (!moved && !dragging) return;
            canvas.save();
            canvas.scale(page.getScaleX(), page.getScaleY());
            source.draw(canvas);
            canvas.restore();
        }

        @Override public boolean performClick() {
            super.performClick();
            return source.performClick();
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
                    } else if (armed) source.performLongClick();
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
