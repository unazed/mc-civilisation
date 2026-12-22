package dev.concord.client.ui;

import dev.concord.sim.logistics.Routes;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Boxes on a grid with lines between them. Nodes sit in cells, edges follow their routes (see
 * Routes: half cells, lanes for lines that share a stretch) and end in an arrow, or one at each end. Drag to move the
 * picture about (kept by key for the session), click a node to select it: its lines go white and
 * the rest dim. The picture starts centred. With linking on, dragging from a node pulls a line out
 * of it instead: the nodes it may be dropped on light up, the rest dim, and a drop on one calls
 * back. Groups (nodes sharing a room) are drawn as a dashed box round their nodes: only a picture,
 * never a node of their own.
 */
public final class Graph {
    /**
     * filled: drawn solid (hollow otherwise). note: a line under the node in amber, which also
     * outlines it (null for none). hidden: its title and sub are drawn in the enchanting table's signs.
     * titleText, subText: drawn instead of title and sub when given, with their own styling (a
     * good's name partly in signs); icon: before them (may be empty); title stays the plain text for fitting beside neighbours.
     */
    public record Node(String id, int col, int row, String title, String sub, boolean filled, String note, boolean hidden,
                       net.minecraft.network.chat.Component titleText, net.minecraft.network.chat.Component subText, ItemStack icon) {
        public Node(String id, int col, int row, String title, String sub, boolean filled, String note, boolean hidden,
                    net.minecraft.network.chat.Component titleText, net.minecraft.network.chat.Component subText) {
            this(id, col, row, title, sub, filled, note, hidden, titleText, subText, ItemStack.EMPTY);
        }

        public Node(String id, int col, int row, String title, String sub, boolean filled, String note, boolean hidden) {
            this(id, col, row, title, sub, filled, note, hidden, null, null, ItemStack.EMPTY);
        }

        public Node(String id, int col, int row, String title, String sub, boolean filled, String note) {
            this(id, col, row, title, sub, filled, note, false);
        }
    }

    /**
     * both: an arrow at each end. label is drawn beside one of the edge's stretches, clear of boxes and other
     * labels (null for none), after icons of what goes along it (at most three, then how many more).
     */
    public record Edge(String from, String to, boolean dashed, boolean both, String label, Routes.Route route, int tint, List<ItemStack> icons, int more) {
        public Edge(String from, String to, boolean dashed, boolean both, String label, Routes.Route route, int tint) {
            this(from, to, dashed, both, label, route, tint, List.of(), 0);
        }

        /** With icons of these: the first three that have one, and the rest counted. */
        public Edge carrying(List<ItemStack> goods) {
            List<ItemStack> first = goods.stream().filter(i -> !i.isEmpty()).limit(ICONS).toList();
            return new Edge(from, to, dashed, both, label, route, tint, first, goods.size() - first.size());
        }

        public Edge(String from, String to, boolean dashed, boolean both, String label, Routes.Route route) {
            this(from, to, dashed, both, label, route, 0);
        }
    }

    public static final int NODE_H = 24;
    private static final int DEFAULT_NODE_W = 72;
    private static final int DEFAULT_STEP_X = 56, STEP_Y = 32, LANE = 3, CLICK = 3, GROUP_PAD = 4, ICONS = 3, STRIP = 14, TICK = 8;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, AMBER = 0xFFE0C060, FILL = 0xFF3A3A3A, BACK = 0x40000000,
            LINK = 0xFFA0C8FF;
    private static final Map<String, int[]> PAN = new HashMap<>();

    /** What each graph's toggles are set to, for the session. */
    private static final Map<String, Boolean> SHOWN = new HashMap<>();

    /** A thing the picture can show or leave out: a coloured tick box over it. */
    public record Toggle(String key, net.minecraft.network.chat.Component name, int colour, boolean on) {
    }

    private String toggleKey = "";
    private List<Toggle> toggles = List.of();

