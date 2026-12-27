package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.DoubleFunction;

/**
 * A time chart in stacked panes sharing one x axis (time in hours). Each pane has its own y axis
 * with round ticks, fixed over the whole data so lines don't move while zooming. The wheel zooms
 * around the cursor (x only), dragging pans; zoom() jumps to a span ending at the latest data.
 * Points denser than the pixels are drawn as each pixel column's min to max. NaN values are gaps.
 * Hovering shows a guide through every pane and each series' nearest value.
 */
public final class Chart {
    /** The least room between two y labels (px). */
    private static final int LABEL_GAP = 11;
    private static final int AXIS = 40, NAMES = 52, GAP = 6, LABELS = 12;
    private static final int GRID = 0xFF2A2A2A, FRAME = 0xFF3A3A3A, GUIDE = 0x80FFFFFF, DIM = 0xFF707070;

    /** A line: its name, colour, points (times in hours, oldest first, and values), how a value reads, dashed or not. */
    public record Series(String name, int colour, double[] times, double[] values, DoubleFunction<String> format, boolean dashed) {
    }

    /** A pane: how its axis reads, whether it starts at 0, and its series. */
    public record Pane(DoubleFunction<String> axis, boolean fromZero, List<Series> series) {
    }

    /** Names a point in time; step is the tick spacing in hours, so labels can say days or hours. */
    public interface Clock {
        String label(double hours, double step);

        String full(double hours);
    }

    private double viewStart = Double.NaN, viewEnd = Double.NaN;
    private double domainStart, domainEnd;
    private final double minSpan, startSpan;
    private boolean dragging;
    /** The view keeps to the latest data as it comes in (until it's dragged back), and grows with it until zoomed. */
    private boolean following = true, zoomed;
    private double dragX, dragFrom, dragTo;

    /** minSpan: closest zoom (hours); startSpan: the span first shown, ending at the latest data. */
    public Chart(double minSpan, double startSpan) {
        this.minSpan = minSpan;
        this.startSpan = startSpan;
    }

    private static Rect plot(Rect r) {
        return new Rect(r.x() + AXIS, r.y(), Math.max(10, r.w() - AXIS - NAMES), Math.max(10, r.h() - LABELS));
    }

    /** Shows the last `span` hours (or everything, if it's less). */
    public void zoom(double span) {
        double s = Math.max(minSpan, Math.min(span, Math.max(minSpan, domainEnd - domainStart)));
        viewEnd = domainEnd;
        viewStart = viewEnd - s;
        following = true;
        zoomed = span != startSpan;
    }

    /** The span shown now, in hours. */
    public double span() {
        return Double.isNaN(viewStart) ? startSpan : viewEnd - viewStart;
    }

    private void clampView() {
        double span = Math.max(minSpan, Math.min(viewEnd - viewStart, Math.max(minSpan, domainEnd - domainStart)));
        if (viewEnd > domainEnd) viewEnd = domainEnd;
        viewStart = viewEnd - span;
        if (viewStart < domainStart && domainEnd - domainStart >= span) {
            viewStart = domainStart;
            viewEnd = viewStart + span;
        }
    }

    // ---- input ----

    public boolean scroll(Rect r, double mx, double my, double amount) {
        Rect p = plot(r);
        if (!r.contains(mx, my) || Double.isNaN(viewStart)) return false;
        double t = viewStart + (mx - p.x()) / p.w() * (viewEnd - viewStart);
        double f = amount > 0 ? 0.8 : 1.25;
        viewStart = t - (t - viewStart) * f;
        viewEnd = t + (viewEnd - t) * f;
        zoomed = true;
        if (viewEnd - viewStart < minSpan) {
            double mid = (viewStart + viewEnd) / 2;
            viewStart = mid - minSpan / 2;
            viewEnd = mid + minSpan / 2;
        }
        clampView();
        following = viewEnd >= domainEnd - 1e-9;
        return true;
    }

