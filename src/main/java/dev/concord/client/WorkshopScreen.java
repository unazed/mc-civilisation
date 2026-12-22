package dev.concord.client;

import dev.concord.client.ui.Graph;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.WorkshopViewPayload;
import dev.concord.network.WorkshopViewPayload.Good;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A workshop: its machines grouped by what they make, as a graph with its containers in a row under
 * them, each line an item (amber where it's short, green where it's over). What comes in from the
 * stockpiles and what's exported is a word under a box, not a box of its own. Click a box for its
 * details: a group's recipe is picked there, and where each thing it takes comes from and each it
 * makes goes (a list of places with a tick each); a container's the same. Pulling a line from one box
 * onto another does it too (a popup asks which good when several fit). The header has its machines
 * and the power coming in through its wall bearings (hover: each), and the worst problem (hover: all
 * of them). Refreshes every second.
 */
public class WorkshopScreen extends WorkedScreen {
    private static final int GREEN = 0xFF80E080, MARGIN = 14;

    private WorkshopViewPayload view;
    private final TitleEdit edit = new TitleEdit(60);
    /** Grouped imports (fuel) whose members are shown under their row. */
    private final dev.concord.client.ui.Folds folds = dev.concord.client.ui.Folds.closed();
    private final Graph graph = new Graph("workshop").width(140).spacing(96).labelsWhenPicked().picksLines()
            .choices("workshop", "", List.of(new Graph.Choice("items", Component.translatable("concord.screen.workshop.show.items")))).links(this::canLink, this::link);
    private final Split split = new Split("workshop", Split.Keep.RIGHT, 150, 160, 120, 10);
    private Map<String, Node> byId = new HashMap<>();
    private final dev.concord.client.ui.Table<dev.concord.network.StaffView.Worker> workers = staffTable();

    /** Clickable bits of the side panel this frame, with what a right click does (null: nothing). */
    private record Hit(Rect at, Runnable act, Runnable other) {
        Hit(Rect at, Runnable act) {
            this(at, act, null);
        }
    }

    private final List<Hit> hits = new ArrayList<>();
    /** The side panel: where it is, whose box it shows, how far down it's scrolled and how tall it all is. */
    private Rect panelAt = new Rect(0, 0, 0, 0);
    private String panelOf;
    private int panelScroll, panelTall;
    /** The machine whose row the pointer is on, outlined in the world; or null. */
    private BlockPos outlined;

