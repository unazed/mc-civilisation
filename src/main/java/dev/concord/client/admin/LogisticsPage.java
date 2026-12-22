package dev.concord.client.admin;

import dev.concord.client.ClientState;
import dev.concord.client.ui.Graph;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Split;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.BuildingView;
import dev.concord.network.AdminSnapshotPayload.LinkView;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.LinkPayload;
import dev.concord.sim.logistics.Layout;
import dev.concord.sim.logistics.Routes;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/**
 * A settlement's structures and the links between them, as a network: who carries what where
 * (with the path's length) and who draws on which store. The selected structure's links are
 * listed beside it, and it's outlined in the world. With Logistics researched, pulling a line from
 * one structure onto another links them, the way it's pulled: from a farm onto a stockpile the
 * farm carries its harvest there (a small panel asks which goods), from a stockpile onto a farm,
 * a workshop or the Town Hall that structure takes from it (the panel asks which of its imports:
 * a workshop's, a farm's seeds).
 */
public final class LogisticsPage implements Page {
    /** Blocks to a grid cell: about a chunk, so neighbours usually land in neighbouring cells. */
    private static final int CELL = 16;
    private static final int PANEL = 150, LEGEND = 14;
    private static final String FARM = "block.concord.farm", HOUSE = "block.concord.house", HALL = "block.concord.town_hall",
            STOCKPILE = "block.concord.stockpile", MINE = "block.concord.mine",
            WORKSHOP = "block.concord.workshop", LODGE = "block.concord.forester_lodge", CLAMP = "block.concord.clamp_stake",
            KILN = "block.concord.kiln_crown", BEEHIVE = "block.concord.beehive_oven", PEN = "block.concord.pen", FURNACE = "block.concord.shaft_furnace";

    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final Graph graph;
    private final Split split;
    private final Links links = new Links();
    private final Map<String, BuildingView> byId = new LinkedHashMap<>();
    /** Which room (an index into the snapshot's rooms) a structure sharing one is in. */
    private final Map<String, Integer> roomOf = new HashMap<>();
    private String shape = "";
    private UiContext ui;
    private boolean editable;
    private List<AdminSnapshotPayload.Exports> exports = List.of();

    /** A link between a worked structure and a stockpile waiting for its goods to be picked: carried there ("deliver") or drawn from it ("draw"). */
    private record Pending(BuildingView farm, BuildingView store, String action, List<String> goods, Set<String> picked) {
    }

    private record Hit(Rect at, Runnable run) {
    }

    /** What each structure could also make: folded till asked for. Where the picked one's fold is drawn, or null. */
    private final dev.concord.client.ui.Folds folds = dev.concord.client.ui.Folds.closed();
    private Rect alsoAt;
    private BlockPos alsoOf;
    private Pending pending;
    private final List<Hit> hits = new ArrayList<>();

