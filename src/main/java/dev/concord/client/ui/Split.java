package dev.concord.client.ui;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;

import java.util.HashMap;
import java.util.Map;

/**
 * A draggable vertical divider between two side-by-side areas. One side keeps a set width, or
 * starts at a share of the whole (the other gets the rest); drag the line to change it, double-click it to go back to the default.
 * Neither side goes under its minimum. Widths are remembered by key for the session.
 */
public final class Split {
    public enum Keep { LEFT, RIGHT }

    private static final Map<String, Integer> SAVED = new HashMap<>();
    private static final int GRAB = 3, LINE = 0xFF3A3A3A, HOT = 0xFF909090;
    private static final long DOUBLE_CLICK_MS = 300;

    private final String key;
    private final Keep keep;
    private final int size, minLeft, minRight, gap;
    /** The kept side's default width as a share of the whole (0: size, in pixels). */
    private double share;
    private boolean dragging;
    private long lastPress;

    /** size: the kept side's default width; gap: space between the sides, the line in its middle. */
    public Split(String key, Keep keep, int size, int minLeft, int minRight, int gap) {
        this.key = key;
        this.keep = keep;
        this.size = size;
        this.minLeft = minLeft;
        this.minRight = minRight;
        this.gap = gap;
    }

    /** The kept side starts at this share of the whole (0.25: a quarter) until it's dragged. */
    public Split share(double share) {
        this.share = share;
        return this;
    }

    /** The left side's width in this total. */
    private int leftWidth(int total) {
        Integer saved = SAVED.get(key);
        int kept = saved != null ? saved : share > 0 ? (int) Math.round((total - gap) * share) : size;
        int left = keep == Keep.LEFT ? kept : total - gap - kept;
        int max = Math.max(minLeft, total - gap - minRight);
        return Math.max(minLeft, Math.min(max, left));
    }

    public Rect left(Rect r) {
        return new Rect(r.x(), r.y(), leftWidth(r.w()), r.h());
    }

    public Rect right(Rect r) {
        int l = leftWidth(r.w()) + gap;
        return new Rect(r.x() + l, r.y(), Math.max(0, r.w() - l), r.h());
    }

    /** Where the line is drawn. */
    public int lineX(Rect r) {
        return r.x() + leftWidth(r.w()) + gap / 2;
    }

    public boolean dragging() {
        return dragging;
    }

    private boolean onLine(Rect r, double mx, double my) {
        return my >= r.y() && my < r.bottom() && Math.abs(mx - lineX(r)) <= GRAB;
    }

    /** The line, from top to bottom of r; brighter under the mouse or while dragged. */
    public void render(GuiGraphics g, Rect r, int mx, int my) {
        int x = lineX(r);
        boolean hot = dragging || onLine(r, mx, my);
        g.fill(x, r.y(), x + 1, r.bottom(), hot ? HOT : LINE);
        if (hot) g.fill(x - 1, r.y(), x + 2, r.bottom(), 0x30FFFFFF);
    }

    /** A press on the line starts a drag (a second press soon after resets it). True if it was on the line. */
    public boolean press(Rect r, double mx, double my) {
        if (!onLine(r, mx, my)) return false;
        long now = Util.getMillis();
        if (now - lastPress < DOUBLE_CLICK_MS) {
            SAVED.remove(key);
            dragging = false;
            lastPress = 0;
            return true;
        }
        lastPress = now;
        dragging = true;
        return true;
    }

    public boolean drag(Rect r, double mx) {
        if (!dragging) return false;
        int left = (int) Math.round(mx - r.x() - gap / 2.0);
        int max = Math.max(minLeft, r.w() - gap - minRight);
        left = Math.max(minLeft, Math.min(max, left));
        SAVED.put(key, keep == Keep.LEFT ? left : r.w() - gap - left);
        return true;
    }

    /** Ends a drag; true if one was going (the caller rebuilds what depends on the widths). */
    public boolean release() {
        boolean was = dragging;
        dragging = false;
        return was;
    }
}
