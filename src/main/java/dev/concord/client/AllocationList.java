package dev.concord.client;

import dev.concord.network.Allocation;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.util.Mth;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A list of settlements, each with a number picked with [-] and [+] (shift jumps to 0 or the
 * maximum). Used for choosing settlers when founding and for sending villagers on when disbanding.
 */
final class AllocationList {
    record Row(UUID id, String name, String note, int max) {
    }

    static final int ROW = 14;
    private static final int BUTTON = 11;

    private final List<Row> rows;
    private final int[] values;
    private final int visible;
    private int x, y, w, scroll;
    private final Runnable onChange;
    /** Most the rows may add up to in total. */
    private int cap = Integer.MAX_VALUE;

    AllocationList(List<Row> rows, int visible, Runnable onChange) {
        this.rows = rows;
        this.values = new int[rows.size()];
        this.visible = visible;
        this.onChange = onChange;
    }

    void cap(int cap) {
        this.cap = cap;
    }

    private int room(int i) {
        return Math.min(rows.get(i).max(), values[i] + Math.max(0, cap - total()));
    }

    void place(int x, int y, int w) {
        this.x = x;
        this.y = y;
        this.w = w;
    }

    int height() {
        return visible * ROW;
    }

    int total() {
        int t = 0;
        for (int v : values) t += v;
        return t;
    }

    List<Allocation> chosen() {
        List<Allocation> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            if (values[i] > 0) out.add(new Allocation(rows.get(i).id(), values[i]));
        }
        return out;
    }

    void render(GuiGraphics g, Font font, int mouseX, int mouseY) {
        g.fill(x - 2, y - 2, x + w + 2, y + height() + 2, 0x80000000);
        scroll = Mth.clamp(scroll, 0, Math.max(0, rows.size() - visible));
        for (int r = 0; r < visible && scroll + r < rows.size(); r++) {
            int i = scroll + r;
            Row row = rows.get(i);
            int ry = y + r * ROW;
            g.drawString(font, row.name(), x + 2, ry + 3, 0xFFFFFFFF);
            g.drawString(font, row.note(), x + 2 + font.width(row.name()) + 6, ry + 3, 0xFF909090);
            int plusX = x + w - BUTTON - 1, minusX = plusX - 34;
            button(g, font, minusX, ry + 1, "-", values[i] > 0, hover(mouseX, mouseY, minusX, ry + 1));
            String n = String.valueOf(values[i]);
            g.drawString(font, n, minusX + BUTTON + (34 - BUTTON - font.width(n)) / 2, ry + 3, values[i] > 0 ? 0xFF80E080 : 0xFFA0A0A0);
            button(g, font, plusX, ry + 1, "+", values[i] < room(i), hover(mouseX, mouseY, plusX, ry + 1));
        }
        if (rows.size() > visible) {
            g.drawString(font, (scroll + 1) + "–" + Math.min(rows.size(), scroll + visible) + " / " + rows.size(),
                    x + w + 6, y, 0xFF909090);
        }
    }

    private static boolean hover(int mx, int my, int bx, int by) {
        return mx >= bx && mx < bx + BUTTON && my >= by && my < by + BUTTON;
    }

    private static void button(GuiGraphics g, Font font, int bx, int by, String label, boolean enabled, boolean hover) {
        g.fill(bx, by, bx + BUTTON, by + BUTTON, !enabled ? 0xFF404040 : hover ? 0xFF8090C0 : 0xFF606060);
        g.renderOutline(bx, by, BUTTON, BUTTON, 0xFF202020);
        g.drawString(font, label, bx + (BUTTON - font.width(label)) / 2 + 1, by + 2, enabled ? 0xFFFFFFFF : 0xFF808080, false);
    }

    boolean mouseClicked(double mx, double my) {
        if (mx < x || mx >= x + w || my < y || my >= y + height()) return false;
        int i = scroll + (int) ((my - y) / ROW);
        if (i >= rows.size()) return true;
        int ry = y + (i - scroll) * ROW + 1;
        int plusX = x + w - BUTTON - 1, minusX = plusX - 34;
        int max = room(i);
        if (hover((int) mx, (int) my, minusX, ry)) {
            values[i] = Screen.hasShiftDown() ? 0 : Math.max(0, values[i] - 1);
        } else if (hover((int) mx, (int) my, plusX, ry)) {
            values[i] = Screen.hasShiftDown() ? max : Math.min(max, values[i] + 1);
        } else {
            return true;
        }
        onChange.run();
        return true;
    }

    boolean mouseScrolled(double mx, double my, double dy) {
        if (mx < x || mx >= x + w || my < y || my >= y + height()) return false;
        scroll -= (int) Math.signum(dy);
        return true;
    }
}