    public boolean press(Rect r, double mx, double my) {
        if (!plot(r).contains(mx, my) || Double.isNaN(viewStart)) return false;
        dragging = true;
        dragX = mx;
        dragFrom = viewStart;
        dragTo = viewEnd;
        return true;
    }

    public boolean drag(Rect r, double mx) {
        if (!dragging) return false;
        double shift = (mx - dragX) / plot(r).w() * (dragTo - dragFrom);
        viewStart = dragFrom - shift;
        viewEnd = dragTo - shift;
        clampView();
        following = viewEnd >= domainEnd - 1e-9;
        return true;
    }

    public boolean release() {
        boolean was = dragging;
        dragging = false;
        return was;
    }

    // ---- drawing ----

    private static double niceStep(double range, int ticks) {
        double raw = range / Math.max(1, ticks);
        double mag = Math.pow(10, Math.floor(Math.log10(raw)));
        double n = raw / mag;
        return (n <= 1 ? 1 : n <= 2 ? 2 : n <= 5 ? 5 : 10) * mag;
    }

    private static final double[] TIME_STEPS = {1, 3, 6, 12, 24, 48, 168, 336};

    /** A moment marked on every pane: a faint line, more solid the more weight (0 to 1), and a tooltip row near it. */
    public record Marker(double time, double weight, Component tip) {
    }

    /** Markers packed closer than this (px) aren't drawn: they'd only grey the chart. */
    private static final int MARKER_GAP = 3;

    public void render(GuiGraphics g, UiContext ui, Rect r, List<Pane> panes, Clock clock) {
        render(g, ui, r, panes, clock, List.of());
    }