    private final String key;
    /** Half the distance between columns: wider for long edge labels. */
    private int stepX = DEFAULT_STEP_X, nodeW = DEFAULT_NODE_W;
    private List<Node> nodes = List.of();
    private List<Edge> edges = List.of();
    private List<List<String>> groups = List.of();
    private List<Tag> tags = List.of();
    private String selected;
    private Consumer<String> onSelect = id -> {
    };
    private boolean pressed, moved;
    private double pressX, pressY, lastX, lastY;
    private boolean linking, labelsWhenPicked;
    private BiPredicate<String, String> canLink = (a, b) -> false;
    private BiConsumer<String, String> onLink = (a, b) -> {
    };
    /** The node a link is being pulled out of, while one is. */
    private String linkFrom;

    public Graph(String key) {
        this.key = key;
    }

    /** Boxes so wide (72 px unless said), for titles that shouldn't be cut; set the spacing to suit. */
    public Graph width(int nodeW) {
        this.nodeW = nodeW;
        return this;
    }

    /** Columns further apart (half the distance between their middles), for long edge labels. */
    public Graph spacing(int stepX) {
        this.stepX = stepX;
        return this;
    }

    /** Tick boxes in a strip over the picture; scope: what they're kept by for the session (graphs may share one). Ask {@link #shows}. */
    public Graph toggles(String scope, List<Toggle> toggles) {
        toggleKey = scope;
        this.toggles = toggles;
        return this;
    }

    public boolean shows(String toggle) {
        for (Toggle t : toggles) if (t.key().equals(toggle)) return SHOWN.getOrDefault(toggleKey + ">" + toggle, t.on());
        return false;
    }

    /** The picture's own part of the space: under the toggles. */
    private Rect under(Rect r) {
        return toggles.isEmpty() ? r : r.below(STRIP, 0);
    }

    /** Each toggle's box and name, in a row along the top. */
    private List<Rect> toggleRects(Font font, Rect r) {
        List<Rect> out = new ArrayList<>();
        int x = r.x();
        for (Toggle t : toggles) {
            int w = TICK + 3 + font.width(t.name());
            out.add(new Rect(x, r.y() + 1, w, 10));
            x += w + 10;
        }
        return out;
    }

    /** A toggle under the click, flipped. */
    private boolean toggle(Rect r, double x, double y) {
        List<Rect> at = toggleRects(net.minecraft.client.Minecraft.getInstance().font, r);
        for (int i = 0; i < at.size(); i++) {
            if (!at.get(i).contains(x, y)) continue;
            String k = toggles.get(i).key();
            SHOWN.put(toggleKey + ">" + k, !shows(k));
            return true;
        }
        return false;
    }

    /** Lines' labels and icons only for the picked box's lines, for a busy picture; the icons for all with the toggle "items" on. */
    public Graph labelsWhenPicked() {
        labelsWhenPicked = true;
        return this;
    }

    public Graph onSelect(Consumer<String> onSelect) {
        this.onSelect = onSelect;
        return this;
    }

    /** Which pairs of nodes (from, to) a pulled line may join, and what a drop does. */
    public Graph links(BiPredicate<String, String> canLink, BiConsumer<String, String> onLink) {
        this.canLink = canLink;
        this.onLink = onLink;
        return this;
    }

    /** Whether dragging from a node pulls out a link (it moves the picture otherwise). */
    public void linking(boolean on) {
        linking = on;
        if (!on) linkFrom = null;
    }

    /** New nodes and edges; the selection stays if its node is still there. */
    public void set(List<Node> nodes, List<Edge> edges) {
        this.nodes = nodes;
        this.edges = edges;
        if (selected != null && node(selected) == null) select(null);
    }

    /** A word under a node's left corner (what comes in from off the picture) or its right one (what leaves it), with a tooltip. */
    public record Tag(String node, boolean right, String text, int colour, List<net.minecraft.network.chat.Component> tip) {
    }

    public void tags(List<Tag> tags) {
        this.tags = tags;
    }

    /** Nodes drawn in one box each (lay them out next to each other: see Layout's groups). */
    public void groups(List<List<String>> groups) {
        this.groups = groups;
    }

    public String selected() {
        return selected;
    }

    public void select(String id) {
        if (java.util.Objects.equals(id, selected)) return;
        selected = id;
        onSelect.accept(id);
    }

