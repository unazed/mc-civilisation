package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.network.WorkshopViewPayload.Good;
import dev.concord.sim.process.Box;
import dev.concord.sim.process.Exports;
import dev.concord.sim.process.Flow;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Where each thing a workshop's machines and containers take comes from, and where each they make goes
 * (the owner's ask, 2026-12-22: a setting on the machine, not a line to be dragged): the rows of the flow
 * page's side panel ({@link Good}), and what picking in one does. A place is "in" (the stockpiles),
 * "out" (exported), a machine group's id or a container's ({@link Box}). They're the same lines the graph draws.
 */
public final class WorkshopLines {
    private WorkshopLines() {
    }

    private static boolean takes(Flow.Group g, String item) {
        return g.recipe() != null && g.recipe().takes(item) > 0;
    }

    private static boolean makes(Flow.Group g, String item) {
        return g.recipe() != null && g.recipe().outputs().stream().anyMatch(o -> o.item().equals(item));
    }

    private static List<String> takers(Flow.Result flow, String item) {
        return flow.groups().stream().filter(g -> takes(g, item)).map(Flow.Group::id).toList();
    }

    private static List<String> makers(Flow.Result flow, String item) {
        return flow.groups().stream().filter(g -> makes(g, item)).map(Flow.Group::id).toList();
    }

    private static List<String> stores(ServerLevel level, ConcordData data, BlockPos controller) {
        return WorkshopStores.of(level, data, controller).stream().map(WorkshopStores::id).toList();
    }

    // ---- the rows ----

    /** What a group's machines take, and from where. tanks: the fresh water in the workshop's tanks (L). */
    static List<Good> takes(ServerLevel level, ConcordData data, BlockPos controller, Flow.Result flow, Flow.Group g, double tanks) {
        List<Good> out = new ArrayList<>();
        if (g.recipe() == null) return out;
        List<BlockPos> stores = WorkshopStores.of(level, data, controller);
        for (String item : new LinkedHashSet<>(g.recipe().inputs().stream().map(s -> s.item()).toList())) {
            Set<String> from = new LinkedHashSet<>();
            int state = Good.FINE;
            for (Flow.Edge e : flow.edges()) {
                if (!e.to().equals(g.id()) || !e.item().equals(item)) continue;
                from.add(e.from().startsWith("in:") ? Good.IMPORTS : e.from());
                if (e.state() == Flow.State.MISSING) state = Good.NONE;
                else if (e.state() == Flow.State.STARVED && state == Good.FINE) state = Good.SHORT;
            }
            List<String> open = new ArrayList<>();
            for (BlockPos p : stores) {
                Box b = WorkshopStores.box(level, data, controller, p);
                if (b.feeds(g.id(), item::equals)) from.add(b.id());
                else if (b.out().isEmpty() && (b.asks(item::equals) || Stores.contents(level, p).keySet().stream()
                        .anyMatch(x -> WorkshopStores.is(level, data, controller, x).test(item)))) open.add(b.id());
            }
            if (!from.isEmpty()) open.clear();
            if (from.isEmpty() && open.isEmpty()) state = Good.NOWHERE;
            List<String> options = new ArrayList<>(List.of(Good.IMPORTS));
            makers(flow, item).stream().filter(m -> !m.equals(g.id())).forEach(options::add);
            options.addAll(stores(level, data, controller));
            out.add(new Good(item, List.copyOf(from), open, options, state, List.of()));
        }
        for (var l : g.recipe().fluids()) {
            double held = l.fluid().equals("water") ? tanks : 0;
            out.add(new Good(Good.FLUID + l.fluid(), List.of(), List.of(), List.of(), held > 0 ? Good.FINE : Good.NONE, List.of((float) held)));
        }
        return out;
    }

    /** What a group's machines make, and where to. also: what they'd make of their other allowed materials. kept: a thing's stock, limit and whether that's enough. */
    static List<Good> makes(ServerLevel level, ConcordData data, BlockPos controller, Flow.Result flow, Flow.Group g, Collection<String> also,
                            java.util.function.Function<String, List<Float>> kept) {
        List<Good> out = new ArrayList<>();
        if (g.recipe() == null) return out;
        Set<String> items = new LinkedHashSet<>(g.recipe().outputs().stream().map(s -> s.item()).toList());
        items.addAll(also);
        for (String item : items) {
            Set<String> to = new LinkedHashSet<>();
            if (WorkshopStores.exports(level, data, controller, g.id(), item)) to.add(Good.EXPORT);
            for (Flow.Edge e : flow.edges()) if (e.from().equals(g.id()) && e.item().equals(item) && !e.to().startsWith("out:")) to.add(e.to());
            for (BlockPos p : WorkshopStores.linkedFrom(level, data, controller, g.id(), item)) to.add(WorkshopStores.id(p));
            List<String> options = new ArrayList<>(List.of(Good.EXPORT));
            if (makes(g, item)) {
                takers(flow, item).stream().filter(t -> !t.equals(g.id())).forEach(options::add);
                options.addAll(stores(level, data, controller));
            }
            out.add(new Good(item, List.copyOf(to), List.of(), options, to.isEmpty() ? Good.NOWHERE : Good.FINE, kept.apply(item)));
        }
        return out;
    }

    /** What's linked into a container, and from where (none: it takes anything). */
    static List<Good> takes(Flow.Result flow, Box box) {
        List<Good> out = new ArrayList<>();
        for (String item : new LinkedHashSet<>(box.in().stream().map(Flow.Line::item).toList())) {
            List<String> from = box.in().stream().filter(l -> l.item().equals(item)).map(l -> l.from().startsWith("in:") ? Good.IMPORTS : l.from()).toList();
            List<String> options = new ArrayList<>();
            if (!takers(flow, item).isEmpty()) options.add(Good.IMPORTS);
            options.addAll(makers(flow, item));
            out.add(new Good(item, from, List.of(), options, Good.FINE, List.of()));
        }
        return out;
    }

    /** Where each thing that's in a container, or linked with it, goes. */
    static List<Good> makes(ServerLevel level, ConcordData data, BlockPos controller, Flow.Result flow, BlockPos store) {
        Box box = WorkshopStores.box(level, data, controller, store);
        Set<String> items = new LinkedHashSet<>();
        for (Flow.Line l : box.in()) items.add(l.item());
        for (Flow.Line l : box.out()) items.add(l.item());
        for (String held : new TreeSet<>(Stores.contents(level, store).keySet())) {
            if (items.stream().noneMatch(WorkshopStores.is(level, data, controller, held))) items.add(held);
        }
        List<Good> out = new ArrayList<>();
        for (String item : items) {
            Set<String> to = new LinkedHashSet<>();
            boolean group = Groups.isGroup(item), going = !group && WorkshopStores.exports(level, data, controller, store, item);
            if (going) to.add(Good.EXPORT);
            for (Flow.Line l : box.out()) if (l.item().equals(item)) to.add(l.to());
            // Open, it's any machine's that takes it: a held member by its group's name.
            List<String> takers = flow.groups().stream().filter(g -> g.recipe() != null && g.recipe().inputs().stream()
                    .anyMatch(s -> s.item().equals(item) || WorkshopStores.is(level, data, controller, item).test(s.item()))).map(Flow.Group::id).toList();
            List<String> open = box.out().isEmpty() && to.isEmpty() ? takers : List.of();
            List<String> options = new ArrayList<>();
            if (!group) options.add(Good.EXPORT);
            options.addAll(takers(flow, item));
            out.add(new Good(item, List.copyOf(to), open, options, to.isEmpty() && open.isEmpty() ? Good.NOWHERE : Good.FINE, List.of()));
        }
        return out;
    }

    /**
     * What's wrong with where the made things go: one that nothing takes, stores or exports ("hanging"),
     * and one linked to a container with no room for it ("full").
     */
    static void problems(ServerLevel level, ConcordData data, BlockPos controller, String group, List<Good> makes, List<String> problems) {
        for (Good m : makes) {
            boolean gone = m.places().stream().anyMatch(p -> !Box.isBox(p));
            for (BlockPos p : WorkshopStores.linkedFrom(level, data, controller, group, m.item())) {
                gone |= WorkshopStores.wanted(level, data, controller, p, m.item()) || WorkshopStores.exports(level, data, controller, p, m.item());
                boolean full = Stores.room(level, p, new ItemStack(Planting.item(m.item()))) <= 0;
                if (full && !problems.contains("full:" + m.item())) problems.add("full:" + m.item());
            }
            if (!gone && !problems.contains("hanging:" + m.item())) problems.add("hanging:" + m.item());
        }
    }

    // ---- picking ----

    /** Sends a thing a group makes, or a container holds, to these places and no others (none: it stays where it is). False: it can't go to one of them. */
    public static boolean send(ServerLevel level, BlockPos controller, String from, String item, Set<String> to) {
        ConcordData data = ConcordData.get(level.getServer());
        Flow.Result flow = Workshops.plan(level, controller).flow();
        List<String> stores = stores(level, data, controller), takers = new ArrayList<>(takers(flow, item));
        boolean box = Box.isBox(from);
        if (box ? !stores.contains(from) : flow.groups().stream().noneMatch(g -> g.id().equals(from))) return false;
        takers.remove(from);
        for (String p : to) {
            if (p.equals(Good.EXPORT) ? Groups.isGroup(item) : !takers.contains(p) && (box || !makers(flow, item).contains(from) || !stores.contains(p))) return false;
        }
        for (String t : takers) {
            Flow.Line l = new Flow.Line(from, t, item);
            if (box) Workshops.join(level, controller, l, to.contains(t));
            else if (makers(flow, item).contains(from)) carry(level, data, controller, flow, l, to.contains(t));
        }
        if (!box && makers(flow, item).contains(from)) for (String s : stores) Workshops.join(level, controller, new Flow.Line(from, s, item), to.contains(s));
        Workshops.forget(level, controller); // whether it's exported by itself goes by the lines as they are now
        return Groups.isGroup(item) || Workshops.export(level, controller, from, item, to.contains(Good.EXPORT));
    }

    /** Has a thing brought to a group's machines, or a container, from these places and no others. False: it can't come from one of them. */
    public static boolean bring(ServerLevel level, BlockPos controller, String to, String item, Set<String> from) {
        ConcordData data = ConcordData.get(level.getServer());
        Flow.Result flow = Workshops.plan(level, controller).flow();
        List<String> stores = stores(level, data, controller), makers = new ArrayList<>(makers(flow, item));
        boolean box = Box.isBox(to);
        if (box ? !stores.contains(to) : !takers(flow, item).contains(to)) return false;
        makers.remove(to);
        for (String p : from) {
            if (p.equals(Good.IMPORTS) ? takers(flow, item).isEmpty() : !makers.contains(p) && (box || !stores.contains(p))) return false;
        }
        List<String> places = new ArrayList<>(List.of(Good.IMPORTS));
        places.addAll(makers);
        for (String p : places) {
            Flow.Line l = new Flow.Line(p.equals(Good.IMPORTS) ? "in:" + item : p, to, item);
            if (box) Workshops.join(level, controller, l, from.contains(p));
            else carry(level, data, controller, flow, l, from.contains(p));
        }
        if (!box) for (String s : stores) Workshops.join(level, controller, new Flow.Line(s, to, item), from.contains(s));
        Workshops.forget(level, controller);
        return true;
    }

    /** Draws one of the flow's own lines, or takes it away: the first change turns what it was doing by itself into the chief's lines. */
    private static void carry(ServerLevel level, ConcordData data, BlockPos controller, Flow.Result flow, Flow.Line line, boolean on) {
        String dim = SettlementService.dimensionId(level);
        List<Flow.Line> said = data.flowLines(dim, controller), now = new ArrayList<>();
        if (said != null) now.addAll(said);
        else for (Flow.Edge e : flow.edges()) if (!e.to().startsWith("out:")) now.add(new Flow.Line(e.from(), e.to(), e.item()));
        if (now.contains(line) == on) return;
        if (on) now.add(line);
        else now.remove(line);
        data.setFlowLines(dim, controller, now);
    }
}
