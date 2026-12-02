package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A row of tabs across the top of an area: the open one in gold and underlined, the rest grey.
 * Which tab is open is kept by key for the session, so it stays put when what's shown under it
 * changes (another villager selected, say).
 */
public final class Tabs {
    public static final int HEIGHT = 14;
    private static final int GAP = 10, GOLD = 0xFFFFAA00, GREY = 0xFF9A9A9A, HOVER = 0xFFFFFFFF, LINE = 0xFF444444;
    private static final Map<String, Integer> OPEN = new HashMap<>();

    private final String key;
    private final List<Component> labels;

    public Tabs(String key, List<Component> labels) {
        this.key = key;
        this.labels = labels;
    }

    public int open() {
        return Math.min(OPEN.getOrDefault(key, 0), labels.size() - 1);
    }

    public void open(int tab) {
        OPEN.put(key, tab);
    }

    /** Opens a tab of the strip kept under this key, wherever it's drawn next. */
    public static void open(String key, int tab) {
        OPEN.put(key, tab);
    }

    /** Draws the strip at the top of r; returns the area under it. */
    public Rect render(GuiGraphics g, UiContext ui, Rect r) {
        var font = ui.font();
        int x = r.x(), open = open();
        for (int i = 0; i < labels.size(); i++) {
            Component l = labels.get(i);
            int w = font.width(l);
            boolean hover = new Rect(x, r.y(), w, HEIGHT - 2).contains(ui.mouseX(), ui.mouseY());
            g.drawString(font, l, x, r.y() + 2, i == open ? GOLD : hover ? HOVER : GREY);
            if (i == open) g.fill(x, r.y() + 11, x + w, r.y() + 12, GOLD);
            x += w + GAP;
        }
        g.fill(r.x(), r.y() + 12, r.right(), r.y() + 13, LINE);
        return r.below(HEIGHT, 2);
    }

    /** Opens the tab under the mouse, if any; true when a tab was hit. */
    public boolean click(UiContext ui, Rect r, double mx, double my) {
        var font = ui.font();
        int x = r.x();
        for (int i = 0; i < labels.size(); i++) {
            int w = font.width(labels.get(i));
            if (new Rect(x - 2, r.y(), w + 4, HEIGHT - 1).contains(mx, my)) {
                open(i);
                return true;
            }
            x += w + GAP;
        }
        return false;
    }
}