    private Node node(String id) {
        for (Node n : nodes) if (n.id().equals(id)) return n;
        return null;
    }

    // ---- geometry ----

    private int[] pan() {
        return PAN.computeIfAbsent(key, k -> new int[2]);
    }

    /** Where half cell (0, 0) is drawn: the picture centred in r, moved by the pan. */
    private int[] origin(Rect r) {
        int cols = 0, rows = 0;
        for (Node n : nodes) {
            cols = Math.max(cols, n.col() + 1);
            rows = Math.max(rows, n.row() + 1);
        }
        int[] pan = pan();
        int maxX = cols * stepX + r.w() / 2 - nodeW / 2, maxY = rows * STEP_Y + r.h() / 2 - NODE_H / 2;
        pan[0] = Math.max(-maxX, Math.min(maxX, pan[0]));
        pan[1] = Math.max(-maxY, Math.min(maxY, pan[1]));
        return new int[]{r.x() + r.w() / 2 - cols * stepX + pan[0], r.y() + r.h() / 2 - rows * STEP_Y + pan[1]};
    }

    private Rect box(int[] o, Node n) {
        return new Rect(o[0] + (2 * n.col() + 1) * stepX - nodeW / 2, o[1] + (2 * n.row() + 1) * STEP_Y - NODE_H / 2, nodeW, NODE_H);
    }

    private Node at(Rect r, double x, double y) {
        if (!r.contains(x, y)) return null;
        int[] o = origin(r);
        for (Node n : nodes) if (box(o, n).contains(x, y)) return n;
        return null;
    }

    // ---- input ----

    /** A press inside r starts a drag of the picture (or a click, if it doesn't move). */
    public boolean press(Rect r, double x, double y) {
        if (toggle(r, x, y)) return true;
        r = under(r);
        if (!r.contains(x, y)) return false;
        pressed = true;
        moved = false;
        pressX = lastX = x;
        pressY = lastY = y;
        Node n = linking ? at(r, x, y) : null;
        linkFrom = n == null ? null : n.id();
        return true;
    }

    public boolean drag(Rect r, double x, double y) {
        r = under(r);
        if (!pressed) return false;
        if (!moved && Math.abs(x - pressX) < CLICK && Math.abs(y - pressY) < CLICK) return true;
        moved = true;
        if (linkFrom != null) {
            lastX = x;
            lastY = y;
            return true;
        }
        int[] pan = pan();
        int mx = (int) Math.round(x - lastX), my = (int) Math.round(y - lastY);
        pan[0] += mx;
        pan[1] += my;
        lastX += mx;
        lastY += my;
        return true;
    }

    /** Ends a press; one that didn't move selects the node under it, or nothing. */
    public boolean release(Rect r) {
        r = under(r);
        if (!pressed) return false;
        pressed = false;
        String from = linkFrom;
        linkFrom = null;
        if (!moved) {
            Node n = at(r, pressX, pressY);
            select(n == null ? null : n.id());
        } else if (from != null) {
            Node n = at(r, lastX, lastY);
            if (n != null && !n.id().equals(from) && canLink.test(from, n.id())) onLink.accept(from, n.id());
        }
        return true;
    }

    // ---- drawing ----