    public LogisticsPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        this.split = new Split("admin:logistics", Split.Keep.RIGHT, PANEL, 120, 110, 10);
        this.graph = new Graph("admin:logistics:" + id).width(104).spacing(84).picksLines().choices("admin:logistics", "goods", List.of(
                new Graph.Choice("goods", Component.translatable("concord.screen.logistics.show.goods")),
                new Graph.Choice("distance", Component.translatable("concord.screen.logistics.show.distance")),
                new Graph.Choice("sent", Component.translatable("concord.screen.logistics.show.sent")))).onSelect(node -> {
            BuildingView b = node == null ? null : byId.get(node);
            if (b != null) ClientState.highlight(List.of(b.pos()), false);
        }).links(this::canLink, this::link);
    }

    /**
     * A link joins a stockpile and a worked structure or the Town Hall, pulled from either end; or,
     * pulled from one structure onto another, carries what the first makes that the second imports.
     */
    private boolean canLink(String a, String b) {
        BuildingView x = byId.get(a), y = byId.get(b);
        if (x == null || y == null) return false;
        if (!x.block().equals(STOCKPILE) && !y.block().equals(STOCKPILE)) return !offered(x, y).isEmpty();
        if (x.block().equals(STOCKPILE) == y.block().equals(STOCKPILE)) return false;
        BuildingView other = x.block().equals(STOCKPILE) ? y : x;
        return worked(other) || other.block().equals(HALL);
    }

    /** The goods one structure could carry straight to another (none: no such link). */
    private List<String> offered(BuildingView from, BuildingView to) {
        for (AdminSnapshotPayload.Exports e : exports) {
            if (!e.structure().equals(from.pos())) continue;
            for (AdminSnapshotPayload.Offer o : e.offers()) if (o.to().equals(to.pos())) return o.goods();
        }
        return List.of();
    }

    /** A structure whose workers carry: a farm, a mine, a workshop. */
    private static boolean worked(BuildingView b) {
        return b.block().equals(FARM) || b.block().equals(MINE) || b.block().equals(WORKSHOP) || b.block().equals(LODGE)
                || b.block().equals(CLAMP) || b.block().equals(KILN) || b.block().equals(BEEHIVE) || b.block().equals(PEN) || b.block().equals(FURNACE);
    }

    /**
     * A link was pulled from a onto b. From a farm onto a stockpile: the farm carries its harvest
     * there, once the goods are picked. Onto a farm or the Town Hall, or from the Hall: that
     * structure takes from the stockpile. A structure that takes nothing in (a mine) carries,
     * whichever end the line was pulled from.
     */
    private void link(String a, String b) {
        BuildingView x = byId.get(a), y = byId.get(b);
        if (ui == null || !canLink(a, b)) return;
        if (!x.block().equals(STOCKPILE) && !y.block().equals(STOCKPILE)) {
            // Structure onto structure: the first carries there what the second imports.
            List<String> goods = offered(x, y);
            if (goods.size() <= 1) send(x, y, "deliver", goods);
            else pending = new Pending(x, y, "deliver", goods, new HashSet<>(goods));
            return;
        }
        BuildingView store = x.block().equals(STOCKPILE) ? x : y, other = store == x ? y : x;
        AdminSnapshotPayload.Exports mine = null;
        for (AdminSnapshotPayload.Exports e : exports) if (e.structure().equals(other.pos())) mine = e;
        // A worked structure that imports nothing (a mine) only ever carries: either way of pulling links it so.
        boolean takesNothing = worked(other) && mine != null && mine.imports().isEmpty();
        boolean draw = (other != x || !worked(other)) && !takesNothing;
        String action = draw ? "draw" : "deliver";
        List<String> goods = mine == null ? List.of() : draw ? mine.imports() : mine.goods();
        if (draw ? goods.size() <= 1 : goods.isEmpty()) send(other, store, action, List.of()); // nothing to choose between
        else pending = new Pending(other, store, action, goods, new HashSet<>(goods));
    }

    private static void send(BuildingView structure, BuildingView store, String action, List<String> goods) {
        net.neoforged.neoforge.network.PacketDistributor.sendToServer(new LinkPayload(structure.pos(), store.pos(), action, goods));
    }

    private static Component goodName(String id) {
        if (id.equals(dev.concord.settlement.Logistics.FUEL)) return Component.translatable("concord.screen.logistics.fuel");
        if (id.equals(dev.concord.settlement.Logistics.FOOD)) return Component.translatable("concord.screen.logistics.food");
        if (id.equals(dev.concord.settlement.Logistics.TOOLS)) return Component.translatable("concord.screen.logistics.tools");
        return dev.concord.client.ClientState.goodName(id);
    }

    /** The new link's panel, over the middle of the network: its ends, a tick for each good, Link and Cancel. */
    private void pendingPanel(GuiGraphics g, UiContext ui, Rect area) {
        hits.clear();
        if (pending == null) return;
        Pending p = pending;
        var font = ui.font();
        boolean draw = p.action().equals("draw");
        Component title = Component.translatable("concord.screen.logistics.link.title", title(draw ? p.store() : p.farm()),
                title(draw ? p.farm() : p.store()));
        Component ok = Component.translatable("concord.screen.logistics.link.ok"), cancel = Component.translatable("gui.cancel");
        int w = Math.max(font.width(title), font.width(ok) + 16 + font.width(cancel));
        for (String good : p.goods()) w = Math.max(w, 12 + dev.concord.client.ui.Icon.STEP + font.width(goodName(good)));
        w += 16;
        int h = 8 + ROW + 4 + p.goods().size() * ROW + 6 + ROW + 4;
        Rect r = new Rect(area.x() + (area.w() - w) / 2, area.y() + Math.max(0, (area.h() - h) / 2), w, h);
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        g.fill(r.x(), r.y(), r.right(), r.bottom(), 0xF0181818);
        g.renderOutline(r.x(), r.y(), r.w(), r.h(), 0xFF707070);
        int x = r.x() + 8, y = r.y() + 8;
        g.drawString(font, title, x, y, GOLD);
        y += ROW + 4;
        for (String good : p.goods()) {
            boolean on = p.picked().contains(good);
            Rect row = new Rect(x, y - 1, r.w() - 16, ROW - 1);
            boolean hover = row.contains(ui.mouseX(), ui.mouseY());
            g.renderOutline(x, y, 8, 8, hover ? WHITE : GREY);
            if (on) g.fill(x + 2, y + 2, x + 6, y + 6, GOLD);
            g.drawString(font, goodName(good), x + 12 + dev.concord.client.ui.Icon.line(g, dev.concord.client.ClientState.goodIcon(good), x + 12, y), y, on ? WHITE : GREY);
            hits.add(new Hit(row, () -> {
                if (!p.picked().remove(good)) p.picked().add(good);
            }));
            y += ROW;
        }
        y += 6;
        boolean any = !p.picked().isEmpty();
        y = button(g, ui, ok, x, y, any, () -> {
            // Every good ticked is just a link: the list is left out, so goods the farm grows later go there too.
            send(p.farm(), p.store(), p.action(), p.picked().size() == p.goods().size() ? List.of() : List.copyOf(p.picked()));
            pending = null;
        });
        button(g, ui, cancel, x + font.width(ok) + 16, y, true, () -> pending = null);
        g.pose().popPose();
        hits.add(new Hit(r, () -> {
        })); // a click on the panel itself does nothing; one outside it cancels
    }

    private int button(GuiGraphics g, UiContext ui, Component text, int x, int y, boolean on, Runnable run) {
        Rect at = new Rect(x, y - 1, ui.font().width(text), 10);
        boolean hover = on && at.contains(ui.mouseX(), ui.mouseY());
        g.drawString(ui.font(), hover ? text.copy().withStyle(net.minecraft.ChatFormatting.UNDERLINE) : text, x, y, on ? LINK : DIM);
        if (on) hits.add(new Hit(at, run));
        return y;
    }

    /** The links between two structures: drawn from the first one seen, both ways if any goes back, solid if any is carried. */
    private static final class Pair {
        final String from, to;
        boolean both, carried;
        double blocks = Double.NaN;
        /** What goes along it, and how many have been carried along it today. */
        final Set<String> goods = new java.util.LinkedHashSet<>();
        long sent;

        Pair(String from, String to) {
            this.from = from;
            this.to = to;
        }
    }

    private static String key(BlockPos pos) {
        return Long.toString(pos.asLong());
    }

    private static String kind(BuildingView b) {
        return Component.translatable(b.block()).getString();
    }

    private static String title(BuildingView b) {
        return b.name().isEmpty() ? kind(b) : b.name();
    }

    /** Whether two structures share a room: their goods change hands there without a walk. */
    private boolean inRoom(String a, String b) {
        Integer ra = roomOf.get(a);
        return ra != null && ra.equals(roomOf.get(b));
    }

    private static String metres(double blocks) {
        return Component.translatable("concord.screen.logistics.metres", Math.round(blocks)).getString();
    }

    /** The goods going along a link now: carried, what its maker gives as it's set or has sent today; drawn, what the stockpile has. */
    private static List<String> going(SettlementView s, LinkView l) {
        Set<String> now = new HashSet<>();
        if (l.carried()) for (AdminSnapshotPayload.Node n : s.structures().nodes()) {
            if (n.structure().equals(l.from())) for (AdminSnapshotPayload.Made m : n.exports()) if (m.now()) now.add(m.good());
        }
        List<String> out = new ArrayList<>();
        for (AdminSnapshotPayload.LinkLine line : l.lines()) {
            if (!line.kind().equals("PART") && (line.count() > 0 || now.contains(line.good()))) out.add(line.good());
        }
        return out;
    }

    private static long sent(LinkView l) {
        return l.carried() ? l.lines().stream().mapToLong(AdminSnapshotPayload.LinkLine::count).sum() : 0;
    }

    /** Lays the network out again when its structures or links have changed, and only then. */
    private void build(SettlementView s) {
        boolean distance = graph.shows("distance"), goods = graph.shows("goods"), sent = graph.shows("sent");
        StringBuilder sb = new StringBuilder().append(distance).append(goods).append(sent);
        for (BuildingView b : s.buildings()) sb.append(b.block()).append(b.pos().asLong()).append(b.name()).append(';');
        for (LinkView l : s.links()) sb.append(l.from().asLong()).append('>').append(l.to().asLong()).append(l.carried()).append(Math.round(l.blocks()))
                .append(goods ? going(s, l) : "").append(sent ? sent(l) : "").append(';');
        for (AdminSnapshotPayload.Room room : s.structures().rooms()) sb.append(room.members()).append(';');
        if (sb.toString().equals(shape)) return;
        shape = sb.toString();
        byId.clear();
        roomOf.clear();
        List<Layout.Site> sites = new ArrayList<>();
        for (BuildingView b : s.buildings()) {
            if (b.block().equals(HOUSE)) continue;
            byId.put(key(b.pos()), b);
            sites.add(new Layout.Site(key(b.pos()), b.pos().getX(), b.pos().getZ()));
        }
        List<List<String>> groups = new ArrayList<>();
        for (AdminSnapshotPayload.Room room : s.structures().rooms()) {
            List<String> ids = new ArrayList<>();
            for (BlockPos p : room.members()) {
                if (!byId.containsKey(key(p))) continue;
                ids.add(key(p));
                roomOf.put(key(p), groups.size());
            }
            groups.add(ids);
        }
        Map<String, Layout.Cell> cells = Layout.place(sites, groups, CELL);
        // One line for each pair of structures, whichever way and however their goods go.
        Map<String, Pair> pairs = new LinkedHashMap<>();
        Set<String> supplied = new HashSet<>();
        for (LinkView l : s.links()) {
            String from = key(l.from()), to = key(l.to());
            if (!byId.containsKey(from) || !byId.containsKey(to)) continue;
            supplied.add(to);
            Pair p = pairs.computeIfAbsent(from.compareTo(to) < 0 ? from + "|" + to : to + "|" + from, k -> new Pair(from, to));
            if (!from.equals(p.from)) p.both = true;
            p.goods.addAll(going(s, l));
            p.sent += sent(l);
            if (l.carried()) {
                p.carried = true;
                if (Double.isNaN(p.blocks)) p.blocks = l.blocks();
            }
        }
        List<Routes.Link> lines = new ArrayList<>();
        for (Pair p : pairs.values()) lines.add(new Routes.Link(p.from, p.to));
        List<Routes.Route> routes = Routes.route(cells, lines);
        List<Graph.Edge> edges = new ArrayList<>();
        int i = 0;
        for (Pair p : pairs.values()) {
            String length = !distance ? null : inRoom(p.from, p.to) ? Component.translatable("concord.screen.logistics.in_room").getString()
                    : Double.isNaN(p.blocks) ? null : metres(p.blocks);
            String label = sent && p.sent > 0 ? String.valueOf(p.sent) : length;
            edges.add(new Graph.Edge(p.from, p.to, !p.carried, p.both, label, routes.get(i++))
                    .carrying(goods ? p.goods.stream().map(dev.concord.client.ClientState::goodIcon).toList() : List.of()));
        }
        String missing = Component.translatable("concord.screen.logistics.missing").getString();
        List<Graph.Node> nodes = new ArrayList<>();
        for (Map.Entry<String, BuildingView> e : byId.entrySet()) {
            BuildingView b = e.getValue();
            Layout.Cell c = cells.get(e.getKey());
            boolean imports = b.block().equals(HALL);
            for (AdminSnapshotPayload.Exports x : s.structures().exports()) {
                if (x.structure().equals(b.pos())) imports = !x.imports().isEmpty(); // a mine imports nothing
            }
            nodes.add(new Graph.Node(e.getKey(), c.col(), c.row(), title(b), b.name().isEmpty() ? b.pos().getX() + " " + b.pos().getZ() : kind(b),
                    worked(b), imports && !supplied.contains(e.getKey()) ? missing : null, false, null, null, dev.concord.client.ClientState.blockIcon(b.block())));
        }
        graph.set(nodes, edges);
        graph.groups(groups);
    }

    private Rect body(Rect a) {
        return a.below(ROW + 6, 0);
    }

    private Rect graphRect(Rect a) {
        Rect left = split.left(body(a));
        return left.top(left.h() - LEGEND);
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        SettlementView s = settlement(data, id).orElse(null);
        if (s == null) return;
        this.ui = ui;
        editable = s.structures().editable();
        exports = s.structures().exports();
        graph.linking(editable && pending == null);
        links.clear();
        g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD);
        build(s);
        Rect body = body(a), area = graphRect(a);
        graph.render(g, ui, area);
        legend(g, ui, area.x(), area.bottom() + 4);
        split.render(g, body, ui.mouseX(), ui.mouseY());
        panel(g, ui, split.right(body), s);
        pendingPanel(g, ui, area);
    }

    private static void legend(GuiGraphics g, UiContext ui, int x, int y) {
        g.fill(x, y + 1, x + 8, y + 7, 0xFF3A3A3A);
        g.renderOutline(x, y + 1, 8, 6, GREY);
        x = word(g, ui, "worked", x + 11, y);
        g.renderOutline(x, y + 1, 8, 6, DIM);
        x = word(g, ui, "passive", x + 11, y);
        g.fill(x, y + 4, x + 10, y + 5, GREY);
        x = word(g, ui, "carried", x + 13, y);
        for (int i = 0; i < 10; i += 4) g.fill(x + i, y + 4, x + i + 2, y + 5, GREY);
        word(g, ui, "drawn", x + 13, y);
    }

    private static int word(GuiGraphics g, UiContext ui, String key, int x, int y) {
        Component c = Component.translatable("concord.screen.logistics.legend." + key);
        g.drawString(ui.font(), c, x, y, GREY);
        return x + ui.font().width(c) + 10;
    }

    /** The selected structure: what it is, then where its goods come from and go to. */
    private void panel(GuiGraphics g, UiContext ui, Rect r, SettlementView s) {
        BuildingView b = graph.selected() == null ? null : byId.get(graph.selected());
        alsoAt = null;
        if (b == null && graph.line() != null) {
            int ly = r.y();
            Set<String> ends = Set.of(graph.line().from(), graph.line().to());
            for (LinkView l : s.links()) {
                if (ends.equals(Set.of(key(l.from()), key(l.to())))) ly = link(g, ui, r, ly, s, l) + 8;
            }
            return;
        }
        if (b == null) {
            Page.wrapped(g, ui.font(), Component.translatable("concord.screen.logistics.pick"), r.x(), r.y() + 2, r.w(), GREY);
            return;
        }
        int y = r.y();
        Page.text(g, ui.font(), title(b), r.x(), y, r.w(), GOLD);
        y += ROW;
        if (!b.name().isEmpty()) {
            Page.text(g, ui.font(), kind(b), r.x(), y, r.w(), GREY);
            y += ROW;
        }
        AdminSnapshotPayload.Node node = null;
        for (AdminSnapshotPayload.Node n : s.structures().nodes()) if (n.structure().equals(b.pos())) node = n;
        if (node != null) {
            y = imports(g, ui, r, y + 4, node);
            y = exports(g, ui, r, y + 4, node);
        }
        y = ends(g, ui, r, y + 4, s, b, true);
        ends(g, ui, r, y + 4, s, b, false);
    }

    /** A structure's icon and name, which picks it. */
    private void end(GuiGraphics g, UiContext ui, String id, int x, int y, int w) {
        BuildingView b = byId.get(id);
        int in = dev.concord.client.ui.Icon.line(g, dev.concord.client.ClientState.blockIcon(b.block()), x, y);
        links.act(g, ui, Component.literal(Page.fit(ui.font(), title(b), w - in, List.of())), x + in, y, GOLD, () -> graph.select(id));
    }

    /** One link of the picked line: its ends, its length and ×, then what goes along it. */
    private int link(GuiGraphics g, UiContext ui, Rect r, int y, SettlementView s, LinkView l) {
        String from = key(l.from()), to = key(l.to());
        if (!byId.containsKey(from) || !byId.containsKey(to)) return y;
        int icon = dev.concord.client.ui.Icon.STEP, arrow = ui.font().width("→ ");
        int first = icon + ui.font().width(title(byId.get(from))) + 5;
        // Side by side if they fit, else one under the other.
        boolean one = first + arrow + icon + ui.font().width(title(byId.get(to))) <= r.w();
        end(g, ui, from, r.x(), y, r.w());
        if (!one) y += ROW;
        int x = one ? r.x() + first : r.x();
        g.drawString(ui.font(), "→", x, y, GREY);
        end(g, ui, to, x + arrow, y, r.right() - x - arrow);
        y += ROW;
        boolean here = inRoom(from, to);
        if (!here && l.carried() && !Double.isNaN(l.blocks())) {
            links.act(g, ui, Component.literal(metres(l.blocks())), r.x(), y, LINK, () -> ClientState.showWalk(java.util.Optional.empty(), l.from(), l.to()));
        } else {
            g.drawString(ui.font(), Component.translatable("concord.screen.logistics." + (here ? "in_room" : l.carried() ? "carried" : "drawn")), r.x(), y, GREY);
        }
        if (editable) {
            BuildingView structure = byId.get(l.carried() ? from : to), store = byId.get(l.carried() ? to : from);
            links.act(g, ui, Component.literal("×"), r.right() - ui.font().width("×"), y, LINK, () -> send(structure, store, l.carried() ? "undeliver" : "undraw", List.of()));
        }
        y += ROW + 4;
        if (l.lines().isEmpty()) return y;
        int mid = r.right() - 34;
        if (l.carried()) {
            Component rule = Component.translatable("concord.screen.logistics.rule");
            g.drawString(ui.font(), rule, mid - ui.font().width(rule), y, GREY);
        }
        y = heading(g, ui, r, y, "concord.screen.logistics.show.goods", l.carried() ? "concord.screen.logistics.today" : "concord.screen.logistics.in_stock");
        List<String> now = going(s, l);
        List<AdminSnapshotPayload.LinkLine> rest = new ArrayList<>();
        for (AdminSnapshotPayload.LinkLine line : l.lines()) {
            if (l.carried() && !now.contains(line.good())) rest.add(line);
            else y = line(g, ui, r, y, l, line, mid, l.carried() || line.count() > 0 ? WHITE : AMBER);
        }
        if (rest.isEmpty()) return y;
        String fold = "line>" + from + ">" + to;
        links.act(g, ui, Component.literal(folds.label(fold, Component.translatable("concord.screen.logistics.also", rest.size()).getString())), r.x(), y, GREY, () -> folds.toggle(fold));
        y += ROW;
        if (folds.isOpen(fold)) for (AdminSnapshotPayload.LinkLine line : rest) y = line(g, ui, r, y, l, line, mid, DIM);
        return y;
    }

    /** One good along a link: its name, its rule if it's carried, and how many. */
    private static int line(GuiGraphics g, UiContext ui, Rect r, int y, LinkView l, AdminSnapshotPayload.LinkLine line, int mid, int colour) {
        String count = String.valueOf(line.count()), rule = l.carried() ? rule(line) : "";
        int x = r.x() + (line.kind().equals("PART") ? 8 : 0), end = l.carried() ? mid - ui.font().width(rule) : r.right() - ui.font().width(count);
        int in = dev.concord.client.ui.Icon.line(g, dev.concord.client.ClientState.goodIcon(line.good()), x, y);
        Page.text(g, ui.font(), goodName(line.good()), x + in, y, end - 4 - x - in, colour);
        g.drawString(ui.font(), rule, end, y, GREY);
        g.drawString(ui.font(), count, r.right() - ui.font().width(count), y, colour);
        return y + ROW;
    }

    /** A section's heading: a label on the left, a column name on the right, a rule under them. */
    private static int heading(GuiGraphics g, UiContext ui, Rect r, int y, String label, String column) {
        g.drawString(ui.font(), Component.translatable(label), r.x(), y, GREY);
        Component c = Component.translatable(column);
        g.drawString(ui.font(), c, r.right() - ui.font().width(c), y, GREY);
        g.fill(r.x(), y + ROW - 2, r.right(), y + ROW - 1, 0xFF3A3A3A);
        return y + ROW + 2;
    }

    /** One row: a good's name, and a figure on the right. */
    private static void row(GuiGraphics g, UiContext ui, Rect r, int y, String good, String figure, int colour) {
        int fw = ui.font().width(figure);
        int in = dev.concord.client.ui.Icon.line(g, dev.concord.client.ClientState.goodIcon(good), r.x(), y);
        g.enableScissor(r.x(), y - 1, r.x() + Math.max(0, r.w() - fw - 6), y + 9);
        g.drawString(ui.font(), goodName(good), r.x() + in, y, colour);
        g.disableScissor();
        g.drawString(ui.font(), figure, r.right() - fw, y, colour);
    }

    /** What the structure wants of each import; amber where nothing linked has any. Hover for what could supply it. */
    private int imports(GuiGraphics g, UiContext ui, Rect r, int y, AdminSnapshotPayload.Node node) {
        if (node.imports().isEmpty()) return y;
        y = heading(g, ui, r, y, "concord.screen.logistics.imports", "concord.screen.logistics.wants");
        for (AdminSnapshotPayload.Want w : node.imports()) {
            String figure = switch (w.unit()) {
                case "servings" -> Component.translatable("concord.screen.logistics.unit.servings", fmt(w.amount())).getString();
                default -> fmt(w.amount());
            };
            boolean short_ = w.amount() > 0 && w.from().isEmpty();
            row(g, ui, r, y, w.good(), figure, short_ ? AMBER : WHITE);
            List<Component> tip = new ArrayList<>();
            if (w.from().isEmpty()) {
                tip.add(Component.translatable("concord.screen.logistics.tip.nobody"));
            } else {
                tip.add(Component.translatable("concord.screen.logistics.tip.from"));
                for (BlockPos p : w.from()) {
                    BuildingView o = byId.get(key(p));
                    if (o != null) tip.add(Component.literal("  " + title(o)));
                }
            }
            ui.tooltipIf(new Rect(r.x(), y - 1, r.w(), 10), tip);
            y += ROW;
        }
        return y;
    }

    /** What the structure gives as it's set now, or has sent today, and how much of it today; the rest it can make is folded away. */
    private int exports(GuiGraphics g, UiContext ui, Rect r, int y, AdminSnapshotPayload.Node node) {
        if (node.exports().isEmpty()) return y;
        y = heading(g, ui, r, y, "concord.screen.logistics.exports", "concord.screen.logistics.today");
        List<AdminSnapshotPayload.Made> rest = new ArrayList<>();
        for (AdminSnapshotPayload.Made m : node.exports()) {
            if (!m.now() && m.today() == 0) {
                rest.add(m);
                continue;
            }
            row(g, ui, r, y, m.good(), String.valueOf(m.today()), WHITE);
            y += ROW;
        }
        if (rest.isEmpty()) return y;
        String text = folds.label(node.structure(), Component.translatable("concord.screen.logistics.also", rest.size()).getString());
        alsoAt = new Rect(r.x(), y - 1, ui.font().width(text), 10);
        alsoOf = node.structure();
        g.drawString(ui.font(), text, r.x(), y, alsoAt.contains(ui.mouseX(), ui.mouseY()) ? WHITE : GREY);
        y += ROW;
        if (folds.isOpen(node.structure())) for (AdminSnapshotPayload.Made m : rest) {
            int in = 8 + dev.concord.client.ui.Icon.line(g, dev.concord.client.ClientState.goodIcon(m.good()), r.x() + 8, y);
            Page.text(g, ui.font(), goodName(m.good()), r.x() + in, y, r.w() - in, DIM);
            y += ROW;
        }
        return y;
    }

    /** The links into (or out of) a structure: the other end's name, which selects it, and a carried link's length. */
    private int ends(GuiGraphics g, UiContext ui, Rect r, int y, SettlementView s, BuildingView b, boolean in) {
        List<LinkView> list = new ArrayList<>();
        for (LinkView l : s.links()) {
            BlockPos here = in ? l.to() : l.from(), there = in ? l.from() : l.to();
            if (here.equals(b.pos()) && byId.containsKey(key(there))) list.add(l);
        }
        if (list.isEmpty()) return y;
        g.drawString(ui.font(), Component.translatable(in ? "concord.screen.logistics.from" : "concord.screen.logistics.to"), r.x(), y, GREY);
        g.fill(r.x(), y + ROW - 2, r.right(), y + ROW - 1, 0xFF3A3A3A);
        y += ROW + 2;
        List<String> names = new ArrayList<>();
        for (LinkView l : list) names.add(title(byId.get(key(in ? l.from() : l.to()))));
        for (LinkView l : list) {
            String other = key(in ? l.from() : l.to());
            boolean here = inRoom(key(l.from()), key(l.to()));
            String length = here ? Component.translatable("concord.screen.logistics.in_room").getString()
                    : !l.carried() ? Component.translatable("concord.screen.logistics.drawn").getString()
                    : Double.isNaN(l.blocks()) ? "" : metres(l.blocks());
            int lw = ui.font().width(length), cut = editable ? ui.font().width("×") + 6 : 0;
            var icon = dev.concord.client.ClientState.blockIcon(byId.get(other).block());
            String name = Page.fit(ui.font(), title(byId.get(other)), Math.max(0, r.w() - lw - cut - 6 - dev.concord.client.ui.Icon.room(icon)), names);
            links.act(g, ui, Component.literal(name), r.x() + dev.concord.client.ui.Icon.line(g, icon, r.x(), y), y, LINK, () -> graph.select(other));
            if (!here && l.carried() && !Double.isNaN(l.blocks())) {
                links.act(g, ui, Component.literal(length), r.right() - lw - cut, y, LINK,
                        () -> ClientState.showWalk(java.util.Optional.empty(), l.from(), l.to()));
            } else {
                g.drawString(ui.font(), length, r.right() - lw - cut, y, GREY);
            }
            ui.tooltipIf(new Rect(r.x(), y - 1, r.w() - cut, 10), tip(l));
            if (editable) {
                // A carried link is the farm's to drop; a drawn one belongs to whoever takes from the stockpile.
                BuildingView structure = byId.get(key(l.carried() ? l.from() : l.to())), store = byId.get(key(l.carried() ? l.to() : l.from()));
                links.act(g, ui, Component.literal("×"), r.right() - ui.font().width("×"), y, LINK,
                        () -> send(structure, store, l.carried() ? "undeliver" : "undraw", List.of()));
            }
            y += ROW;
        }
        return y;
    }

    /** What goes along a link: each good's rule and what's gone today, or what the stockpile holds of each import. */
    private static List<Component> tip(LinkView l) {
        List<Component> out = new ArrayList<>();
        for (AdminSnapshotPayload.LinkLine line : l.lines()) {
            Component good = goodName(line.good());
            out.add(switch (line.kind()) {
                case "HELD" -> line.count() > 0 ? Component.translatable("concord.screen.logistics.tip.held", good, line.count())
                        : Component.translatable("concord.screen.logistics.tip.none", good);
                case "PART" -> Component.translatable("concord.screen.logistics.tip.part", good, line.count());
                default -> Component.translatable("concord.screen.logistics.tip.sent", good, rule(line), line.count());
            });
        }
        if (out.isEmpty() && l.carried()) out.add(Component.translatable("concord.screen.logistics.tip.nothing"));
        return out;
    }

    /** A rule as the Distribution list writes it: max, rest, 16 a day, 50%. */
    private static String rule(AdminSnapshotPayload.LinkLine line) {
        return switch (line.kind()) {
            case "AMOUNT" -> Component.translatable("concord.screen.farm.share.a_day", (long) line.value()).getString();
            case "SHARE" -> Math.round(line.value() * 100) + "%";
            case "REST" -> Component.translatable("concord.screen.farm.share.rest").getString();
            default -> Component.translatable("concord.screen.farm.share.max").getString();
        };
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        this.ui = ui;
        if (pending != null) {
            for (Hit h : hits) {
                if (!h.at().contains(x, y)) continue;
                h.run().run();
                return true;
            }
            pending = null;
            return true;
        }
        if (links.click(ui, x, y)) return true;
        if (button != 0) return false;
        if (alsoAt != null && alsoAt.contains(x, y)) {
            folds.toggle(alsoOf);
            return true;
        }
        if (split.press(body(a), x, y)) {
            if (!split.dragging()) ui.rebuild();
            return true;
        }
        return graph.press(graphRect(a), x, y);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return split.drag(body(a), x) || graph.drag(graphRect(a), x, y);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        if (split.release()) {
            ui.rebuild();
            return true;
        }
        return graph.release(graphRect(a));
    }
}
