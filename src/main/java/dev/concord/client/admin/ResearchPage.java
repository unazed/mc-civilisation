package dev.concord.client.admin;

import dev.concord.Glyphs;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.FlatButton;
import dev.concord.client.ui.Graph;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.Tabs;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.MineralView;
import dev.concord.network.AdminSnapshotPayload.Progress;
import dev.concord.network.AdminSnapshotPayload.ResearchView;
import dev.concord.network.AdminSnapshotPayload.TechView;
import dev.concord.network.ResearchActionPayload;
import dev.concord.sim.Techs;
import dev.concord.sim.logistics.Layout;
import dev.concord.sim.logistics.Routes;
import dev.concord.sim.mining.Lore;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * The colony's research. A tab for each age (Techs.Age): its techs as a graph (solid: researched; a
 * line to a tech that's still locked is dashed), the earlier techs they need greyed at its left edge
 * (picking one goes to its age), with the picked tech's progress, share and samples beside it.
 * Minerals, once Mining is researched: every mineral, its name in signs until the colony's scholars
 * have read it. The page first opens on the newest age with something to research.
 */
public final class ResearchPage implements Page {
    private static final int PANEL = 150, TOP = ROW + 6;
    private final Supplier<AdminSnapshotPayload> data;
    private final Graph graph = new Graph("admin:research");
    private final Split split = new Split("admin:research", Split.Keep.RIGHT, PANEL, 120, 110, 10);
    private static final Techs.Age[] AGES = Techs.Age.values();
    private final Tabs ages = new Tabs("admin:research", ageLabels(false)), withMinerals = new Tabs("admin:research", ageLabels(true));
    /** Whether the page has opened on an age yet this session. */
    private static boolean chosen;
    private final Table<MineralView> minerals;
    /** The techs the graph was last built from: it's laid out again only when they change. */
    private String shape = "";
    private boolean picked;
    /** Families with a mineral the colony can read: their names are plain. */
    private Set<String> readFamilies = Set.of();

    public ResearchPage(Supplier<AdminSnapshotPayload> data) {
        this.data = data;
        minerals = new Table<MineralView>(MineralView::id)
                .unselectable()
                .column(Table.Column.<MineralView>cells(Component.translatable("concord.screen.research.col.mineral"), 130,
                        m -> Cell.rich(mineralName(m), m.done() < 0 ? DIM : WHITE)))
                .column(Table.Column.<MineralView>cells(Component.translatable("concord.screen.research.col.found"), 0,
                        m -> Cell.rich(families(m), GREY)))
                .column(Table.Column.<MineralView>cells(Component.translatable("concord.screen.research.col.deciphered"), 90,
                        m -> m.done() >= Lore.COST ? Cell.text(Component.translatable("concord.screen.research.known").getString(), GREEN)
                                : m.done() < 0 ? Cell.text(Component.translatable("concord.screen.research.not_started").getString(), DIM)
                                : Cell.progress(m.done() / Lore.COST, 0xFF60A0E0))
                        .sort(Comparator.comparingDouble((MineralView m) -> -m.done())));
    }

    private static List<Component> ageLabels(boolean minerals) {
        List<Component> out = new ArrayList<>();
        for (Techs.Age a : AGES) out.add(Component.translatable("concord.age." + a.key()));
        if (minerals) out.add(Component.translatable("concord.screen.research.tab.minerals"));
        return out;
    }

    private Tabs tabs() {
        return hasMinerals() ? withMinerals : ages;
    }

    /** The age whose tab is open. */
    private Techs.Age age() {
        return AGES[Math.min(tabs().open(), AGES.length - 1)];
    }

    static List<TechView> techs(AdminSnapshotPayload s, int state) {
        return s.research().techs().stream().filter(t -> t.state() == state).toList();
    }

    static String techName(String id) {
        return Component.translatable("concord.tech." + id).getString();
    }

    private static String itemName(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? id : BuiltInRegistries.ITEM.get(at).getDescription().getString();
    }

    private static Component mineralName(MineralView m) {
        return Glyphs.name(itemName(m.id()), m.done() / Lore.COST);
    }

    /** The families a mineral is found in: in signs until one of the family's minerals can be read. */
    private Component families(MineralView m) {
        MutableComponent out = Component.empty();
        for (int i = 0; i < m.families().size(); i++) {
            String f = m.families().get(i);
            String name = Component.translatable("concord.family." + f.replace(':', '.')).getString();
            if (i > 0) out.append(", ");
            out.append(readFamilies.contains(f) ? Component.literal(name) : Glyphs.of(name));
        }
        return out;
    }