    public void render(GuiGraphics g, UiContext ui, Rect r) {
        List<Rect> strip = toggleRects(ui.font(), r);
        for (int i = 0; i < strip.size(); i++) {
            Toggle t = toggles.get(i);
            Rect at = strip.get(i);
            boolean on = shows(t.key());
            g.renderOutline(at.x(), at.y(), TICK, TICK, t.colour());
            if (on) g.fill(at.x() + 2, at.y() + 2, at.x() + TICK - 2, at.y() + TICK - 2, t.colour());
            g.drawString(ui.font(), t.name(), at.x() + TICK + 3, at.y(), on ? t.colour() : at.contains(ui.mouseX(), ui.mouseY()) ? WHITE : GREY);
        }
        r = under(r);
        g.fill(r.x(), r.y(), r.right(), r.bottom(), BACK);
        g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
        int[] o = origin(r);
        Font font = ui.font();
        for (List<String> group : groups) {
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE;
            for (String id : group) {
                Node n = node(id);
                if (n == null) continue;
                Rect b = box(o, n);
                x0 = Math.min(x0, b.x());
                y0 = Math.min(y0, b.y());
                x1 = Math.max(x1, b.right());
                y1 = Math.max(y1, b.bottom());
            }
            if (x0 > x1) continue;
            x0 -= GROUP_PAD;
            y0 -= GROUP_PAD;
            x1 += GROUP_PAD;
            y1 += GROUP_PAD;
            line(g, x0, y0, x1, y0, true, DIM);
            line(g, x0, y1, x1, y1, true, DIM);
            line(g, x0, y0, x0, y1, true, DIM);
            line(g, x1, y0, x1, y1, true, DIM);
        }
        // Lines first (the selection's on top), then labels, each clear of the boxes, the other lines and the labels before it.
        List<int[][]> shapes = new ArrayList<>();
        for (Edge e : edges) shapes.add(shape(o, e));
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < edges.size(); i++) {
                Edge e = edges.get(i);
                if (shapes.get(i) != null && touches(e) == (pass == 1)) lines(g, e, shapes.get(i), colour(e));
            }
        }
        List<Rect> labels = new ArrayList<>();
        for (Node n : nodes) labels.add(box(o, n));
        for (int i = 0; i < edges.size(); i++) {
            Edge e = edges.get(i);
            boolean quiet = labelsWhenPicked && !touches(e);
            String text = quiet || e.label() == null ? "" : e.label();
            List<ItemStack> icons = quiet && !shows("items") ? List.of() : e.icons();
            String more = e.more() > 0 && !icons.isEmpty() ? "+" + e.more() : "";
            if (text.isEmpty() && icons.isEmpty() || shapes.get(i) == null) continue;
            List<Rect> taken = new ArrayList<>(labels);
            for (int k = 0; k < edges.size(); k++) {
                int[][] other = shapes.get(k);
                if (k == i || other == null) continue;
                for (int j = 0; j + 1 < other[0].length; j++) {
                    taken.add(new Rect(Math.min(other[0][j], other[0][j + 1]) - 1, Math.min(other[1][j], other[1][j + 1]) - 1,
                            Math.abs(other[0][j + 1] - other[0][j]) + 3, Math.abs(other[1][j + 1] - other[1][j]) + 3));
                }
            }
            int iconsW = icons.size() * (Icon.SIZE + 1) + (more.isEmpty() ? 0 : font.width(more) + 1) + (icons.isEmpty() || text.isEmpty() ? 0 : 3);
            Rect at = labelSpot(iconsW + font.width(text), shapes.get(i)[0], shapes.get(i)[1], taken);
            labels.add(at);
            int lx = at.x() + 1;
            for (ItemStack icon : icons) {
                Icon.draw(g, icon, lx, at.y(), Icon.SIZE);
                lx += Icon.SIZE + 1;
            }
            if (!more.isEmpty()) g.drawString(font, more, lx, at.y() + 1, colour(e));
            g.drawString(font, text, at.x() + 1 + iconsW, at.y() + 1, colour(e));
        }
        boolean pulling = pressed && moved && linkFrom != null;
        Node hover = pressed && moved && !pulling ? null : at(r, ui.mouseX(), ui.mouseY());
        if (pulling && node(linkFrom) != null) {
            // The line being pulled: across from its node's middle, then down to the mouse.
            Rect b = box(o, node(linkFrom));
            int sx = b.x() + b.w() / 2, sy = b.y() + b.h() / 2;
            line(g, sx, sy, ui.mouseX(), sy, false, LINK);
            line(g, ui.mouseX(), sy, ui.mouseX(), ui.mouseY(), false, LINK);
        }
        List<String> titles = new ArrayList<>();
        for (Node n : nodes) titles.add(n.title());
        for (Node n : nodes) {
            Rect b = box(o, n);
            boolean target = pulling && !n.id().equals(linkFrom) && canLink.test(linkFrom, n.id());
            boolean dim = pulling && !target && !n.id().equals(linkFrom);
            if (n.filled() && !dim) g.fill(b.x(), b.y(), b.right(), b.bottom(), FILL);
            if (n == hover && (!pulling || target)) g.fill(b.x(), b.y(), b.right(), b.bottom(), 0x30FFFFFF);
            boolean chosen = n.id().equals(selected);
            g.renderOutline(b.x(), b.y(), b.w(), b.h(), target ? LINK : dim ? DIM : chosen ? WHITE : n.note() != null ? AMBER : n.filled() ? GREY : DIM);
            if (chosen) g.renderOutline(b.x() - 1, b.y() - 1, b.w() + 2, b.h() + 2, WHITE);
            if (n.hidden()) {
                g.enableScissor(b.x() + 4, b.y() + 2, b.right() - 4, b.bottom() - 1);
                g.drawString(font, dev.concord.Glyphs.of(n.title()), b.x() + 4, b.y() + 3, GREY);
                g.drawString(font, dev.concord.Glyphs.of(n.sub()), b.x() + 4, b.y() + 13, DIM);
                g.disableScissor();
            } else {
                Icon.draw(g, n.icon(), b.x() + 3, b.y() + 4, 16);
                int tx = b.x() + (n.icon().isEmpty() ? 4 : 22), tw = b.right() - 4 - tx;
                if (n.titleText() != null) Page.text(g, font, n.titleText(), tx, b.y() + 3, tw, dim ? DIM : WHITE);
                else Page.text(g, font, n.title(), tx, b.y() + 3, tw, dim ? DIM : WHITE, titles);
                if (n.subText() != null) Page.text(g, font, n.subText(), tx, b.y() + 13, tw, dim ? DIM : GREY);
                else Page.text(g, font, n.sub(), tx, b.y() + 13, tw, dim ? DIM : GREY);
            }
            if (n.note() != null) g.drawString(font, n.note(), b.x() + b.w() / 2 - font.width(n.note()) / 2, b.bottom() + 2, AMBER);
        }
        for (Tag t : tags) {
            Node n = node(t.node());
            if (n == null) continue;
            Rect b = box(o, n);
            int w = font.width(t.text());
            Rect at = new Rect(t.right() ? b.right() - w : b.x(), b.bottom() + 2, w, 9);
            g.drawString(font, t.text(), at.x(), at.y(), t.colour());
            if (!pulling && r.contains(ui.mouseX(), ui.mouseY())) ui.tooltipIf(at, t.tip());
        }
        g.disableScissor();
    }

    private boolean touches(Edge e) {
        return selected != null && (e.from().equals(selected) || e.to().equals(selected));
    }

    /** An edge's colour: its tint if it has one (dimmed when something else is picked), else white, grey or dim. */
    private int colour(Edge e) {
        if (e.tint() != 0) return touches(e) || selected == null ? e.tint() : 0x70000000 | (e.tint() & 0xFFFFFF);
        return touches(e) ? WHITE : selected == null ? GREY : DIM;
    }

    /** An edge's corners on screen, its ends at the boxes' edges: {xs, ys}, or null without a route. */
    private int[][] shape(int[] o, Edge e) {
        Routes.Route route = e.route();
        if (route == null) return null;
        int n = route.xs().length;
        int[] xs = new int[n], ys = new int[n];
        for (int i = 0; i < n; i++) {
            xs[i] = o[0] + route.xs()[i] * stepX;
            ys[i] = o[1] + route.ys()[i] * STEP_Y;
            // A stretch in a lane moves sideways, so each corner takes the lanes of the stretches that meet there.
            for (int s = Math.max(0, i - 1); s <= Math.min(n - 2, i); s++) {
                if (route.ys()[s] == route.ys()[s + 1]) ys[i] += route.lanes()[s] * LANE;
                else xs[i] += route.lanes()[s] * LANE;
            }
        }
        if (route.ys()[0] == route.ys()[1]) xs[0] += Integer.signum(xs[1] - xs[0]) * nodeW / 2;
        else ys[0] += Integer.signum(ys[1] - ys[0]) * NODE_H / 2;
        if (route.ys()[n - 1] == route.ys()[n - 2]) xs[n - 1] -= Integer.signum(xs[n - 1] - xs[n - 2]) * nodeW / 2;
        else ys[n - 1] -= Integer.signum(ys[n - 1] - ys[n - 2]) * NODE_H / 2;
        return new int[][]{xs, ys};
    }

    private static void lines(GuiGraphics g, Edge e, int[][] shape, int colour) {
        int[] xs = shape[0], ys = shape[1];
        int n = xs.length;
        for (int i = 0; i + 1 < n; i++) line(g, xs[i], ys[i], xs[i + 1], ys[i + 1], e.dashed(), colour);
        arrow(g, xs[n - 1], ys[n - 1], Integer.signum(xs[n - 1] - xs[n - 2]), Integer.signum(ys[n - 1] - ys[n - 2]), colour);
        if (e.both()) arrow(g, xs[0], ys[0], Integer.signum(xs[0] - xs[1]), Integer.signum(ys[0] - ys[1]), colour);
    }

    /**
     * Where an edge's label goes: beside a stretch (above or below one that runs across, right or
     * left of one that runs down), at its middle or a quarter of the way from either end, the
     * longest stretch first: the first spot clear of everything in taken. With none clear, the
     * first spot tried.
     */
    private static Rect labelSpot(int width, int[] xs, int[] ys, List<Rect> taken) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i + 1 < xs.length; i++) order.add(i);
        order.sort((a, b) -> length(xs, ys, b) - length(xs, ys, a));
        Rect first = null;
        int w = width + 2;
        for (int i : order) {
            for (int quarter : new int[]{2, 1, 3}) {
                int mx = xs[i] + (xs[i + 1] - xs[i]) * quarter / 4, my = ys[i] + (ys[i + 1] - ys[i]) * quarter / 4;
                Rect[] spots = ys[i] == ys[i + 1]
                        ? new Rect[]{new Rect(mx - w / 2, my - 11, w, 10), new Rect(mx - w / 2, my + 2, w, 10)}
                        : new Rect[]{new Rect(mx + 3, my - 5, w, 10), new Rect(mx - w - 3, my - 5, w, 10)};
                for (Rect spot : spots) {
                    if (first == null) first = spot;
                    boolean clear = true;
                    for (Rect t : taken) {
                        if (spot.x() < t.right() && t.x() < spot.right() && spot.y() < t.bottom() && t.y() < spot.bottom()) {
                            clear = false;
                            break;
                        }
                    }
                    if (clear) return spot;
                }
            }
        }
        return first;
    }

    private static int length(int[] xs, int[] ys, int i) {
        return Math.abs(xs[i + 1] - xs[i]) + Math.abs(ys[i + 1] - ys[i]);
    }

    /** A one pixel line along a row or a column; dashed is two on, two off. */
    private static void line(GuiGraphics g, int x1, int y1, int x2, int y2, boolean dashed, int colour) {
        int dx = Integer.signum(x2 - x1), dy = Integer.signum(y2 - y1), len = Math.abs(x2 - x1) + Math.abs(y2 - y1);
        if (!dashed) {
            g.fill(Math.min(x1, x2), Math.min(y1, y2), Math.max(x1, x2) + 1, Math.max(y1, y2) + 1, colour);
            return;
        }
        for (int i = 0; i <= len; i += 4) {
            int ax = x1 + dx * i, ay = y1 + dy * i, bx = x1 + dx * Math.min(len, i + 1), by = y1 + dy * Math.min(len, i + 1);
            g.fill(Math.min(ax, bx), Math.min(ay, by), Math.max(ax, bx) + 1, Math.max(ay, by) + 1, colour);
        }
    }

    /** A small head with its point at (x, y), facing (dx, dy). */
    private static void arrow(GuiGraphics g, int x, int y, int dx, int dy, int colour) {
        for (int k = 1; k <= 3; k++) {
            int cx = x - dx * k, cy = y - dy * k;
            if (dx != 0) g.fill(cx, cy - k, cx + 1, cy + k + 1, colour);
            else g.fill(cx - k, cy, cx + k + 1, cy + 1, colour);
        }
    }
}