    public void render(GuiGraphics g, UiContext ui, Rect r, List<Pane> panes, Clock clock, List<Marker> markers) {
        var font = ui.font();
        Rect p = plot(r);
        // The data's time range sets the domain; the view starts as the latest startSpan hours.
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (Pane pane : panes) for (Series s : pane.series()) for (int i = 0; i < s.times().length; i++) {
            if (Double.isNaN(s.values()[i])) continue;
            lo = Math.min(lo, s.times()[i]);
            hi = Math.max(hi, s.times()[i]);
        }
        if (panes.isEmpty() || Double.isInfinite(lo)) {
            g.renderOutline(p.x(), p.y(), p.w(), p.h(), FRAME);
            return;
        }
        domainStart = lo;
        domainEnd = Math.max(hi, lo + minSpan);
        if (Double.isNaN(viewStart)) zoom(startSpan);
        else if (following) {
            // Live: the newest data at the right edge; until zoomed, as much as startSpan shows.
            double s = zoomed ? viewEnd - viewStart : startSpan;
            viewEnd = domainEnd;
            viewStart = viewEnd - s;
            clampView();
        } else clampView();
        double vs = viewStart, ve = viewEnd, span = ve - vs;

        int n = panes.size();
        int paneH = (p.h() - GAP * (n - 1)) / n;
        // Time ticks: the finest step that leaves room for labels.
        double step = TIME_STEPS[TIME_STEPS.length - 1];
        for (double st : TIME_STEPS) {
            if (st / span * p.w() >= 46) {
                step = st;
                break;
            }
        }
        List<Double> ticks = new ArrayList<>();
        for (double t = Math.ceil(vs / step) * step; t <= ve; t += step) ticks.add(t);

        int mx = ui.mouseX(), my = ui.mouseY();
        boolean hover = p.contains(mx, my) && !dragging;
        double hoverT = vs + (mx - p.x()) / (double) p.w() * span;
        List<Component> tip = new ArrayList<>();
        if (hover) tip.add(Component.literal(clock.full(hoverT)));
        // Markers in view, if they're far enough apart to read.
        List<Marker> shownMarkers = new ArrayList<>();
        double lastT = Double.NaN, gap = Double.POSITIVE_INFINITY;
        for (Marker m : markers) {
            if (m.time() < vs || m.time() > ve) continue;
            if (!Double.isNaN(lastT)) gap = Math.min(gap, m.time() - lastT);
            lastT = m.time();
            shownMarkers.add(m);
        }
        if (gap / span * p.w() < MARKER_GAP) shownMarkers.clear();
        if (hover) {
            for (Marker m : shownMarkers) if (Math.abs(xOf(p, m.time(), vs, ve) - mx) <= 2) tip.add(m.tip());
        }

        for (int k = 0; k < n; k++) {
            Pane pane = panes.get(k);
            Rect pr = new Rect(p.x(), p.y() + k * (paneH + GAP), p.w(), paneH);
            // y range over everything stored, so zooming never rescales.
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            for (Series s : pane.series()) for (double v : s.values()) {
                if (Double.isNaN(v)) continue;
                min = Math.min(min, v);
                max = Math.max(max, v);
            }
            if (Double.isInfinite(min)) {
                min = 0;
                max = 1;
            }
            if (pane.fromZero() && min > 0) min = 0;
            if (max - min < 1e-9) {
                max += Math.max(1e-3, Math.abs(max) * 0.1);
                min -= pane.fromZero() ? 0 : Math.max(1e-3, Math.abs(min) * 0.1);
            }
            double ys = niceStep(max - min, 3);
            double ymin = Math.floor(min / ys) * ys, ymax = Math.ceil(max / ys) * ys;
            // Never finer than the labels can say: a step whose ends read the same ("445", "445") is
            // widened to the next round one until they differ, so a grid line is always a whole label apart.
            for (int i = 0; i < 12 && pane.axis().apply(ymin).equals(pane.axis().apply(ymin + ys)); i++) {
                ys = niceStep(ys * 1.01, 1);
                ymin = Math.floor(min / ys) * ys;
                ymax = Math.ceil(max / ys) * ys;
            }
            if (ymax <= ymin) ymax = ymin + ys;
            if (pane.fromZero()) ymin = Math.max(0, ymin);

            g.fill(pr.x(), pr.y(), pr.right(), pr.bottom(), 0x40000000);
            // Every step gets a grid line; labels only as many as fit a line apart, the top always.
            int steps = (int) Math.round((ymax - ymin) / ys);
            double room = (pr.h() - 4) / (double) Math.max(1, steps);
            int every = (int) Math.max(1, Math.ceil(LABEL_GAP / room));
            for (int i = 0; i <= steps; i++) {
                double y = ymin + i * ys;
                int py = yOf(pr, y, ymin, ymax);
                g.fill(pr.x() + 1, py, pr.right() - 1, py + 1, GRID);
                boolean top = i == steps, labelled = top || (i % every == 0 && (steps - i) * room >= LABEL_GAP);
                if (!labelled) continue;
                String label = pane.axis().apply(Math.abs(y) < ys / 1e6 ? 0 : y);
                g.drawString(font, label, pr.x() - 4 - font.width(label), py - 4, DIM);
            }
            for (double t : ticks) {
                int x = xOf(pr, t, vs, ve);
                g.fill(x, pr.y() + 1, x + 1, pr.bottom() - 1, GRID);
            }
            for (Marker m : shownMarkers) {
                int x = xOf(pr, m.time(), vs, ve);
                int alpha = 0x18 + (int) Math.round(0x60 * Math.max(0, Math.min(1, m.weight())));
                g.fill(x, pr.y() + 1, x + 1, pr.bottom() - 1, alpha << 24 | 0xFFFFFF);
            }
            g.renderOutline(pr.x(), pr.y(), pr.w(), pr.h(), FRAME);

            g.enableScissor(pr.x() + 1, pr.y() + 1, pr.right() - 1, pr.bottom() - 1);
            for (Series s : pane.series()) draw(g, pr, s, vs, ve, ymin, ymax);
            g.disableScissor();

            int ny = pr.y() + 2;
            for (Series s : pane.series()) {
                ui.text(g, Component.literal(s.name()), pr.right() + 5, ny, r.right() - pr.right() - 5, s.colour());
                ny += 10;
            }
            if (hover) {
                for (Series s : pane.series()) {
                    double v = nearest(s, hoverT, Math.max(span / p.w() * 6, 1.01));
                    tip.add(Rows.named(s.name(), Component.literal(Double.isNaN(v) ? "—" : s.format().apply(v))).withColor(s.colour()));
                }
            }
        }
        for (double t : ticks) {
            String label = clock.label(t, step);
            int x = xOf(p, t, vs, ve);
            g.drawString(font, label, Math.max(p.x(), Math.min(p.right() - font.width(label), x - font.width(label) / 2)), p.bottom() + 3, DIM);
        }
        if (hover) {
            g.fill(mx, p.y(), mx + 1, p.bottom(), GUIDE);
            ui.tooltip(tip);
        }
    }

