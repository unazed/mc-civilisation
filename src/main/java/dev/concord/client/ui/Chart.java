package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

/**
 * A line chart over a few columns (days, say). Each series is scaled to its own range, so lines
 * in different units can be overlaid and compared by shape; there's no y axis. A legend under the
 * x labels gives each series' range in its colour. Hovering a column draws a guide down it and a
 * tooltip of every series' value there. NaN values are gaps.
 */
public final class Chart {
    public static final int LEGEND = 12, LABELS = 11;
    private static final int GRID = 0xFF2A2A2A, FRAME = 0xFF3A3A3A, GUIDE = 0x60FFFFFF, DIM = 0xFF707070;

    /** One line: its name, colour, a value per column (NaN for none), how to show a value, and whether it's dashed. */
    public record Series(String name, int colour, double[] values, DoubleFunction<String> format, boolean dashed) {
        double min() {
            double m = Double.POSITIVE_INFINITY;
            for (double v : values) if (!Double.isNaN(v)) m = Math.min(m, v);
            return m;
        }

        double max() {
            double m = Double.NEGATIVE_INFINITY;
            for (double v : values) if (!Double.isNaN(v)) m = Math.max(m, v);
            return m;
        }
    }

    private Chart() {
    }

    /** The plot area inside r, leaving room for the x labels and the legend below. */
    public static Rect plot(Rect r) {
        return new Rect(r.x(), r.y(), r.w(), Math.max(10, r.h() - LABELS - LEGEND));
    }

    private static int columnX(Rect p, int i, int n) {
        int pad = 8;
        return n <= 1 ? p.x() + p.w() / 2 : p.x() + pad + (int) Math.round((p.w() - 2.0 * pad) * i / (n - 1));
    }

    private static int valueY(Rect p, double v, double min, double max) {
        int pad = 6;
        double t = max - min < 1e-12 ? 0.5 : (v - min) / (max - min);
        return p.bottom() - pad - (int) Math.round((p.h() - 2.0 * pad) * t);
    }

    public static void render(GuiGraphics g, UiContext ui, Rect r, List<String> columns, List<Series> series) {
        var font = ui.font();
        Rect p = plot(r);
        int n = columns.size();
        g.fill(p.x(), p.y(), p.right(), p.bottom(), 0x40000000);
        for (int i = 0; i < n; i++) {
            int x = columnX(p, i, n);
            g.fill(x, p.y() + 1, x + 1, p.bottom() - 1, GRID);
            String label = columns.get(i);
            g.drawString(font, label, x - font.width(label) / 2, p.bottom() + 2, DIM);
        }
        g.renderOutline(p.x(), p.y(), p.w(), p.h(), FRAME);

        for (Series s : series) {
            double min = s.min(), max = s.max();
            if (Double.isInfinite(min)) continue;
            int px = 0, py = 0;
            boolean have = false;
            for (int i = 0; i < n && i < s.values().length; i++) {
                double v = s.values()[i];
                if (Double.isNaN(v)) {
                    have = false;
                    continue;
                }
                int x = columnX(p, i, n), y = valueY(p, v, min, max);
                if (have) line(g, px, py, x, y, s.colour(), s.dashed());
                g.fill(x - 1, y - 1, x + 2, y + 2, s.colour());
                px = x;
                py = y;
                have = true;
            }
        }

        // Legend: each series with its range.
        int lx = r.x(), ly = p.bottom() + LABELS + 1;
        for (Series s : series) {
            double min = s.min(), max = s.max();
            String text = s.name() + (Double.isInfinite(min) ? " —"
                    : " " + s.format().apply(min) + (max - min > 1e-9 ? "–" + s.format().apply(max) : ""));
            g.fill(lx, ly + 3, lx + 6, ly + 5, s.colour());
            g.drawString(font, text, lx + 9, ly, s.colour());
            lx += 9 + font.width(text) + 12;
        }

        // Hover: the nearest column's values.
        int mx = ui.mouseX(), my = ui.mouseY();
        if (n == 0 || !p.contains(mx, my)) return;
        int best = 0;
        for (int i = 1; i < n; i++) if (Math.abs(columnX(p, i, n) - mx) < Math.abs(columnX(p, best, n) - mx)) best = i;
        int gx = columnX(p, best, n);
        g.fill(gx, p.y() + 1, gx + 1, p.bottom() - 1, GUIDE);
        List<Component> tip = new ArrayList<>();
        tip.add(Component.literal(columns.get(best)));
        for (Series s : series) {
            double v = best < s.values().length ? s.values()[best] : Double.NaN;
            tip.add(Component.literal(s.name() + ": " + (Double.isNaN(v) ? "—" : s.format().apply(v))).withColor(s.colour()));
        }
        ui.tooltip(tip);
    }

    /** A 1-pixel line from (x0, y0) to (x1, y1), dashed if asked. */
    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int colour, boolean dashed) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) return;
        int px = x0, py = y0;
        for (int i = 1; i <= steps; i++) {
            int x = x0 + (int) Math.round((x1 - x0) * (double) i / steps);
            int y = y0 + (int) Math.round((y1 - y0) * (double) i / steps);
            if (!dashed || (i / 3) % 2 == 0) {
                g.fill(Math.min(px, x), Math.min(py, y), Math.max(px, x) + 1, Math.max(py, y) + 1, colour);
            }
            px = x;
            py = y;
        }
    }
}
