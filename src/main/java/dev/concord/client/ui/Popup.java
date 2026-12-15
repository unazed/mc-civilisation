package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.function.IntConsumer;

/** A small menu of options under a point; picking one calls back with its index. A long list wants a {@link Picker}. */
public class Popup {
    private static final int ROW = 12;
    private final List<Component> options;
    private final int current;
    private final IntConsumer pick;
    private final int x, y;

    /** current is highlighted (or -1). */
    public Popup(int x, int y, List<Component> options, int current, IntConsumer pick) {
        this.x = x;
        this.y = y;
        this.options = options;
        this.current = current;
        this.pick = pick;
    }

    private Rect bounds(Font font, int screenW, int screenH) {
        int w = 0;
        for (Component c : options) w = Math.max(w, font.width(c));
        w += 10;
        int h = options.size() * ROW + 4;
        return new Rect(Math.min(x, screenW - w - 2), Math.min(y, screenH - h - 2), w, h);
    }

    public void render(GuiGraphics g, Font font, int mx, int my, int screenW, int screenH) {
        Rect r = bounds(font, screenW, screenH);
        g.pose().pushPose();
        g.pose().translate(0, 0, 400);
        g.fill(r.x(), r.y(), r.right(), r.bottom(), 0xF0181818);
        g.renderOutline(r.x(), r.y(), r.w(), r.h(), 0xFF707070);
        for (int i = 0; i < options.size(); i++) {
            int ry = r.y() + 2 + i * ROW;
            boolean hover = mx >= r.x() && mx < r.right() && my >= ry && my < ry + ROW;
            if (hover) g.fill(r.x() + 1, ry, r.right() - 1, ry + ROW, 0x40FFFFFF);
            g.drawString(font, options.get(i), r.x() + 5, ry + 2, i == current ? 0xFFFFD27F : 0xFFFFFFFF);
        }
        g.pose().popPose();
    }

    /** Picks the option under the click, if any. True: the popup's done with, and the screen closes it. */
    public boolean click(Font font, double mx, double my, int screenW, int screenH) {
        Rect r = bounds(font, screenW, screenH);
        if (!r.contains(mx, my)) return true;
        int i = (int) ((my - r.y() - 2) / ROW);
        if (i >= 0 && i < options.size()) pick.accept(i);
        return true;
    }

    /** The wheel turned over it. */
    public void scroll(double by) {
    }

    /** A key pressed while it's open (escape is the screen's: it closes it). True: done with, close it. */
    public boolean key(int key) {
        return false;
    }

    /** A letter typed while it's open. */
    public void typed(char c) {
    }
}