    /** Where the day's research points come from. */
    static List<Component> rateTip(ResearchView r) {
        List<Component> out = new ArrayList<>();
        out.add(Component.translatable("concord.screen.research.tip.base", fmt(r.base())));
        for (String sc : r.scholars()) {
            String[] p = sc.split("\\|");
            double prod = p.length > 3 ? Double.parseDouble(p[3]) : 1;
            out.add(Math.abs(prod - 1) < 0.005
                    ? Component.translatable("concord.screen.research.tip.scholar", p[0], Component.translatable("concord.skill." + p[1]), p[2])
                    : Component.translatable("concord.screen.research.tip.scholar_productivity", p[0],
                    Component.translatable("concord.skill." + p[1]), p[2], String.format(java.util.Locale.ROOT, "%.2f", prod)));
        }
        if (r.desks() > r.scholars().size()) {
            out.add(Component.translatable("concord.screen.research.tip.empty_desks", r.desks() - r.scholars().size()).withColor(GREY));
        }
        return out;
    }

    static List<Component> techTip(TechView t) {
        Progress p = t.progress();
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(techName(t.id())).withColor(GOLD));
        out.add(Component.translatable("concord.screen.research.tip.points", fmt(p.done()), fmt(p.cost())));
        out.add(Component.translatable("concord.screen.research.tip.daily", fmt(p.perDay()), p.share()));
        if (t.samples().taken()) out.add(Component.translatable("concord.screen.research.tip.boosted").withColor(GREEN));
        return out;
    }

    /** Real time left at the current rate (a Minecraft day is 20 minutes), or "" if it isn't moving. */
    static String eta(Progress p) {
        if (p.perDay() <= 0) return "";
        double minutes = (p.cost() - p.done()) / p.perDay() * 20;
        if (minutes < 1) return "<1 min";
        if (minutes < 90) return "~" + Math.round(minutes) + " min";
        return "~" + fmt(minutes / 60) + " h";
    }

    /** A progress bar from x to x + w, with the time left right-aligned after it. */
    static void bar(GuiGraphics g, UiContext ui, Progress p, int x, int y, int w) {
        String e = eta(p);
        int bw = w - (e.isEmpty() ? 0 : ui.font().width(e) + 6);
        int fill = (int) Math.round(bw * Math.min(1, p.done() / p.cost()));
        g.fill(x, y + 1, x + bw, y + 8, 0xFF303030);
        g.fill(x, y + 1, x + fill, y + 8, 0xFF60A0E0);
        g.drawString(ui.font(), e, x + w - ui.font().width(e), y, GREY);
    }

    // ---- layout ----

    private boolean hasMinerals() {
        return !data.get().research().minerals().isEmpty();
    }

    private boolean onMinerals() {
        return hasMinerals() && tabs().open() == AGES.length;
    }

    /** Under the rate line: the tab strip at its top. */
    private Rect tabStrip(Rect a) {
        return a.below(TOP, 0);
    }

    private Rect body(Rect a) {
        return tabStrip(a).below(Tabs.HEIGHT, 2);
    }

    private Rect graphRect(Rect a) {
        return split.left(body(a));
    }

    private TechView selected() {
        String id = graph.selected();
        if (id == null) return null;
        for (TechView t : data.get().research().techs()) if (t.id().equals(id)) return t;
        return null;
    }

    /** Lays the web out again when the techs or their states have changed, and only then. */
    private void build() {
        List<TechView> views = data.get().research().techs();
        if (!chosen) {
            // The newest age with something to research (else the newest with anything done).
            Techs.Age newest = Techs.Age.HAND_AND_HEARTH;
            for (TechView t : views) if (t.state() == 1 && Techs.age(t.id()).ordinal() > newest.ordinal()) newest = Techs.age(t.id());
            if (views.stream().noneMatch(t -> t.state() == 1)) {
                for (TechView t : views) if (t.state() == 0 && Techs.age(t.id()).ordinal() > newest.ordinal()) newest = Techs.age(t.id());
            }
            tabs().open(newest.ordinal());
            chosen = true;
        }
        Techs.Age age = age();
        StringBuilder sb = new StringBuilder(age.key()).append('|');
        for (TechView t : views) sb.append(t.id()).append(t.state()).append(Math.round(t.progress().done())).append(';');
        if (sb.toString().equals(shape)) return;
        shape = sb.toString();
        Map<String, TechView> byId = new LinkedHashMap<>();
        List<Techs.Tech> all = new ArrayList<>();
        for (TechView t : views) {
            byId.put(t.id(), t);
            Techs.get(t.id()).ifPresent(all::add);
        }
        List<Techs.Tech> shown = Techs.tab(age, all);
        Map<String, Layout.Cell> cells = new LinkedHashMap<>();
        Techs.web(shown).forEach((id, spot) -> cells.put(id, new Layout.Cell(spot.col(), spot.row())));
        List<Routes.Link> links = new ArrayList<>();
        for (Techs.Tech t : shown) for (String r : t.requires()) if (cells.containsKey(r)) links.add(new Routes.Link(r, t.id()));
        List<Routes.Route> routes = Routes.route(cells, links);
        List<Graph.Edge> edges = new ArrayList<>();
        for (int i = 0; i < links.size(); i++) {
            Routes.Link l = links.get(i);
            edges.add(new Graph.Edge(l.from(), l.to(), byId.get(l.to()).state() == 2, false, null, routes.get(i)));
        }
        List<Graph.Node> nodes = new ArrayList<>();
        Set<String> hidden = hidden();
        for (Techs.Tech t : shown) {
            TechView v = byId.get(t.id());
            Layout.Cell c = cells.get(t.id());
            String sub = switch (v.state()) {
                case 0 -> Component.translatable("concord.screen.research.node.done").getString();
                case 1 -> fmt(v.progress().done()) + " / " + fmt(v.progress().cost());
                default -> Component.translatable("concord.screen.research.node.needs", needs(v)).getString();
            };
            if (Techs.age(t.id()) != age) {
                // Another age's tech its own need: greyed, named by its age.
                Component ageName = Component.translatable("concord.age." + Techs.age(t.id()).key());
                boolean h = hidden.contains(t.id());
                nodes.add(new Graph.Node(t.id(), c.col(), c.row(), techName(t.id()), ageName.getString(), v.state() == 0, null, h,
                        (h ? Glyphs.of(techName(t.id())) : Component.literal(techName(t.id()))).withColor(DIM), ageName.copy().withColor(DIM)));
                continue;
            }
            nodes.add(new Graph.Node(t.id(), c.col(), c.row(), techName(t.id()), sub, v.state() == 0, null, hidden.contains(t.id())));
        }
        // Boxes as wide as their longest line (a name is never cut; a long list of needs is, past 180 px), columns apart to suit.
        var font = net.minecraft.client.Minecraft.getInstance().font;
        int wide = 72;
        for (Graph.Node n : nodes) {
            if (n.hidden()) continue;
            wide = Math.max(wide, font.width(n.title()) + 8);
            wide = Math.max(wide, Math.min(180, font.width(n.sub()) + 8));
        }
        graph.width(wide).spacing(wide / 2 + 20);
        graph.set(nodes, edges);
        if (!picked) {
            // Start on something being researched in this age, so the page opens with its controls showing.
            for (TechView o : techs(data.get(), 1)) {
                if (Techs.age(o.id()) == age) {
                    graph.select(o.id());
                    break;
                }
            }
            picked = true;
        }
    }

    /**
     * Techs too far off to be known yet: locked, and needing a tech that isn't open either. Those
     * one step past what can be researched now are named; anything deeper is in signs.
     */
    private Set<String> hidden() {
        Set<String> near = new HashSet<>();
        for (TechView o : data.get().research().techs()) if (o.state() != 2) near.add(o.id());
        Set<String> out = new HashSet<>();
        for (TechView t : techs(data.get(), 2)) {
            for (String id : t.requires().split(",")) {
                if (!id.isEmpty() && !near.contains(id)) {
                    out.add(t.id());
                    break;
                }
            }
        }
        return out;
    }

    /** The techs a locked one still waits for, by name. */
    private String needs(TechView t) {
        Set<String> done = new HashSet<>();
        for (TechView o : techs(data.get(), 0)) done.add(o.id());
        List<String> out = new ArrayList<>();
        for (String id : t.requires().split(",")) if (!id.isEmpty() && !done.contains(id)) out.add(techName(id));
        return String.join(", ", out);
    }

    @Override
    public String widgetKey() {
        StringBuilder b = new StringBuilder();
        b.append(onMinerals()).append(tabs().open()).append(graph.selected()).append('|');
        for (TechView t : data.get().research().techs()) {
            b.append(t.id()).append(t.state()).append(t.progress().share()).append(t.samples().use()).append(t.samples().taken()).append(';');
        }
        return b.toString();
    }

    @Override
    public void init(UiContext ui, Rect a) {
        build();
        TechView t = selected();
        if (onMinerals() || t == null || t.state() != 1) return;
        Rect r = split.right(body(a));
        int y = r.y() + 36;
        ui.add(FlatButton.of(Component.literal("-"), b -> act(t.id(), "less")).bounds(r.x(), y, 16, 16).build())
                .active = t.progress().share() > 0;
        ui.add(FlatButton.of(Component.literal("+"), b -> act(t.id(), "more")).bounds(r.x() + 42, y, 16, 16).build())
                .active = t.progress().share() < 10;
        Button samples = ui.add(FlatButton.of(Component.translatable(t.samples().taken() ? "concord.screen.research.samples_taken"
                        : t.samples().use() ? "concord.screen.research.samples_on" : "concord.screen.research.samples_off"),
                b -> act(t.id(), "samples")).bounds(r.x(), y + 22, Math.min(86, r.w()), 16).build());
        samples.active = !t.samples().taken();
    }

    private static void act(String tech, String action) {
        PacketDistributor.sendToServer(new ResearchActionPayload(tech, action));
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        var font = ui.font();
        ResearchView r = data.get().research();
        Component rate = Component.translatable("concord.screen.research.rate", fmt(r.perDay()));
        g.drawString(font, rate, a.x(), a.y(), WHITE);
        ui.tooltipIf(new Rect(a.x(), a.y() - 1, font.width(rate), 10), rateTip(r));
        if (r.pool() > 0.05) {
            Component pool = Component.translatable("concord.screen.research.pool", fmt(r.pool()), fmt(Techs.POOL_CAP));
            g.drawString(font, pool, a.right() - font.width(pool), a.y(), AMBER);
        }
        tabs().render(g, ui, tabStrip(a));
        Rect body = body(a);
        if (onMinerals()) {
            Set<String> read = new HashSet<>();
            for (MineralView m : r.minerals()) if (m.done() >= Lore.COST) read.addAll(m.families());
            readFamilies = read;
            minerals.setRows(r.minerals());
            minerals.render(g, ui, body);
            return;
        }
        build();
        graph.render(g, ui, graphRect(a));
        split.render(g, body, ui.mouseX(), ui.mouseY());
        panel(g, ui, split.right(body));
    }

    /** The picked tech: where it stands, and what it unlocks. Its buttons are added in init at the same spots. */
    private void panel(GuiGraphics g, UiContext ui, Rect r) {
        TechView t = selected();
        if (t == null) return;
        var font = ui.font();
        int x = r.x(), w = r.w(), y = r.y();
        if (hidden().contains(t.id())) { // too far off: what it is, needs and unlocks are all signs
            g.enableScissor(x, y - 1, x + w, r.bottom());
            g.drawString(font, Glyphs.of(techName(t.id())), x, y, GOLD);
            y += ROW;
            g.drawString(font, Glyphs.of(needs(t)), x, y, DIM);
            List<String> unlocks = Techs.get(t.id()).map(Techs.Tech::unlocks).orElse(List.of());
            y += ROW + 6;
            for (String id : unlocks) {
                g.drawString(font, Glyphs.of(itemName(id)), x, y, DIM);
                y += ROW;
            }
            g.disableScissor();
            return;
        }
        ui.text(g, Component.literal(techName(t.id())), x, y, w, GOLD);
        y += ROW;
        if (t.state() == 0) {
            g.drawString(font, Component.translatable("concord.screen.research.researched"), x, y, GREEN);
            y += ROW;
        } else if (t.state() == 2) {
            y = Page.wrapped(g, font, Component.translatable("concord.screen.research.node.needs", needs(t)), x, y, w, DIM);
        } else {
            Progress p = t.progress();
            bar(g, ui, p, x, y, w);
            ui.tooltipIf(new Rect(x, y - 1, w, 10), techTip(t));
            g.drawString(font, fmt(p.done()) + " / " + fmt(p.cost()), x, y + 10, GREY);
            y = r.y() + 36;
            String share = String.valueOf(p.share());
            g.drawString(font, share, x + 29 - font.width(share) / 2, y + 4, WHITE);
            int shares = techs(data.get(), 1).stream().mapToInt(o -> o.progress().share()).sum();
            int pct = shares == 0 ? 0 : Math.round(100f * p.share() / shares);
            Page.text(g, font, Component.translatable("concord.screen.research.share_of", pct).getString(), x + 64, y + 4, w - 64, GREY);
            y += 42;
            y = Page.wrapped(g, font, Component.literal(t.samples().text()), x, y, w,
                    t.samples().available() || t.samples().taken() ? GREY : 0xFFB07070);
        }
        List<String> unlocks = folded(Techs.get(t.id()).map(Techs.Tech::unlocks).orElse(List.of()));
        // A tech that unlocks a way of doing something rather than a block says what.
        String does = "concord.tech." + t.id() + ".does";
        if (net.minecraft.client.resources.language.I18n.exists(does)) {
            y = Page.wrapped(g, font, Component.translatable(does), x, y + 6, w, GREY);
        }
        if (unlocks.isEmpty()) return;
        y += 6;
        g.drawString(font, Component.translatable("concord.screen.research.unlocks"), x, y, GREY);
        y += ROW;
        // The list scrolls under its heading when it's longer than the panel (Plumbing's pipes).
        int rows = Math.max(1, (r.bottom() - y) / ROW);
        if (!t.id().equals(unlocksOf)) {
            unlocksOf = t.id();
            unlocksAt = 0;
        }
        unlocksMost = Math.max(0, unlocks.size() - rows);
        unlocksAt = Math.max(0, Math.min(unlocksMost, unlocksAt));
        boolean more = unlocksMost > 0;
        g.enableScissor(x, y - 1, x + w, y + rows * ROW);
        for (int i = unlocksAt; i < unlocks.size() && i < unlocksAt + rows; i++) {
            ui.text(g, Component.literal(unlocks.get(i)), x, y + (i - unlocksAt) * ROW, more ? w - 5 : w, WHITE);
        }
        g.disableScissor();
        if (more) {
            int track = rows * ROW, len = Math.max(8, track * rows / unlocks.size()), at = (track - len) * unlocksAt / unlocksMost;
            g.fill(x + w - 2, y, x + w, y + track, 0x40FFFFFF);
            g.fill(x + w - 2, y + at, x + w, y + at + len, 0xFFA0A0A0);
        }
    }

    /** What a tech unlocks, by name: a material's pipes as one line with its bores ("Lead Pipe, 15–50 mm"). */
    private static List<String> folded(List<String> unlocks) {
        List<String> out = new java.util.ArrayList<>();
        java.util.Set<dev.concord.sim.flows.PipeMaterial> said = new java.util.HashSet<>();
        java.util.Map<String, dev.concord.sim.flows.PipeMaterial> pipes = new java.util.HashMap<>();
        for (var s : dev.concord.sim.flows.PipeMaterial.sizes()) pipes.put("concord:" + s.id(), s.material());
        for (String id : unlocks) {
            var m = pipes.get(id);
            if (m == null) out.add(itemName(id));
            else if (said.add(m)) {
                int[] bores = m.bores();
                out.add(Component.translatable("concord.screen.research.pipes", Component.translatable("concord.pipe.name." + m.key()),
                        bores[0], bores[bores.length - 1]).getString());
            }
        }
        return out;
    }

    /** The unlocks list: the tech it's of, its first row shown and the most that can be. */
    private String unlocksOf = "";
    private int unlocksAt, unlocksMost;

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        if (tabs().click(ui, tabStrip(a), x, y)) {
            ui.rebuild();
            return true;
        }
        if (onMinerals()) return minerals.click(ui, body(a), x, y, button);
        if (button != 0) return false;
        if (split.press(body(a), x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        return graph.press(graphRect(a), x, y);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        if (onMinerals()) return minerals.scroll(body(a), x, y, amount);
        if (unlocksMost > 0 && split.right(body(a)).contains(x, y)) {
            unlocksAt = Math.max(0, Math.min(unlocksMost, unlocksAt - (int) Math.signum(amount) * 3));
            return true;
        }
        return false;
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        if (onMinerals()) return false;
        return split.drag(body(a), x) || graph.drag(graphRect(a), x, y);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        if (onMinerals()) return false;
        if (split.release()) {
            ui.rebuild();
            return true;
        }
        String before = graph.selected();
        boolean used = graph.release(graphRect(a));
        String now = graph.selected();
        if (!java.util.Objects.equals(before, now)) {
            // Another age's tech: go to its own tab, still picked.
            if (now != null && Techs.age(now) != age()) tabs().open(Techs.age(now).ordinal());
            ui.rebuild();
        }
        return used;
    }
}
