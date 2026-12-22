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
 * details: a group's recipe can be picked there, and its lines in and out taken away (×). Pull a
 * line from one box onto another to link them (a popup asks which good when several fit). Its
 * containers stand in a row under the machines: anything in and out until they're linked. The
 * header has its machines and the power coming in through its wall bearings (hover: each), and the
 * worst problem (hover: all of them). Refreshes every second.
 */
public class WorkshopScreen extends WorkedScreen {
    private static final int GREEN = 0xFF80E080, MARGIN = 14;

    private WorkshopViewPayload view;
    private final TitleEdit planEdit = new TitleEdit(60);
    /** Where the picked import's plan was drawn (click to type it), or null. */
    private Rect planAt;
    /** Where a product's "keep" is typed, while its box is picked. */
    private Rect keepAt;
    private final Graph graph = new Graph("workshop").spacing(80).links(this::canLink, this::link);
    private final Split split = new Split("workshop", Split.Keep.RIGHT, 150, 160, 120, 10);
    private Map<String, Node> byId = new HashMap<>();
    private final dev.concord.client.ui.Table<dev.concord.network.StaffView.Worker> workers = staffTable();

    /** Clickable bits of the side panel this frame: a grouped import's ticks and its priority arrows. */
    private record Hit(Rect at, Runnable act) {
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

    /** What a box sends along its lines: an import its item, a group what it makes. */
    private List<String> makes(String id) {
        Node n = byId.get(id);
        if (n == null) return List.of();
        if (n.kind().equals("in")) return List.of(n.label());
        if (n.kind().equals("box")) { // anything a machine here takes
            java.util.Set<String> all = new java.util.LinkedHashSet<>();
            for (var g : view.lines().groups()) all.addAll(g.takes());
            return List.copyOf(all);
        }
        var c = n.kind().equals("group") ? view.lines().of(id) : null;
        return c == null ? List.of() : c.makes();
    }

    /** The goods a line from one box to another could carry that none does yet. */
    private List<String> goods(String from, String to) {
        Node t = byId.get(to);
        if (t != null && t.kind().equals("out")) { // what it makes, or what's linked to a container
            String item = t.label();
            boolean has = from.startsWith(dev.concord.sim.process.Box.PREFIX) ? view.links().stream().anyMatch(l -> l.to().equals(from) && l.item().equals(item) && !l.from().startsWith("in:"))
                    : makes(from).contains(item) && !from.startsWith("in:");
            return has && view.links().stream().noneMatch(l -> l.from().equals(from) && l.to().equals(to)) ? List.of(item) : List.of();
        }
        var c = t != null && t.kind().equals("group") ? view.lines().of(to) : null;
        boolean box = t != null && t.kind().equals("box");
        if (c == null && !box || box && from.startsWith(dev.concord.sim.process.Box.PREFIX)) return List.of();
        List<String> out = new ArrayList<>();
        for (String item : makes(from)) {
            if (!box && !c.takes().contains(item)) continue;
            boolean there = false;
            for (Link l : view.links()) if (l.from().equals(from) && l.to().equals(to) && l.item().equals(item)) there = true;
            if (!there) out.add(item);
        }
        return out;
    }

    private boolean canLink(String from, String to) {
        return !goods(from, to).isEmpty();
    }

    private void link(String from, String to) {
        List<String> goods = goods(from, to);
        if (goods.size() == 1) {
            flow("link", from, to, goods.get(0));
            return;
        }
        List<Component> names = new ArrayList<>();
        names.add(Component.translatable("concord.screen.workshop.link_all"));
        for (String item : goods) names.add(itemName(item));
        popup(new dev.concord.client.ui.Popup(mouseX(), mouseY(), names, -1, i -> {
            if (i > 0) flow("link", from, to, goods.get(i - 1));
            else for (String item : goods) flow("link", from, to, item);
        }));
    }