    private void group(String group, String item, String action) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.GroupPayload(view.pos(), group, item, action));
    }

    private dev.concord.network.StaffView.Group groupOf(String id) {
        for (var g : view.staff().groups()) if (g.id().equals(id)) return g;
        return null;
    }

    public WorkshopScreen(WorkshopViewPayload view) {
        super(Component.translatable("block.concord.workshop"));
        graph.linking(true);
        update(view);
    }

    private void flow(String action, String a, String b, String c) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.FlowPayload(view.pos(), action, a, b, c));
    }

    /** What a box takes or gives, as rows. */
    private List<Good> goods(String id, boolean takes) {
        var c = view.lines().of(id);
        if (c != null) return takes ? c.takes() : c.makes();
        var b = view.lines().box(id);
        return b == null ? List.of() : takes ? b.takes() : b.gives();
    }

    private static Good of(List<Good> goods, String item) {
        for (Good x : goods) if (x.item().equals(item)) return x;
        return null;
    }

    /** The goods a line from one box to another could carry that none does yet. */
    private List<String> goods(String from, String to) {
        List<String> out = new ArrayList<>();
        if (view.lines().of(to) != null) {
            for (Good t : goods(to, true)) if (t.options().contains(from) && !t.places().contains(from)) out.add(t.item());
        } else {
            for (Good m : goods(from, false)) if (m.options().contains(to) && !m.places().contains(to)) out.add(m.item());
        }
        return out;
    }

    private boolean canLink(String from, String to) {
        return !goods(from, to).isEmpty();
    }

    private void link(String from, String to) {
        List<String> goods = goods(from, to);
        if (goods.size() == 1) {
            draw(from, to, goods.get(0));
            return;
        }
        List<Component> names = new ArrayList<>();
        names.add(Component.translatable("concord.screen.workshop.link_all"));
        for (String item : goods) names.add(itemName(item));
        popup(new dev.concord.client.ui.Popup(mouseX(), mouseY(), names, -1, i -> {
            if (i > 0) draw(from, to, goods.get(i - 1));
            else for (String item : goods) draw(from, to, item);
        }));
    }

    /** A pulled line: one more place the thing comes from. */
    private void draw(String from, String to, String item) {
        Good now = of(goods(to, true), item);
        Set<String> places = new LinkedHashSet<>(now == null ? List.of() : now.places());
        places.add(from);
        flow("bring", to, String.join(",", places), item);
    }

    /** From so many rows on, a list has a search box. */
    private static final int LONG_LIST = 5;

    /** A recipe option ("id|in,in|out,out") as "Wheat → Flour". */
    private static Component recipeName(String option) {
        String[] p = option.split("\\|", -1);
        var out = Component.empty();
        String[] ins = p.length > 1 && !p[1].isEmpty() ? p[1].split(",") : new String[0];
        String[] outs = p.length > 2 && !p[2].isEmpty() ? p[2].split(",") : new String[0];
        for (int i = 0; i < ins.length; i++) out.append(i > 0 ? ", " : "").append(itemName(ins[i]));
        out.append(" → ");
        for (int i = 0; i < outs.length; i++) out.append(i > 0 ? ", " : "").append(itemName(outs[i]));
        return out;
    }

    /** What a recipe option makes or takes (part 2 its outputs, part 1 its inputs), as names. */
    private static Component recipeSide(String option, int part) {
        String[] p = option.split("\\|", -1);
        var out = Component.empty();
        String[] ids = p.length > part && !p[part].isEmpty() ? p[part].split(",") : new String[0];
        for (int i = 0; i < ids.length; i++) out.append(i > 0 ? ", " : "").append(itemName(ids[i]));
        return out;
    }

    /** The name of the first thing a recipe option makes: what it's for (an anvil's slag comes with the iron). */
    private static Component recipeMade(String option) {
        String[] p = option.split("\\|", -1);
        return p.length < 3 || p[2].isEmpty() ? recipeName(option) : itemName(p[2].split(",")[0]);
    }

    /** The first thing a recipe option makes, for its icon. */
    private static net.minecraft.world.item.ItemStack recipeIcon(String option) {
        String[] p = option.split("\\|", -1);
        if (p.length < 3 || p[2].isEmpty()) return net.minecraft.world.item.ItemStack.EMPTY;
        return ClientState.goodIcon(p[2].split(",")[0]);
    }

    /** The recipes by the first thing they take, as filters: none where there's no telling them apart by it, or it's a filter for nearly every one. from: the first option's row. */
    private static List<dev.concord.client.ui.Picker.Filter> filters(List<String> options, int from) {
        Map<String, Set<Integer>> by = new LinkedHashMap<>();
        for (int i = 0; i < options.size(); i++) {
            String[] p = options.get(i).split("\\|", -1);
            if (p.length > 1 && !p[1].isEmpty()) by.computeIfAbsent(p[1].split(",")[0], k -> new HashSet<>()).add(from + i);
        }
        if (options.size() < LONG_LIST || by.size() < 2 || by.size() * 2 > options.size()) return List.of();
        return by.entrySet().stream().map(e -> new dev.concord.client.ui.Picker.Filter(ClientState.goodIcon(e.getKey()), itemName(e.getKey()), e.getValue())).toList();
    }

    private static String optionId(String option) {
        int cut = option.indexOf('|');
        return cut < 0 ? option : option.substring(0, cut);
    }

    /** A place a thing comes from or goes to, by name. */
    private Component place(String id) {
        if (id.equals(Good.IMPORTS)) return Component.translatable("concord.screen.workshop.imports");
        if (id.equals(Good.EXPORT)) return Component.translatable("concord.screen.workshop.export");
        Node n = byId.get(id);
        return Component.literal(n == null ? id : n.kind().equals("group") ? groupName(n) : partName(n));
    }

    /** "3 × Forge", or the name given to one on its own. */
    private String groupName(Node n) {
        var c = view.lines().of(n.id());
        if (c != null && c.machines().size() == 1 && !c.machines().get(0).name().isEmpty()) return c.machines().get(0).name();
        return Math.round(n.num(0)) + " × " + blockName(n.label());
    }

    /** A container's given name, or its block's (numbered where there are several). */
    private String partName(Node n) {
        var b = view.lines().box(n.id());
        if (b == null) return blockName(n.label());
        return !b.name().isEmpty() ? b.name() : blockName(n.label()) + (b.number() > 0 ? " " + b.number() : "");
    }

    /** A machine's or a container's name in the side panel: click to type another. */
    private void named(GuiGraphics g, String shown, String given, BlockPos part, int x, int y, int w, int colour) {
        Rect at = new Rect(x, y - 1, Math.min(w, font.width(shown)), 10);
        boolean over = at.contains(mouseX(), mouseY()) && panelAt.contains(mouseX(), mouseY());
        Component text = Component.literal(shown);
        dev.concord.client.ui.Page.text(g, font, over ? text.copy().withStyle(net.minecraft.ChatFormatting.UNDERLINE) : text, x, y, w, colour);
        if (over) tooltip(List.of(Component.translatable("concord.screen.workshop.rename_tip")));
        hits.add(new Hit(at, () -> edit.open(font, new Rect(x, y - 1, 110, 10), given, 24, name -> flow("name", String.valueOf(part.asLong()), name, ""))));
    }

    /** Outlines a machine or container in the world while the pointer's on it (null: none). */
    private void outline(BlockPos over) {
        if (over != null && !over.equals(outlined)) ClientState.highlight(List.of(over), false);
        outlined = over;
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(WorkshopViewPayload view) {
        boolean same = this.view != null && this.view.nodes().equals(view.nodes()) && this.view.links().equals(view.links())
                && this.view.lines().equals(view.lines());
        this.view = view;
        if (!same) build();
    }

    @Override
    protected String name() {
        return view.name();
    }

    @Override
    protected String settlement() {
        return view.settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.workshop.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.workshop";
    }

    @Override
    protected String refreshKey() {
        return "workshop";
    }

    /** As wide as the window: the flow wants the room. */
    @Override
    protected int wide() {
        return width - 2 * MARGIN;
    }

    @Override
    protected List<Tab> own() {
        return List.of(new Tab("flow", Component.translatable("concord.screen.workshop.tab.flow"), new Part() {
            @Override
            public int height() {
                return 0;
            }

            @Override
            public boolean fills() {
                return true;
            }

            @Override
            public void render(GuiGraphics g, Rect b) {
                if (view.nodes().isEmpty()) {
                    g.drawString(font, Component.translatable("concord.workshop.empty"), b.x(), b.y() + 4, GREY);
                    return;
                }
                graph.render(g, WorkshopScreen.this, split.left(b));
                split.render(g, b, mouseX(), mouseY());
                Rect r = split.right(b);
                String of = graph.line() == null ? graph.selected() : graph.line().toString();
                if (!java.util.Objects.equals(panelOf, of)) panelScroll = 0;
                panelOf = of;
                panelAt = r;
                panelScroll = Math.max(0, Math.min(panelScroll, panelTall - r.h()));
                g.enableScissor(r.x(), r.y(), r.right(), r.bottom());
                panel(g, r);
                g.disableScissor();
            }

            @Override
            public boolean wheel(Rect b, double x, double y, double amount) {
                if (!split.right(b).contains(x, y)) return false;
                panelScroll = Math.max(0, panelScroll - (int) Math.round(amount * 24));
                return true;
            }

            @Override
            public boolean click(Rect b, double x, double y, int button) {
                if (split.press(b, x, y)) return true;
                return button == 0 && graph.press(split.left(b), x, y);
            }

            @Override
            public boolean drag(Rect b, double x, double y) {
                return split.drag(b, x) || graph.drag(split.left(b), x, y);
            }

            @Override
            public boolean release(Rect b) {
                return split.release() | graph.release(split.left(b));
            }
        }));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.farm.workers", view.staff().workers().size(), view.staff().wanted()),
                table(workers));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.staff().sharing();
    }

    @Override
    protected int headHeight() {
        return view.header().problems().isEmpty() ? 12 : 24;
    }

    /** Its machines and the power coming in (hover: each bearing), then its worst problem (hover: all of them). */
    @Override
    protected void head(GuiGraphics g, int x, int y, int w) {
        var h = view.header();
        String head = Component.translatable("concord.screen.workshop.machines", h.machines()).getString();
        g.drawString(font, head, x, y, WHITE);
        if (!h.bearings().isEmpty()) {
            String power = Component.translatable("concord.screen.workshop.power_in", String.format(Locale.ROOT, "%.2f", h.powerIn() / 1000)).getString();
            int px = x + font.width(head) + 10;
            g.drawString(font, power, px, y, GREY);
            List<Component> tip = new ArrayList<>();
            for (String b : h.bearings()) {
                String[] p = b.split("\\|");
                tip.add(Component.literal(p[0] + ": " + String.format(Locale.ROOT, "%.2f kW", Double.parseDouble(p[1]) / 1000)));
            }
            tooltipIf(new Rect(px, y - 1, font.width(power), 10), tip);
        }
        if (!h.problems().isEmpty()) {
            Component text = Component.empty().append("⚠ ").append(problem(h.problems().get(0)));
            g.drawString(font, text, x, y + 12, AMBER);
            List<Component> all = new ArrayList<>();
            for (String p : h.problems()) all.add(problem(p));
            tooltipIf(new Rect(x, y + 11, font.width(text), 10), all);
        }
    }

    @Override
    protected void over(GuiGraphics g) {
        edit.renderOpen(g, mouseX(), mouseY());
    }

    /** The side panel's own: a grouped import's ticks and arrows, and the numbers typed there (a product's keep). */
    @Override
    protected boolean first(double x, double y, int button) {
        if (!openKey().equals("flow") || !panelAt.contains(x, y)) return false; // nothing scrolled out of sight
        for (Hit h : hits) {
            Runnable act = button == 0 ? h.act() : button == 1 ? h.other() : null;
            if (act == null || !h.at().contains(x, y)) continue;
            act.run();
            return true;
        }
        return false;
    }

    /** A good's name as the player reads it (a mineral partly in signs), or "Fuel". Build onto it from Component.empty(). */
    private static Component itemName(String id) {
        if (id.startsWith(Good.FLUID)) return Component.translatable("concord.fluid." + id.substring(Good.FLUID.length()));
        if (id.equals("concord:fuel")) return Component.translatable("concord.screen.workshop.fuel");
        return ClientState.goodName(id);
    }

    private static String blockName(String id) {
        return BuiltInRegistries.BLOCK.get(ResourceLocation.parse(id)).getName().getString();
    }

    private static boolean box(Link l) {
        return dev.concord.sim.process.Box.isBox(l.from()) || dev.concord.sim.process.Box.isBox(l.to());
    }

    private static int tint(int state) {
        return switch (state) {
            case 1 -> AMBER;
            case 2 -> GREEN;
            case 3 -> RED;
            default -> 0;
        };
    }

    /** Lays the flow out: machines by how far down the chain they are, containers under them. */
    private void build() {
        byId = new LinkedHashMap<>();
        for (Node n : view.nodes()) byId.put(n.id(), n);
        Map<String, Integer> col = new HashMap<>();
        for (Node n : view.nodes()) if (n.kind().equals("group")) col.put(n.id(), 0);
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
        int cols = 1;
        for (int c : col.values()) cols = Math.max(cols, c + 1);
        // Containers: a row of their own under the machines.
        Map<Integer, Integer> tall = new HashMap<>();
        for (Node n : view.nodes()) if (n.kind().equals("group")) tall.merge(col.get(n.id()), 1, Integer::sum);
        int under = 0, boxes = 0;
        for (int t : tall.values()) under = Math.max(under, t);
        Map<Integer, Integer> rows = new HashMap<>();
        Map<String, Layout.Cell> cells = new LinkedHashMap<>();
        List<Graph.Node> nodes = new ArrayList<>();
        for (Node n : view.nodes()) {
            boolean box = n.kind().equals("box");
            int c = box ? boxes % cols : col.get(n.id()), r = box ? under + boxes++ / cols : rows.merge(c, 1, Integer::sum) - 1;
            cells.put(n.id(), new Layout.Cell(c, r));
            String title, sub;
            Component subText = null;
            if (box) {
                title = partName(n);
                sub = (goods(n.id(), true).isEmpty() ? Component.translatable("concord.screen.workshop.anything").getString() + " · " : "") + Math.round(n.num(0));
            } else {
                title = groupName(n);
                sub = n.output().isEmpty() ? "" : "→ " + itemName(n.output()).getString();
                if (!n.output().isEmpty()) subText = Component.empty().append("→ ").append(itemName(n.output()));
            }
            nodes.add(new Graph.Node(n.id(), c, r, title, sub, true, null, false, null, subText, ClientState.blockIcon(n.label())));
        }
        List<Graph.Tag> tags = new ArrayList<>();
        for (Node n : view.nodes()) {
            tag(tags, n.id(), true);
            tag(tags, n.id(), false);
        }
        graph.tags(tags);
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
            String label = box(l) ? itemName(l.item()).getString() : null;
            edges.add(new Graph.Edge(l.from(), l.to(), false, false, label, routes.get(i), tint(l.state()))
                    .carrying(List.of(ClientState.goodIcon(l.item()))));
        }
        graph.set(nodes, edges);
    }

    /** "in" or "out" under a box: what it has from the stockpiles or tanks, or exports; in amber or red where something's amiss. */
    private void tag(List<Graph.Tag> tags, String id, boolean in) {
        List<Component> tip = new ArrayList<>();
        int colour = GREY;
        for (Good x : goods(id, in)) {
            boolean off = x.places().contains(in ? Good.IMPORTS : Good.EXPORT) || x.item().startsWith(Good.FLUID);
            if (x.state() == Good.NOWHERE) {
                tip.add(Component.empty().append(itemName(x.item())).append(": ").append(Component.translatable("concord.screen.workshop." + (in ? "nothing" : "stays")))
                        .withStyle(net.minecraft.ChatFormatting.GOLD));
            } else if (off) {
                tip.add(Component.empty().append(itemName(x.item())).withStyle(x.state() == Good.NONE ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.WHITE));
            } else {
                continue;
            }
            colour = colour == RED || x.state() == Good.NONE ? RED : colour == AMBER || x.state() != Good.FINE ? AMBER : colour;
        }
        if (!tip.isEmpty()) tags.add(new Graph.Tag(id, !in, Component.translatable("concord.screen.workshop.tag." + (in ? "in" : "out")).getString(), colour, tip));
    }

    private static Component problem(String code) {
        String[] p = code.split(":", 3);
        return switch (p[0]) {
            case "missing" -> Component.translatable("concord.screen.workshop.problem.missing", itemName(p[1] + ":" + p[2]));
            case "short" -> {
                int cut = p[2].lastIndexOf(':');
                yield Component.translatable("concord.screen.workshop.problem.short", itemName(p[1] + ":" + p[2].substring(0, cut)));
            }
            case "hanging", "full" -> Component.translatable("concord.screen.workshop.problem." + p[0], itemName(p[1] + ":" + p[2]));
            case "idle" -> Component.translatable("concord.screen.workshop.problem.idle", blockName(p[1] + ":" + p[2]));
            case "dry" -> Component.translatable("concord.screen.workshop.problem.dry", blockName(p[1] + ":" + p[2]));
            case "unlinked" -> Component.translatable("concord.screen.workshop.problem.unlinked", itemName(p[1] + ":" + p[2]));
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
        int x = r.x(), y = r.y() + 2 - panelScroll;
        hits.clear();
        panelTall = 0;
        if (n == null) {
            outline(null);
            if (graph.line() != null) {
                line(g, graph.line(), x, y, r.right() - 4);
                return;
            }
            dev.concord.client.ui.Page.wrapped(g, font, Component.translatable("concord.screen.workshop.pick"), x, y, r.w() - 4, DIM);
            return;
        }
        switch (n.kind()) {
            case "box" -> {
                var b = view.lines().box(n.id());
                if (b == null) return;
                outline(panelAt.contains(mouseX(), mouseY()) ? b.pos() : null);
                int in = dev.concord.client.ui.Icon.line(g, ClientState.blockIcon(n.label()), x, y);
                named(g, partName(n), b.name(), b.pos(), x + in, y, r.w() - 4 - in, GOLD);
                y += 16;
                y = goods(g, n.id(), b.takes(), true, x, y, r.right());
                if (b.takes().isEmpty()) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.anything"), x, y, GREY);
                    y += 11;
                }
                y = add(g, n.id(), b, x, y);
                if (!b.gives().isEmpty()) y = goods(g, n.id(), b.gives(), false, x, y + 6, r.right());
                y += 6;
                if (b.holds().isEmpty()) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.box_empty"), x, y, DIM);
                    y += 11;
                }
                for (var h : b.holds()) {
                    String count = String.valueOf(h.count());
                    dev.concord.client.ui.Page.text(g, font, itemName(h.item()), x + dev.concord.client.ui.Icon.line(g, ClientState.goodIcon(h.item()), x, y), y, r.w() - 12 - dev.concord.client.ui.Icon.STEP - font.width(count), WHITE);
                    g.drawString(font, count, r.right() - 4 - font.width(count), y, GREY);
                    y += 11;
                }
                auto(g, x, y + 4);
            }
            case "group" -> {
                var one = view.lines().of(n.id());
                int in = dev.concord.client.ui.Icon.line(g, ClientState.blockIcon(n.label()), x, y);
                if (one != null && one.machines().size() == 1) named(g, groupName(n), one.machines().get(0).name(), one.machines().get(0).pos(), x + in, y, r.w() - 4 - in, GOLD);
                else g.drawString(font, groupName(n), x + in, y, GOLD);
                y += 14;
                List<String> efforts = new ArrayList<>();
                if (n.num(2) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_hand", Math.round(n.num(2))).getString());
                if (n.num(3) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_shaft", Math.round(n.num(3))).getString());
                if (n.num(4) > 0) efforts.add(Component.translatable("concord.screen.workshop.by_heat", Math.round(n.num(4))).getString());
                y = row(g, x, y, "effort", efforts.isEmpty() ? "—" : String.join(", ", efforts), GREY);
                if (n.num(3) > 0) y = row(g, x, y, "power", Math.round(n.num(1)) + " W", GREY);
                var c = view.lines().of(n.id());
                if (c != null) y = recipe(g, n, c, x, y + 4, r.right());
                if (c != null) {
                    y += 4;
                    if (!c.takes().isEmpty()) y = goods(g, n.id(), c.takes(), true, x, y, r.right()) + 6;
                    if (!c.makes().isEmpty()) y = goods(g, n.id(), c.makes(), false, x, y, r.right());
                }
                auto(g, x, y + 4);
            }
            default -> {
            }
        }
        panelTall = y + 16 + panelScroll - r.y(); // the way back to its own lines is under y
    }

    /**
     * A grouped import's members: allowed ones first in priority order (a tick, the name, the stock,
     * arrows to move it), then the rest unticked. Workers fetch the first allowed one in stock.
     */
    private int members(GuiGraphics g, dev.concord.network.StaffView.Group grp, int x, int y, int right) {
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
            dev.concord.client.ui.Page.text(g, font, itemName(m.item()), name.x() + dev.concord.client.ui.Icon.line(g, ClientState.goodIcon(m.item()), name.x(), y), y, name.w() - dev.concord.client.ui.Icon.STEP, m.allowed() ? WHITE : DIM);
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
        return y;
    }

    /** The group's recipe, for all its machines; under it, where there are several, each machine's own. */
    private int recipe(GuiGraphics g, Node n, WorkshopViewPayload.Choice c, int x, int y, int right) {
        y = recipe(g, n, c, Component.translatable("concord.screen.workshop.label.recipe"), c.pinned(), x, y, right, id -> flow("recipe", c.id(), id, ""));
        BlockPos over = null;
        if (c.machines().size() > 1) {
            y += 4;
            for (var m : c.machines()) {
                if (panelAt.contains(mouseX(), mouseY()) && new Rect(x, y - 1, right - x, 11).contains(mouseX(), mouseY())) over = m.pos();
                named(g, m.name().isEmpty() ? blockName(n.label()) + " " + m.number() : m.name(), m.name(), m.pos(), x, y, 60, GREY);
                y = recipe(g, n, c, Component.empty(), m.pinned(), x, y, right,
                        id -> flow("machine", String.valueOf(m.pos().asLong()), id, ""));
            }
        }
        outline(over);
        return y;
    }

    /** A recipe picker's row: what's picked, or "auto" and the one it works out; click for the others. */
    private int recipe(GuiGraphics g, Node n, WorkshopViewPayload.Choice c, Component label, String pinned, int x, int y, int right,
                       java.util.function.Consumer<String> pick) {
        Component now = Component.empty();
        for (String o : c.options()) if (optionId(o).equals(n.recipe())) now = recipeSide(o, 2);
        Component shown = pinned.isEmpty() ? Component.translatable("concord.screen.workshop.auto_recipe", now) : now;
        var icon = net.minecraft.world.item.ItemStack.EMPTY;
        for (String o : c.options()) if (optionId(o).equals(n.recipe())) icon = recipeIcon(o);
        int in = dev.concord.client.ui.Icon.room(icon);
        Rect at = new Rect(x + 62, y - 1, Math.max(20, Math.min(right - x - 62, font.width(shown) + 10 + in)), 10);
        boolean over = at.contains(mouseX(), mouseY()) && c.options().size() > 0;
        if (over) g.fill(at.x(), at.y(), at.right(), at.bottom(), 0x30FFFFFF);
        dev.concord.client.ui.Page.text(g, font, label, x, y, 60, GREY);
        dev.concord.client.ui.Page.text(g, font, Component.empty().append(shown).append(" ▾"), at.x() + dev.concord.client.ui.Icon.line(g, icon, at.x(), y), y, at.w() - in, pinned.isEmpty() ? GREY : WHITE);
        if (over && !now.getString().isEmpty()) for (String o : c.options()) if (optionId(o).equals(n.recipe())) tooltip(List.of(recipeName(o)));
        hits.add(new Hit(at, () -> {
            // By what's made, the rest on hover; where two make the same, what goes in too.
            List<String> sorted = new ArrayList<>(c.options());
            sorted.sort(java.util.Comparator.comparing(o -> recipeMade(o).getString(), String.CASE_INSENSITIVE_ORDER));
            Map<String, Integer> alike = new HashMap<>();
            for (String o : sorted) alike.merge(recipeMade(o).getString(), 1, Integer::sum);
            List<dev.concord.client.ui.Picker.Row> rows = new ArrayList<>();
            rows.add(dev.concord.client.ui.Picker.Row.pinned(Component.translatable("concord.screen.workshop.auto")));
            int current = 0;
            for (int i = 0; i < sorted.size(); i++) {
                String o = sorted.get(i);
                Component made = recipeMade(o);
                rows.add(dev.concord.client.ui.Picker.Row.of(recipeIcon(o), made,
                        alike.get(made.getString()) > 1 ? recipeSide(o, 1) : Component.empty(), recipeName(o)));
                if (optionId(o).equals(pinned)) current = i + 1;
            }
            var picker = new dev.concord.client.ui.Picker(at.x(), at.bottom() + 1, rows, current,
                    i -> pick.accept(i == 0 ? "" : optionId(sorted.get(i - 1)))).filters(filters(sorted, 1));
            popup(sorted.size() >= LONG_LIST ? picker : picker.plain());
        }));
        return y + 12;
    }

    /** The picked line: its ends (a click picks one), and what goes along it, each with an × that stops it going there. */
    private void line(GuiGraphics g, Graph.Line line, int x, int y, int right) {
        for (String id : List.of(line.from(), line.to())) {
            Node n = byId.get(id);
            if (n == null) return;
            int tx = x;
            if (id.equals(line.to())) {
                g.drawString(font, "→", x, y, GREY);
                tx += font.width("→ ");
            }
            int left = tx;
            tx += dev.concord.client.ui.Icon.line(g, ClientState.blockIcon(n.label()), tx, y);
            Component name = place(id);
            Rect at = new Rect(left, y - 1, Math.min(right, tx + font.width(name)) - left, 10);
            dev.concord.client.ui.Page.text(g, font, at.contains(mouseX(), mouseY()) ? name.copy().withStyle(net.minecraft.ChatFormatting.UNDERLINE) : name, tx, y, right - tx, GOLD);
            hits.add(new Hit(at, () -> graph.select(id)));
            y += 12;
        }
        y += 4;
        for (Link l : view.links()) {
            if (!l.from().equals(line.from()) || !l.to().equals(line.to())) continue;
            int in = dev.concord.client.ui.Icon.line(g, ClientState.goodIcon(l.item()), x, y);
            dev.concord.client.ui.Page.text(g, font, itemName(l.item()), x + in, y, right - 12 - x - in, tint(l.state()) == 0 ? WHITE : tint(l.state()));
            Rect cross = new Rect(right - 8, y - 1, 9, 10);
            boolean over = cross.contains(mouseX(), mouseY());
            g.drawString(font, "×", cross.x() + 1, y, over ? RED : GREY);
            Good now = of(goods(l.from(), false), l.item());
            if (now != null) hits.add(new Hit(cross, () -> flow("send", l.from(),
                    String.join(",", now.places().stream().filter(p -> !p.equals(l.to())).toList()), l.item())));
            y += 12;
        }
        panelTall = 0;
    }

    /** A list of goods: what's taken and from where, or what's given and to where. */
    private int goods(GuiGraphics g, String id, List<Good> goods, boolean in, int x, int y, int right) {
        g.drawString(font, Component.translatable("concord.screen.workshop." + (in ? "takes" : view.lines().box(id) != null ? "gives" : "makes")), x, y, GREY);
        Component to = Component.translatable("concord.screen.workshop." + (in ? "takes_from" : "makes_to"));
        g.drawString(font, to, right - 4 - font.width(to), y, GREY);
        g.fill(x, y + 10, right - 4, y + 11, 0xFF3A3A3A);
        y += 14;
        for (Good x1 : goods) y = good(g, id, x1, in, x, y, right - 4);
        return y;
    }

    /** One good: its name, and the place it comes from or goes to (click for the others); under it a grouped import's members, or a product's keep. */
    private int good(GuiGraphics g, String id, Good good, boolean in, int x, int y, int right) {
        boolean fluid = good.item().startsWith(Good.FLUID), nowhere = good.places().isEmpty();
        List<String> shown = nowhere ? good.open() : good.places();
        Component where = fluid ? Component.translatable("concord.screen.workshop.tanks", Math.round(good.num(0)))
                : shown.isEmpty() ? Component.translatable("concord.screen.workshop." + (in ? "nothing" : "stays"))
                : shown.size() > 1 ? Component.translatable("concord.screen.workshop.places", shown.size()) : place(shown.get(0));
        int colour = good.state() == Good.NONE ? RED : good.state() != Good.FINE ? AMBER : fluid || nowhere ? GREY : WHITE;
        Component value = fluid ? where : Component.empty().append(where).append(" ▾");
        Node one = shown.size() == 1 ? byId.get(shown.get(0)) : null;
        var whereIcon = one == null ? net.minecraft.world.item.ItemStack.EMPTY : ClientState.blockIcon(one.label());
        int in1 = dev.concord.client.ui.Icon.room(whereIcon), w = Math.min(font.width(value) + in1, (right - x) * 3 / 5);
        Rect at = new Rect(right - w - 1, y - 1, w + 2, 10);
        var grp = in ? groupOf(good.item()) : null;
        Component name = Component.empty().append(grp == null ? "" : folds.isOpen(good.item()) ? "▾ " : "▸ ").append(itemName(good.item()));
        int in0 = dev.concord.client.ui.Icon.line(g, ClientState.goodIcon(good.item()), x, y);
        Rect named = new Rect(x, y - 1, at.x() - x - 4, 10);
        dev.concord.client.ui.Page.text(g, font, name, x + in0, y, named.w() - in0, WHITE);
        if (grp != null) hits.add(new Hit(named, () -> folds.toggle(good.item())));
        boolean over = !fluid && at.contains(mouseX(), mouseY()) && panelAt.contains(mouseX(), mouseY());
        if (over) g.fill(at.x(), at.y(), at.right(), at.bottom(), 0x30FFFFFF);
        dev.concord.client.ui.Page.text(g, font, value, at.x() + 1 + dev.concord.client.ui.Icon.line(g, whereIcon, at.x(), y), y, w - in1, colour);
        if (over && shown.size() > 1) tooltip(shown.stream().map(this::place).toList());
        else if (over && good.state() == Good.NONE) tooltip(List.of(Component.translatable("concord.screen.workshop.none_to_be_had")));
        if (!fluid) hits.add(new Hit(at, () -> places(id, good, in, at)));
        y += 11;
        if (grp != null && folds.isOpen(good.item())) y = members(g, grp, x + 6, y + 1, right) + 3;
        if (!in && good.nums().size() > 2) y = keep(g, good, x + 6, y);
        return y;
    }

    /** The places a good could come from or go to, a tick each. */
    private void places(String id, Good good, boolean in, Rect at) {
        List<String> options = good.options();
        List<dev.concord.client.ui.Picker.Row> rows = new ArrayList<>();
        Set<Integer> on = new HashSet<>();
        for (int i = 0; i < options.size(); i++) {
            String o = options.get(i);
            Node n = byId.get(o);
            var icon = n == null ? net.minecraft.world.item.ItemStack.EMPTY
                    : ClientState.blockIcon(n.label());
            // Which of two forges: what it makes. A container that gives to any machine says so.
            Component detail = n == null ? Component.empty() : n.kind().equals("group") ? Component.empty().append("→ ").append(itemName(n.output()))
                    : good.open().contains(o) ? Component.translatable("concord.screen.workshop.open") : Component.empty();
            rows.add(dev.concord.client.ui.Picker.Row.of(icon, place(o), detail));
            if (good.places().contains(o)) on.add(i);
        }
        rows.add(dev.concord.client.ui.Picker.Row.pinned(Component.translatable("concord.screen.workshop." + (in ? "nothing" : "stays"))));
        var picker = new dev.concord.client.ui.Picker(at.x(), at.bottom() + 1, rows, -1, i -> {
        }).ticks(on, set -> flow(in ? "bring" : "send", id, String.join(",", set.stream().sorted().map(options::get).toList()), good.item()));
        popup(options.size() >= LONG_LIST ? picker : picker.plain());
    }

    /** What the settlement has of a product, and how many it keeps before no more is made (click to type it). */
    private int keep(GuiGraphics g, Good good, int x, int y) {
        Component stock = Component.translatable("concord.screen.workshop.stock", Math.round(good.num(0)));
        g.drawString(font, stock, x, y, good.num(2) > 0 ? GREEN : DIM);
        Component keep = good.num(1) >= 0 ? Component.translatable("concord.screen.workshop.keep", Math.round(good.num(1))) : Component.translatable("concord.screen.workshop.keep_any");
        Component text = Component.empty().append(keep).append(" ✎");
        Rect at = new Rect(x + font.width(stock) + 6, y - 1, font.width(text) + 2, 10);
        boolean over = at.contains(mouseX(), mouseY()) && panelAt.contains(mouseX(), mouseY());
        if (over) {
            g.fill(at.x(), at.y(), at.right(), at.bottom(), 0x30FFFFFF);
            tooltip(List.of(Component.translatable("concord.screen.workshop.keep_tip")));
        }
        g.drawString(font, text, at.x() + 1, y, good.num(1) >= 0 ? GREY : DIM);
        hits.add(new Hit(at, () -> edit.open(font, new Rect(at.x(), at.y(), Math.max(40, at.w()), 10), good.num(1) >= 0 ? String.valueOf(Math.round(good.num(1))) : "", 6,
                text1 -> keep(good.item(), text1)), () -> keep(good.item(), "")));
        return y + 12;
    }

    private void keep(String item, String amount) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.KeepPayload(view.pos(), item, amount));
    }

    /** One more thing linked into a container: from whoever makes it here, or else from the stockpiles. */
    private int add(GuiGraphics g, String id, WorkshopViewPayload.Box b, int x, int y) {
        Map<String, List<String>> from = new LinkedHashMap<>();
        for (var c : view.lines().groups()) {
            for (Good m : c.makes()) if (m.options().contains(id)) from.computeIfAbsent(m.item(), k -> new ArrayList<>()).add(c.id());
        }
        for (var c : view.lines().groups()) for (Good t : c.takes()) if (!t.item().startsWith(Good.FLUID)) from.putIfAbsent(t.item(), List.of(Good.IMPORTS));
        for (Good t : b.takes()) from.remove(t.item());
        if (from.isEmpty()) return y;
        Component text = Component.translatable("concord.screen.workshop.add");
        Rect at = new Rect(x - 1, y - 1, font.width(text) + 2, 10);
        g.drawString(font, text, x, y, at.contains(mouseX(), mouseY()) ? WHITE : DIM);
        hits.add(new Hit(at, () -> {
            List<String> items = List.copyOf(from.keySet());
            List<dev.concord.client.ui.Picker.Row> rows = new ArrayList<>();
            for (String item : items) {
                var icon = ClientState.goodIcon(item);
                List<String> places = from.get(item);
                rows.add(dev.concord.client.ui.Picker.Row.of(icon, itemName(item), places.size() == 1 ? place(places.get(0)) : Component.translatable("concord.screen.workshop.places", places.size())));
            }
            var picker = new dev.concord.client.ui.Picker(at.x(), at.bottom() + 1, rows, -1, i -> flow("bring", id, String.join(",", from.get(items.get(i))), items.get(i)));
            popup(items.size() >= LONG_LIST ? picker : picker.plain());
        }));
        return y + 12;
    }

    /** Once the lines are the chief's: a way back to every maker feeding every taker. */
    private void auto(GuiGraphics g, int x, int y) {
        if (!view.lines().custom()) return;
        Component text = Component.translatable("concord.screen.workshop.lines_auto");
        Rect at = new Rect(x - 1, y - 1, font.width(text) + 2, 10);
        g.drawString(font, text, x, y, at.contains(mouseX(), mouseY()) ? WHITE : DIM);
        hits.add(new Hit(at, () -> flow("auto", "", "", "")));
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
}
