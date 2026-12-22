package dev.concord.client.ui;

import dev.concord.sim.logistics.Labels;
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
    private static final int DEFAULT_STEP_X = 56, STEP_Y = 32, LANE = 5, CLICK = 3, GROUP_PAD = 4, ICONS = 3, STRIP = 18;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, AMBER = 0xFFE0C060, FILL = 0xFF3A3A3A, BACK = 0x40000000,
            LINK = 0xFFA0C8FF;
    private static final Map<String, int[]> PAN = new HashMap<>();

    /** What each graph's selector is set to, for the session ("": nothing). */
    private static final Map<String, String> SHOWN = new HashMap<>();

    /** A thing the lines can show, picked one at a time in the selector over the picture. */
    public record Choice(String key, net.minecraft.network.chat.Component name) {
    }

    private String choiceKey = "", first = "";
    private List<Choice> choices = List.of();

    private final String key;
    /** Half the distance between columns: wider for long edge labels. */
    private int stepX = DEFAULT_STEP_X, nodeW = DEFAULT_NODE_W;
    private List<Node> nodes = List.of();
    private List<Edge> edges = List.of();
    private List<List<String>> groups = List.of();
    private List<Tag> tags = List.of();
    private String selected;
    /** The line picked instead of a node (all of them between the same two nodes, the same way), or null. */
    private Line line;
    private boolean picksLines;

    /** The lines from one node to another. */
    public record Line(String from, String to) {
        boolean is(Edge e) {
            return e.from().equals(from) && e.to().equals(to);
        }
    }

    /** How near the pointer has to be to a line to be on it. */
    private static final int NEAR = 3;
    /** Where each edge's label was last drawn: the label's its line too. */
    private final Map<Line, Rect> labelAt = new HashMap<>();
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

    /**
     * A selector over the picture for what the lines show: one thing at a time, or nothing (a click on the one
     * that's on). scope: what it's kept by for the session (graphs may share one); first: what it starts on ("":
     * nothing). Ask {@link #shows}.
     */
    public Graph choices(String scope, String first, List<Choice> choices) {
        choiceKey = scope;
        this.first = first;
        this.choices = choices;
        return this;
    }

    public boolean shows(String choice) {
        return SHOWN.getOrDefault(choiceKey, first).equals(choice);
    }

    /** The picture's own part of the space: under the selector. */
    private Rect under(Rect r) {
        return choices.isEmpty() ? r : r.below(STRIP, 0);
    }

    /** The selector's parts, side by side along the top. */
    private List<Rect> choiceRects(Font font, Rect r) {
        List<Rect> out = new ArrayList<>();
        int x = r.x();
        for (Choice t : choices) {
            int w = font.width(t.name()) + 10;
            out.add(new Rect(x, r.y(), w, 14));
            x += w - 1; // they share an edge
        }
        return out;
    }

    private boolean choose(Rect r, double x, double y) {
        List<Rect> at = choiceRects(net.minecraft.client.Minecraft.getInstance().font, r);
        for (int i = 0; i < at.size(); i++) {
            if (!at.get(i).contains(x, y)) continue;
            String k = choices.get(i).key();
            SHOWN.put(choiceKey, shows(k) ? "" : k);
            return true;
        }
        return false;
    }

    /** Lines' labels and icons only for the picked box's lines, for a busy picture; the icons for all with "items" chosen. */
    public Graph labelsWhenPicked() {
        labelsWhenPicked = true;
        return this;
    }

    /** A line can be clicked as well as a node: {@link #line} says which is. */
    public Graph picksLines() {
        picksLines = true;
        return this;
    }

    /** The line that's picked, or null. */
    public Line line() {
        return line;
    }

    /** The line under the pointer (the nearest), or null: none, or a node's there. */
    private Line lineAt(Rect r, double x, double y) {
        if (!picksLines || !r.contains(x, y) || at(r, x, y) != null) return null;
        for (var e : labelAt.entrySet()) if (e.getValue().contains(x, y)) return e.getKey();
        int[] o = origin(r);
        int least = NEAR + 1;
        Line best = null;
        for (Edge e : edges) {
            int[][] shape = shape(o, e);
            int far = shape == null ? least : Labels.distance(shape[0], shape[1], x, y);
            if (far >= least) continue;
            least = far;
            best = new Line(e.from(), e.to());
        }
        return best;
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
        if (line != null && edges.stream().noneMatch(line::is)) line = null;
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
        line = null;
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
        if (choose(r, x, y)) return true;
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
            Line on = lineAt(r, pressX, pressY);
            select(n == null ? null : n.id());
            line = on;
        } else if (from != null) {
            Node n = at(r, lastX, lastY);
            if (n != null && !n.id().equals(from) && canLink.test(from, n.id())) onLink.accept(from, n.id());
        }
        return true;
    }

    // ---- drawing ----

    public void render(GuiGraphics g, UiContext ui, Rect r) {
        List<Rect> strip = choiceRects(ui.font(), r);
        int picked = -1;
        for (int i = 0; i < strip.size(); i++) {
            Rect at = strip.get(i);
            boolean on = shows(choices.get(i).key());
            if (on) picked = i;
            g.fill(at.x(), at.y(), at.right(), at.bottom(), on ? FILL : BACK);
            g.renderOutline(at.x(), at.y(), at.w(), at.h(), DIM);
            g.drawString(ui.font(), choices.get(i).name(), at.x() + 5, at.y() + 3, on || at.contains(ui.mouseX(), ui.mouseY()) ? WHITE : GREY);
        }
        if (picked >= 0) g.renderOutline(strip.get(picked).x(), strip.get(picked).y(), strip.get(picked).w(), strip.get(picked).h(), WHITE);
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
        Line over = pressed && moved ? null : lineAt(r, ui.mouseX(), ui.mouseY());
        labelAt.clear();
        List<int[][]> shapes = new ArrayList<>();
        for (Edge e : edges) shapes.add(shape(o, e));
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < edges.size(); i++) {
                Edge e = edges.get(i);
                if (shapes.get(i) != null && touches(e) == (pass == 1)) lines(g, e, shapes.get(i), over != null && over.is(e) ? LINK : colour(e));
            }
        }
        List<Labels.Taken> taken = new ArrayList<>();
        for (Node n : nodes) {
            Rect b = box(o, n);
            // Its note or tags are under it.
            boolean under = n.note() != null || tags.stream().anyMatch(t -> t.node().equals(n.id()));
            taken.add(new Labels.Taken(b.x() - 1, b.y() - 1, b.w() + 2, b.h() + 2 + (under ? 11 : 0), true));
        }
        for (int[][] shape : shapes) if (shape != null) taken.addAll(Labels.line(shape[0], shape[1]));
        for (int i = 0; i < edges.size(); i++) {
            Edge e = edges.get(i);
            boolean quiet = labelsWhenPicked && !touches(e);
            String text = quiet || e.label() == null ? "" : e.label();
            List<ItemStack> icons = quiet && !shows("items") ? List.of() : e.icons();
            String more = e.more() > 0 && !icons.isEmpty() ? "+" + e.more() : "";
            if (text.isEmpty() && icons.isEmpty() || shapes.get(i) == null) continue;
            int iconsW = icons.size() * (Icon.SIZE + 1) + (more.isEmpty() ? 0 : font.width(more) + 1) + (icons.isEmpty() || text.isEmpty() ? 0 : 3);
            int w = iconsW + font.width(text) + 2;
            int[] spot = Labels.place(w, shapes.get(i)[0], shapes.get(i)[1], taken);
            Rect at = new Rect(spot[0], spot[1], w, 10);
            labelAt.put(new Line(e.from(), e.to()), at);
            taken.add(new Labels.Taken(at.x() - 1, at.y(), at.w() + 2, at.h(), true));
            g.fill(at.x(), at.y(), at.right(), at.bottom(), 0xC0101010); // a line it can't keep off stays readable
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
        if (line != null) return line.is(e);
        return selected != null && (e.from().equals(selected) || e.to().equals(selected));
    }

    /** An edge's colour: its tint if it has one (dimmed when something else is picked), else white, grey or dim. */
    private int colour(Edge e) {
        if (e.tint() != 0) return touches(e) || selected == null && line == null ? e.tint() : 0x70000000 | (e.tint() & 0xFFFFFF);
        return touches(e) ? WHITE : selected == null && line == null ? GREY : DIM;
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
        for (int k = 1; k <= 2; k++) {
            int cx = x - dx * k, cy = y - dy * k;
            if (dx != 0) g.fill(cx, cy - k, cx + 1, cy + k + 1, colour);
            else g.fill(cx - k, cy, cx + k + 1, cy + 1, colour);
        }
    }
}
