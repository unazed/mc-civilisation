package dev.concord.client;

import dev.concord.client.ui.Graph;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.WorkshopViewPayload;
import dev.concord.network.WorkshopViewPayload.Link;
import dev.concord.network.WorkshopViewPayload.Node;
import dev.concord.sim.logistics.Layout;
import dev.concord.sim.logistics.Routes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A workshop: its processes as a graph, imports on the left, its machines grouped by what they
 * make, exports on the right, each line an item at its rate a game hour in theory (amber where it's
 * short, green where it's over, red where an import has nothing to be had). Click a box for its
 * details. The header has its machines and the power coming in through its wall bearings (hover:
 * each), and the worst problem (hover: all of them). Refreshes every second.
 */
public class WorkshopScreen extends KitScreen {
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, AMBER = 0xFFE0C060,
            GREEN = 0xFF80E080, RED = 0xFFFF6060, MARGIN = 14, TOP = 54;

    private WorkshopViewPayload view;
    private int ticks;
    private final TitleEdit nameEdit = new TitleEdit(160);
    private final TitleEdit planEdit = new TitleEdit(60);
    /** Where the picked import's plan was drawn (click to type it), or null. */
    private Rect planAt;
    private final Graph graph = new Graph("workshop").spacing(80);
    private final Split split = new Split("workshop", Split.Keep.RIGHT, 150, 160, 120, 10);
    private Map<String, Node> byId = new HashMap<>();
    /**
     * The tabs it has: Flow and Workers always, Distribution once Logistics is researched. One Tabs
     * for each set, sharing which tab is open.
     */
    private final Map<String, dev.concord.client.ui.Tabs> tabSets = new HashMap<>();

    private List<String> tabKeys() {
        List<String> keys = new ArrayList<>(List.of("flow", "workers"));
        if (view.staff().sharing().shown()) keys.add("distribution");
        return keys;
    }

    private dev.concord.client.ui.Tabs tabs() {
        List<String> keys = tabKeys();
        dev.concord.client.ui.Tabs t = tabSets.computeIfAbsent(String.join(",", keys), k -> {
            List<Component> labels = new ArrayList<>();
            for (String key : keys) labels.add(Component.translatable("concord.screen.workshop.tab." + key));
            return new dev.concord.client.ui.Tabs("workshop", labels);
        });
        if (t.open() >= keys.size()) t.open(0);
        return t;
    }

    /** The open tab's key. */
    private String tab() {
        return tabKeys().get(tabs().open());
    }

    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.staff().sharing(), "concord.screen.farm.share.self");

    private final dev.concord.client.ui.Table<dev.concord.network.StaffView.Worker> workers =
            new dev.concord.client.ui.Table<dev.concord.network.StaffView.Worker>(dev.concord.network.StaffView.Worker::name)
                    .unselectable()
                    .empty(Component.translatable("concord.screen.farm.no_workers"))
                    .column(new dev.concord.client.ui.Table.Column<dev.concord.network.StaffView.Worker>(
                            Component.translatable("concord.screen.admin.col.name"), 0, w -> w.name()))
                    .column(new dev.concord.client.ui.Table.Column<dev.concord.network.StaffView.Worker>(
                            Component.translatable("concord.screen.farm.col.skill"), 80,
                            w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
                    .column(new dev.concord.client.ui.Table.Column<dev.concord.network.StaffView.Worker>(
                            Component.translatable("concord.screen.farm.col.doing"), 104,
                            w -> Component.translatable(w.status()).getString()).colour(w -> w.status().endsWith("waiting") ? GREY : GREEN)
                            .tip(w -> FarmScreen.carryingTip(w.hands())));

    /** Clickable bits of the side panel this frame: a grouped import's ticks and its priority arrows. */
    private record Hit(Rect at, Runnable act) {
    }

    private final List<Hit> hits = new ArrayList<>();

    private void group(String group, String item, String action) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.GroupPayload(view.pos(), group, item, action));
    }

    private dev.concord.network.StaffView.Group groupOf(String id) {
        for (var g : view.staff().groups()) if (g.id().equals(id)) return g;
        return null;
    }

    public WorkshopScreen(WorkshopViewPayload view) {
        super(Component.translatable("block.concord.workshop"));
        update(view);
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(WorkshopViewPayload view) {
        boolean same = this.view != null && this.view.nodes().equals(view.nodes()) && this.view.links().equals(view.links());
        this.view = view;
        distribution.setRows();
        if (!same) build();
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("workshop", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("workshop", view.pos());
    }

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 75, height - 28, 150, 20).build());
    }

    /** A good's name as the player reads it (a mineral partly in signs), or "Fuel". Build onto it from Component.empty(). */
    private static Component itemName(String id) {
        if (id.equals("concord:fuel")) return Component.translatable("concord.screen.workshop.fuel");
        return ClientState.goodName(id);
    }

    private static String blockName(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).getName().getString();
    }

    /** "59/h", or "59 · 41/h" with a measured rate beside the theory. */
    static String rates(double theory, double actual) {
        if (actual < 0) return rate(theory);
        String t = rate(theory);
        return t.substring(0, t.length() - 2) + " · " + rate(actual);
    }

    /** "12 L/h", "0.5 L/h". */
    static String litres(double v) {
        return (v >= 10 || Math.abs(v - Math.rint(v)) < 1e-6 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v)) + " L/h";
    }

    static String rate(double v) {
        String n = v >= 10 || Math.abs(v - Math.rint(v)) < 1e-6 ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
        return n + "/h";
    }

    private static int tint(int state) {
        return switch (state) {
            case 1 -> AMBER;
            case 2 -> GREEN;
            case 3 -> RED;
            default -> 0;
        };
    }

    /** Lays the flow out: imports, then machines by how far down the chain they are, then exports. */
    private void build() {
        byId = new LinkedHashMap<>();
        for (Node n : view.nodes()) byId.put(n.id(), n);
        Map<String, Integer> col = new HashMap<>();
        for (Node n : view.nodes()) if (n.kind().equals("in") || n.kind().equals("piped")) col.put(n.id(), 0);
        for (Node n : view.nodes()) if (n.kind().equals("group")) col.put(n.id(), 1);
        for (int round = 0; round < view.nodes().size(); round++) {
            boolean moved = false;
            for (Link l : view.links()) {
                Node from = byId.get(l.from()), to = byId.get(l.to());
                if (from == null || to == null || !from.kind().equals("group") || !to.kind().equals("group")) continue;
                int want = col.get(l.from()) + 1;
                if (col.get(l.to()) < want) {
                    col.put(l.to(), want);
                    moved = true;
                }
            }
            if (!moved) break;
        }
        int last = 1;
        for (int c : col.values()) last = Math.max(last, c);
        for (Node n : view.nodes()) if (n.kind().equals("out")) col.put(n.id(), last + 1);
        Map<Integer, Integer> rows = new HashMap<>();
        Map<String, Layout.Cell> cells = new LinkedHashMap<>();
        List<Graph.Node> nodes = new ArrayList<>();
        for (Node n : view.nodes()) {
            int c = col.get(n.id()), r = rows.merge(c, 1, Integer::sum) - 1;
            cells.put(n.id(), new Layout.Cell(c, r));
            String title, sub, note = null;
            Component titleText = null, subText = null;
            switch (n.kind()) {
                case "group" -> {
                    title = Math.round(n.num(0)) + " × " + blockName(n.label());
                    sub = n.output().isEmpty() ? "" : "→ " + itemName(n.output()).getString();
                    if (!n.output().isEmpty()) subText = Component.empty().append("→ ").append(itemName(n.output()));
                }
                case "in" -> {
                    titleText = itemName(n.label());
                    title = titleText.getString();
                    sub = n.num(2) >= 0 ? Component.translatable("concord.screen.workshop.planned", rate(n.num(2))).getString()
                            : Component.translatable("concord.screen.workshop.import").getString();
                    var grp = groupOf(n.label());
                    if (grp != null) sub += " · " + Component.translatable("concord.screen.workshop.of", grp.allowedCount(), grp.members().size()).getString();
                    if (n.num(1) == 0) note = Component.translatable("concord.screen.workshop.none_to_be_had").getString();
                }
                case "piped" -> {
                    titleText = Component.translatable("concord.fluid." + n.label());
                    title = titleText.getString();
                    sub = Component.translatable("concord.screen.workshop.from_tanks").getString();
                    if (n.num(1) == 0) note = Component.translatable("concord.screen.workshop.none_to_be_had").getString();
                }
                default -> {
                    titleText = itemName(n.label());
                    title = titleText.getString();
                    sub = Component.translatable("concord.screen.workshop.export").getString();
                }
            }
            nodes.add(new Graph.Node(n.id(), c, r, title, sub, n.kind().equals("group"), note, false, titleText, subText));
        }
        List<Routes.Link> lines = new ArrayList<>();
        List<Link> kept = new ArrayList<>();
        for (Link l : view.links()) {
            if (!cells.containsKey(l.from()) || !cells.containsKey(l.to())) continue;
            lines.add(new Routes.Link(l.from(), l.to()));
            kept.add(l);
        }
        List<Routes.Route> routes = Routes.route(cells, lines);
        List<Graph.Edge> edges = new ArrayList<>();
        for (int i = 0; i < kept.size(); i++) {
            Link l = kept.get(i);
            String label = l.from().startsWith("fluid:") ? litres(l.rate()) : rates(l.rate(), l.actual());
            edges.add(new Graph.Edge(l.from(), l.to(), false, false, label, routes.get(i), tint(l.state())));
        }
        graph.set(nodes, edges);
    }

    private Rect body() {
        return new Rect(MARGIN, TOP, width - 2 * MARGIN, height - 40 - TOP);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        g.fill(MARGIN - 8, 4, width - MARGIN + 8, height - 4, 0xC0101010);
        g.renderOutline(MARGIN - 8, 4, width - 2 * MARGIN + 16, height - 8, 0xFF3A3A3A);
        g.fill(MARGIN - 8, height - 34, width - MARGIN + 8, height - 33, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        Component title = ClientState.title(view.name(), "concord.screen.workshop.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        var h = view.header();
        String head = Component.translatable("concord.screen.workshop.machines", h.machines()).getString() + " · "
                + Component.translatable("concord.screen.farm.workers", view.staff().workers().size(), view.staff().wanted()).getString();
        g.drawString(font, head, MARGIN, 26, WHITE);
        if (!h.bearings().isEmpty()) {
            String power = Component.translatable("concord.screen.workshop.power_in", String.format(Locale.ROOT, "%.2f", h.powerIn() / 1000)).getString();
            int px = MARGIN + font.width(head) + 10;
            g.drawString(font, power, px, 26, GREY);
            List<Component> tip = new ArrayList<>();
            for (String b : h.bearings()) {
                String[] p = b.split("\\|");
                tip.add(Component.literal(p[0] + ": " + String.format(Locale.ROOT, "%.2f kW", Double.parseDouble(p[1]) / 1000)));
            }
            tooltipIf(new Rect(px, 25, font.width(power), 10), tip);
        }
        if (!h.problems().isEmpty()) {
            Component worst = problem(h.problems().get(0));
            Component text = Component.empty().append("⚠ ").append(worst);
            g.drawString(font, text, MARGIN, 38, AMBER);
            List<Component> all = new ArrayList<>();
            for (String p : h.problems()) all.add(problem(p));
            tooltipIf(new Rect(MARGIN, 37, font.width(text), 10), all);
        }
        Rect b = tabs().render(g, this, body());
        switch (tab()) {
            case "workers" -> {
                workers.setRows(view.staff().workers());
                workers.render(g, this, narrow(b));
                return;
            }
            case "distribution" -> {
                distribution.render(g, this, narrow(b));
                distribution.renderEdit(g, mouseX(), mouseY());
                return;
            }
            default -> {
            }
        }
        if (view.nodes().isEmpty()) {
            g.drawString(font, Component.translatable("concord.workshop.empty"), b.x(), b.y() + 4, GREY);
            return;
        }
        Rect left = split.left(b), right = split.right(b);
        graph.render(g, this, left);
        split.render(g, b, mouseX(), mouseY());
        panel(g, right);
        planEdit.renderOpen(g, mouseX(), mouseY());
    }

    private static Component problem(String code) {
        String[] p = code.split(":", 3);
        return switch (p[0]) {
            case "missing" -> Component.translatable("concord.screen.workshop.problem.missing", itemName(p[1] + ":" + p[2]));
            case "short" -> {
                int cut = p[2].lastIndexOf(':');
                yield Component.translatable("concord.screen.workshop.problem.short", itemName(p[1] + ":" + p[2].substring(0, cut)),
                        rate(Double.parseDouble(p[2].substring(cut + 1))));
            }
            case "idle" -> Component.translatable("concord.screen.workshop.problem.idle", blockName(p[1] + ":" + p[2]));
            case "dry" -> Component.translatable("concord.screen.workshop.problem.dry", blockName(p[1] + ":" + p[2]));
            case "reach" -> {
                int cut = p[2].indexOf('@');
                yield Component.translatable("concord.screen.workshop.problem.reach", blockName(p[1] + ":" + p[2].substring(0, cut)), p[2].substring(cut + 1));
            }
            default -> Component.literal(code);
        };
    }

    /** The picked box's details. */
    private void panel(GuiGraphics g, Rect r) {
        Node n = graph.selected() == null ? null : byId.get(graph.selected());
        int x = r.x(), y = r.y() + 2;
        planAt = null;
        hits.clear();
        if (n == null) {
            g.drawString(font, Component.translatable("concord.screen.workshop.pick"), x, y, DIM);
            return;
        }
        switch (n.kind()) {
            case "group" -> {
                g.drawString(font, Math.round(n.num(0)) + " × " + blockName(n.label()), x, y, GOLD);
                y += 14;
                if (!n.output().isEmpty()) {
                    g.drawString(font, Component.empty().append("→ ").append(itemName(n.output())), x, y, WHITE);
                    y += 12;
                }
                List<String> efforts = new ArrayList<>();
                if (n.num(4) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_hand", Math.round(n.num(4))).getString());
                if (n.num(5) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_shaft", Math.round(n.num(5))).getString());
                if (n.num(6) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_heat", Math.round(n.num(6))).getString());
                y = row(g, x, y, "effort", efforts.isEmpty() ? "—" : String.join(", ", efforts), GREY);
                y = row(g, x, y, "capacity", rate(n.num(1)), GREY);
                y = row(g, x, y, "running", rates(n.num(2), n.num(7)), n.num(2) < n.num(1) - 1e-3 ? AMBER : GREEN);
                if (n.num(5) > 0) y = row(g, x, y, "power", Math.round(n.num(3)) + " W", GREY);
            }
            case "in" -> {
                g.drawString(font, itemName(n.label()), x, y, GOLD);
                y += 14;
                y = row(g, x, y, "wanted", rate(n.num(0)), GREY);
                String plan = n.num(2) >= 0 ? rate(n.num(2)) : Component.translatable("concord.screen.workshop.no_plan").getString();
                planAt = new Rect(x + 62, y - 1, Math.max(40, font.width(plan) + 4), 10);
                boolean over = planAt.contains(mouseX(), mouseY());
                if (over) g.fill(planAt.x(), planAt.y(), planAt.right(), planAt.bottom(), 0x30FFFFFF);
                y = row(g, x, y, "plan", plan + " ✎", n.num(2) >= 0 ? WHITE : DIM);
                if (over) tooltip(List.of(Component.translatable("concord.screen.workshop.plan_tip")));
                if (n.num(3) >= 0) y = row(g, x, y, "measured", rate(n.num(3)), GREY);
                y = row(g, x, y, "to_be_had", Component.translatable(n.num(1) > 0 ? "gui.yes" : "gui.no").getString(), n.num(1) > 0 ? GREEN : RED);
                var grp = groupOf(n.label());
                if (grp != null) members(g, grp, x, y + 6, r.right());
            }
            case "piped" -> {
                g.drawString(font, Component.translatable("concord.fluid." + n.label()), x, y, GOLD);
                y += 14;
                y = row(g, x, y, "wanted", litres(n.num(0)), GREY);
                y = row(g, x, y, "in_tanks", Math.round(n.num(2)) + " L", n.num(1) > 0 ? GREEN : RED);
            }
            default -> {
                g.drawString(font, itemName(n.label()), x, y, GOLD);
                y += 14;
                row(g, x, y, "leaving", rates(n.num(0), n.num(3)), GREY);
            }
        }
    }

    /**
     * A grouped import's members: allowed ones first in priority order (a tick, the name, the stock,
     * arrows to move it), then the rest unticked. Workers fetch the first allowed one in stock.
     */
    private void members(GuiGraphics g, dev.concord.network.StaffView.Group grp, int x, int y, int right) {
        g.drawString(font, Component.translatable("concord.screen.workshop.members"), x, y, GREY);
        y += 12;
        List<dev.concord.network.StaffView.Member> allowed = grp.members().stream().filter(dev.concord.network.StaffView.Member::allowed).toList();
        for (var m : grp.members()) {
            int i = allowed.indexOf(m);
            Rect tick = new Rect(x, y - 1, 9, 9);
            boolean overTick = tick.contains(mouseX(), mouseY());
            g.renderOutline(tick.x(), tick.y(), 8, 8, overTick ? WHITE : GREY);
            if (m.allowed()) g.fill(tick.x() + 2, tick.y() + 2, tick.x() + 6, tick.y() + 6, GOLD);
            hits.add(new Hit(new Rect(x, y - 1, right - x - 22, 10), () -> group(grp.id(), m.item(), m.allowed() ? "deny" : "allow")));
            String stock = String.valueOf(m.stock());
            int stockX = right - 22 - font.width(stock);
            Rect name = new Rect(x + 12, y, stockX - x - 16, 9);
            dev.concord.client.ui.Page.text(g, font, itemName(m.item()), name.x(), y, name.w(), m.allowed() ? WHITE : DIM);
            g.drawString(font, stock, stockX, y, m.allowed() && m.stock() == 0 ? AMBER : m.allowed() ? GREY : DIM);
            if (m.burn() > 0 && name.contains(mouseX(), mouseY())) {
                tooltip(List.of(Component.translatable("concord.screen.workshop.burns", String.format(Locale.ROOT, "%.0f", m.burn() / 20.0))));
            }
            if (i >= 0) {
                if (i > 0) arrow(g, "▲", right - 18, y, () -> group(grp.id(), m.item(), "up"));
                if (i < allowed.size() - 1) arrow(g, "▼", right - 9, y, () -> group(grp.id(), m.item(), "down"));
            }
            y += 11;
        }
    }

    private void arrow(GuiGraphics g, String glyph, int x, int y, Runnable act) {
        Rect at = new Rect(x - 1, y - 1, 9, 10);
        g.drawString(font, glyph, x, y, at.contains(mouseX(), mouseY()) ? WHITE : GREY);
        hits.add(0, new Hit(at, act));
    }

    private int row(GuiGraphics g, int x, int y, String key, String value, int colour) {
        g.drawString(font, Component.translatable("concord.screen.workshop.label." + key), x, y, GREY);
        g.drawString(font, value, x + 64, y, colour);
        return y + 12;
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (button == 0 && tab().equals("flow")) {
            for (Hit h : hits) {
                if (h.at().contains(x, y)) {
                    h.act().run();
                    return true;
                }
            }
        }
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.workshop"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        Node picked = graph.selected() == null ? null : byId.get(graph.selected());
        if (planAt != null && picked != null && picked.kind().equals("in") && planAt.contains(x, y)) {
            String item = picked.label();
            if (button == 1) {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.PlanPayload(view.pos(), item, ""));
            } else if (button == 0) {
                planEdit.open(font, planAt, picked.num(2) >= 0 ? String.valueOf(Math.round(picked.num(2) * 10) / 10.0).replaceAll("\\.0$", "") : "", 7,
                        text -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.PlanPayload(view.pos(), item, text)));
            }
            return true;
        }
        if (tab().equals("distribution") && distribution.editClick(font, x, y)) return true;
        if (button == 0 && tabs().click(this, body(), x, y)) return true;
        Rect b = content();
        switch (tab()) {
            case "workers" -> {
                return workers.click(this, narrow(b), x, y, button);
            }
            case "distribution" -> {
                return distribution.click(this, narrow(b), x, y, button);
            }
            default -> {
            }
        }
        if (split.press(b, x, y)) return true;
        return button == 0 && graph.press(split.left(b), x, y);
    }

    /** A table tab's area: the left of the content, no wider than a table needs. */
    private static Rect narrow(Rect b) {
        return new Rect(b.x(), b.y(), Math.min(b.w(), 360), b.h());
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return tab().equals("distribution") && distribution.scroll(narrow(content()), x, y, amount);
    }

    /** The area under the tabs. */
    private Rect content() {
        return body().below(dev.concord.client.ui.Tabs.HEIGHT, 2);
    }

    @Override
    protected boolean dragged(double x, double y) {
        if (!tab().equals("flow")) return false;
        Rect b = content();
        return split.drag(b, x) || graph.drag(split.left(b), x, y);
    }

    @Override
    protected boolean released(double x, double y) {
        Rect b = content();
        return split.release() | graph.release(split.left(b));
    }
}