    private static int xOf(Rect r, double t, double vs, double ve) {
        return r.x() + (int) Math.round((t - vs) / (ve - vs) * (r.w() - 1));
    }

    private static int yOf(Rect r, double v, double min, double max) {
        double f = (v - min) / (max - min);
        return r.bottom() - 2 - (int) Math.round(f * (r.h() - 4));
    }

    private static double nearest(Series s, double t, double within) {
        double best = Double.NaN, dist = within;
        for (int i = 0; i < s.times().length; i++) {
            double d = Math.abs(s.times()[i] - t);
            if (d <= dist && !Double.isNaN(s.values()[i])) {
                dist = d;
                best = s.values()[i];
            }
        }
        return best;
    }

    /** Lines between points; where several points share a pixel column, that column's min to max. */
    private static void draw(GuiGraphics g, Rect r, Series s, double vs, double ve, double ymin, double ymax) {
        double[] ts = s.times(), vals = s.values();
        int lastX = Integer.MIN_VALUE, lastY = 0, colX = Integer.MIN_VALUE, colMin = 0, colMax = 0;
        boolean joined = false;
        double pad = (ve - vs) * 0.02;
        int sparse = 0;
        for (int i = 0; i < ts.length; i++) if (ts[i] >= vs && ts[i] <= ve && !Double.isNaN(vals[i])) sparse++;
        boolean dots = sparse > 0 && sparse <= r.w() / 8;
        for (int i = 0; i < ts.length; i++) {
            double v = vals[i];
            if (Double.isNaN(v)) {
                joined = false;
                continue;
            }
            if (ts[i] < vs - pad * 50 || ts[i] > ve + pad * 50) {
                joined = false;
                continue;
            }
            int x = xOf(r, ts[i], vs, ve), y = yOf(r, v, ymin, ymax);
            if (x == colX) {
                colMin = Math.min(colMin, y);
                colMax = Math.max(colMax, y);
                g.fill(x, colMin, x + 1, colMax + 1, s.colour());
                lastY = y;
                continue;
            }
            if (joined) line(g, lastX, lastY, x, y, s.colour(), s.dashed());
            if (dots) g.fill(x - 1, y - 1, x + 2, y + 2, s.colour());
            colX = x;
            colMin = colMax = y;
            lastX = x;
            lastY = y;
            joined = true;
        }
    }

    private static void line(GuiGraphics g, int x0, int y0, int x1, int y1, int colour, boolean dashed) {
        int steps = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
        if (steps == 0) return;
        if (steps > 4000) return; // far off-screen: nothing to see
        int px = x0, py = y0;
        for (int i = 1; i <= steps; i++) {
            int x = x0 + (int) Math.round((x1 - x0) * (double) i / steps);
            int y = y0 + (int) Math.round((y1 - y0) * (double) i / steps);
            if (!dashed || (i / 3) % 2 == 0) g.fill(Math.min(px, x), Math.min(py, y), Math.max(px, x) + 1, Math.max(py, y) + 1, colour);
            px = x;
            py = y;
        }
    }
}