    /** From so many recipes on, the list has a search box. */
    private static final int LONG_LIST = 8;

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
        var id = net.minecraft.resources.ResourceLocation.tryParse(p[2].split(",")[0]);
        return id == null ? net.minecraft.world.item.ItemStack.EMPTY
                : new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.get(id));
    }

    private static String optionId(String option) {
        int cut = option.indexOf('|');
        return cut < 0 ? option : option.substring(0, cut);
    }

    /** A box's name in a list of lines: its machines, or its item. */
    private Component boxName(String id) {
        Node n = byId.get(id);
        if (n == null) return Component.literal(id);
        return n.kind().equals("group") ? Component.literal(groupName(n)) : n.kind().equals("box") ? Component.literal(partName(n)) : itemName(n.label());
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
        hits.add(new Hit(at, () -> planEdit.open(font, new Rect(x, y - 1, 110, 10), given, 24, name -> flow("name", String.valueOf(part.asLong()), name, ""))));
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
                if (!java.util.Objects.equals(panelOf, graph.selected())) panelScroll = 0;
                panelOf = graph.selected();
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
        planEdit.renderOpen(g, mouseX(), mouseY());
    }

    /** The side panel's own: a grouped import's ticks and arrows, and the numbers typed there (a product's keep, an import's plan). */
    @Override
    protected boolean first(double x, double y, int button) {
        if (!openKey().equals("flow") || !panelAt.contains(x, y)) return false; // nothing scrolled out of sight
        if (button == 0) {
            for (Hit h : hits) {
                if (h.at().contains(x, y)) {
                    h.act().run();
                    return true;
                }
            }
        }
        Node picked = graph.selected() == null ? null : byId.get(graph.selected());
        if (keepAt != null && picked != null && picked.kind().equals("out") && keepAt.contains(x, y)) {
            String item = picked.label();
            if (button == 1) {
                net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.KeepPayload(view.pos(), item, ""));
            } else if (button == 0) {
                planEdit.open(font, keepAt, picked.num(5) >= 0 ? String.valueOf(Math.round(picked.num(5))) : "", 6,
                        text -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(new dev.concord.network.KeepPayload(view.pos(), item, text)));
            }
            return true;
        }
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
        return false;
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
            int c = box ? 1 + boxes % last : col.get(n.id()), r = box ? under + boxes++ / last : rows.merge(c, 1, Integer::sum) - 1;
            cells.put(n.id(), new Layout.Cell(c, r));
            String title, sub, note = null;
            Component titleText = null, subText = null;
            switch (n.kind()) {
                case "group" -> {
                    title = groupName(n);
                    sub = n.output().isEmpty() ? "" : "→ " + itemName(n.output()).getString();
                    if (!n.output().isEmpty()) subText = Component.empty().append("→ ").append(itemName(n.output()));
                }
                case "box" -> {
                    title = partName(n);
                    boolean linked = view.links().stream().anyMatch(l -> l.from().equals(n.id()) || l.to().equals(n.id()));
                    sub = (linked ? "" : Component.translatable("concord.screen.workshop.anything").getString() + " · ") + Math.round(n.num(0));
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
                    if (view.header().problems().contains("hanging:" + n.label())) note = Component.translatable("concord.screen.workshop.not_exported").getString();
                    else if (n.nums().size() > 6 && n.num(6) > 0) note = Component.translatable("concord.screen.workshop.enough").getString();
                }
            }
            nodes.add(new Graph.Node(n.id(), c, r, title, sub, n.kind().equals("group") || n.kind().equals("box"), note, false, titleText, subText));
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
            String label = l.rate() < 0 ? itemName(l.item()).getString() : l.from().startsWith("fluid:") ? litres(l.rate()) : rates(l.rate(), l.actual());
            edges.add(new Graph.Edge(l.from(), l.to(), false, false, label, routes.get(i), tint(l.state())));
        }
        graph.set(nodes, edges);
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
        planAt = null;
        keepAt = null;
        hits.clear();
        panelTall = 0;
        if (n == null || !n.kind().equals("group") && !n.kind().equals("box")) outline(null);
        if (n == null) {
            dev.concord.client.ui.Page.wrapped(g, font, Component.translatable("concord.screen.workshop.pick"), x, y, r.w() - 4, DIM);
            return;
        }
        switch (n.kind()) {
            case "box" -> {
                var b = view.lines().box(n.id());
                if (b == null) return;
                outline(panelAt.contains(mouseX(), mouseY()) ? b.pos() : null);
                named(g, partName(n), b.name(), b.pos(), x, y, r.w() - 4, GOLD);
                y += 16;
                boolean in = false, out = false;
                for (Link l : view.links()) {
                    if (!l.to().equals(n.id())) continue;
                    y = line(g, x, y, r.right(), Component.empty().append("← ").append(boxName(l.from())).append(l.from().startsWith("in:") ? "" : " (" + itemName(l.item()).getString() + ")"), l);
                    in = true;
                }
                if (!in) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.anything_in"), x, y, GREY);
                    y += 11;
                }
                for (Link l : view.links()) {
                    if (!l.from().equals(n.id())) continue;
                    y = line(g, x, y, r.right(), Component.empty().append("→ ").append(l.to().startsWith("out:") ? Component.translatable("concord.screen.workshop.leaves", itemName(l.item()))
                            : Component.empty().append(boxName(l.to())).append(" (" + itemName(l.item()).getString() + ")")), l);
                    out |= !l.to().startsWith("out:");
                }
                if (!out) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.anything_out"), x, y, GREY);
                    y += 11;
                }
                y += 6;
                if (b.holds().isEmpty()) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.box_empty"), x, y, DIM);
                    y += 11;
                }
                for (var h : b.holds()) {
                    String count = String.valueOf(h.count());
                    dev.concord.client.ui.Page.text(g, font, itemName(h.item()), x, y, r.w() - 12 - font.width(count), WHITE);
                    g.drawString(font, count, r.right() - 4 - font.width(count), y, GREY);
                    y += 11;
                }
                auto(g, x, y + 4);
            }
            case "group" -> {
                var one = view.lines().of(n.id());
                if (one != null && one.machines().size() == 1) named(g, groupName(n), one.machines().get(0).name(), one.machines().get(0).pos(), x, y, r.w() - 4, GOLD);
                else g.drawString(font, groupName(n), x, y, GOLD);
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
                var c = view.lines().of(n.id());
                if (c != null) y = recipe(g, n, c, x, y + 4, r.right());
                if (c != null) {
                    y += 4;
                    for (String item : c.takes()) {
                        boolean any = false;
                        for (Link l : view.links()) {
                            if (!l.to().equals(n.id()) || !l.item().equals(item) || l.from().startsWith("fluid:")) continue;
                            y = line(g, x, y, r.right(), Component.empty().append("← ").append(boxName(l.from()))
                                    .append(item.equals(l.from().substring(Math.min(3, l.from().length()))) ? "" : " (" + itemName(item).getString() + ")"), l);
                            any = true;
                        }
                        if (!any) {
                            g.drawString(font, Component.translatable("concord.screen.workshop.nothing_brings", itemName(item)), x, y, AMBER);
                            y += 11;
                        }
                    }
                    for (Link l : view.links()) {
                        if (!l.from().equals(n.id())) continue;
                        if (l.to().startsWith("out:")) {
                            y = line(g, x, y, r.right(), Component.empty().append("→ ").append(Component.translatable("concord.screen.workshop.leaves", itemName(l.item()))), l);
                        } else {
                            y = line(g, x, y, r.right(), Component.empty().append("→ ").append(boxName(l.to())).append(" (" + itemName(l.item()).getString() + ")"), l);
                        }
                    }
                }
                auto(g, x, y + 4);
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
                y += 4;
                boolean any = false;
                for (Link l : view.links()) {
                    if (!l.from().equals(n.id())) continue;
                    y = line(g, x, y, r.right(), Component.empty().append("→ ").append(boxName(l.to())), l);
                    any = true;
                }
                if (!any) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.goes_nowhere"), x, y, AMBER);
                    y += 11;
                }
                var grp = groupOf(n.label());
                if (grp != null) y = members(g, grp, x, y + 6, r.right());
                auto(g, x, y + 4);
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
                boolean any = false;
                for (Link l : view.links()) {
                    if (!l.to().equals(n.id())) continue;
                    y = line(g, x, y, r.right(), Component.empty().append("← ").append(boxName(l.from())), l);
                    any = true;
                }
                if (!any) {
                    g.drawString(font, Component.translatable("concord.screen.workshop.not_exported"), x, y, AMBER);
                    y += 11;
                }
                y += 4;
                y = row(g, x, y, "leaving", rates(n.num(0), n.num(3)), GREY);
                if (n.nums().size() > 6) {
                    y = row(g, x, y, "in_stock", String.valueOf(Math.round(n.num(4))), n.num(6) > 0 ? GREEN : GREY);
                    String keep = n.num(5) >= 0 ? String.valueOf(Math.round(n.num(5))) : Component.translatable("concord.screen.workshop.no_limit").getString();
                    keepAt = new Rect(x + 62, y - 1, Math.max(40, font.width(keep) + 14), 10);
                    boolean over = keepAt.contains(mouseX(), mouseY());
                    if (over) g.fill(keepAt.x(), keepAt.y(), keepAt.right(), keepAt.bottom(), 0x30FFFFFF);
                    row(g, x, y, "keep", keep + " ✎", n.num(5) >= 0 ? WHITE : DIM);
                    if (over) tooltip(List.of(Component.translatable("concord.screen.workshop.keep_tip")));
                }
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
        Rect at = new Rect(x + 62, y - 1, Math.max(20, Math.min(right - x - 62, font.width(shown) + 10)), 10);
        boolean over = at.contains(mouseX(), mouseY()) && c.options().size() > 0;
        if (over) g.fill(at.x(), at.y(), at.right(), at.bottom(), 0x30FFFFFF);
        dev.concord.client.ui.Page.text(g, font, label, x, y, 60, GREY);
        dev.concord.client.ui.Page.text(g, font, Component.empty().append(shown).append(" ▾"), at.x(), y, at.w(), pinned.isEmpty() ? GREY : WHITE);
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
                    i -> pick.accept(i == 0 ? "" : optionId(sorted.get(i - 1))));
            popup(sorted.size() >= LONG_LIST ? picker : picker.plain());
        }));
        return y + 12;
    }

    /** A line in the side panel, with an × that takes it away. */
    private int line(GuiGraphics g, int x, int y, int right, Component text, Link l) {
        Rect cross = new Rect(right - 9, y - 1, 9, 10);
        boolean over = cross.contains(mouseX(), mouseY());
        dev.concord.client.ui.Page.text(g, font, text, x, y, right - x - 12, l.state() == 1 ? AMBER : l.state() == 3 ? RED : WHITE);
        g.drawString(font, "×", cross.x() + 1, y, over ? RED : GREY);
        if (over) tooltip(List.of(Component.translatable("concord.screen.workshop.unlink")));
        hits.add(0, new Hit(cross, () -> flow("unlink", l.from(), l.to(), l.item())));
        return y + 11;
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
