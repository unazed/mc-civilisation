package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Workshops: machine rooms. A workshop's stations are every machine in its working space or lining
 * it, a machine being any block some recipe runs on. Its processes, its graph and its workers come
 * in the next stages; for now it knows its machines.
 */
public final class Workshops {
    private Workshops() {
    }

    /** Whether a block is a machine: some recipe runs on it, or it's a blower. */
    public static boolean isMachine(Block b) {
        if (b instanceof dev.concord.block.BlowerBlock) return true; // a hand machine with no recipe
        String id = BuiltInRegistries.BLOCK.getKey(b).toString();
        for (Recipe r : Processes.all()) if (r.machine().equals(id)) return true;
        return false;
    }

    private record Space(java.util.Set<Long> cells, long at) {
    }

    private static final Map<String, Space> SPACES = new java.util.HashMap<>();

    /** The workshop's working space (its room's space inside its marks), looked at again after five seconds. */
    public static java.util.Set<Long> working(ServerLevel level, BlockPos controller) {
        String key = level.dimension().location() + "@" + controller.asLong();
        long now = level.getGameTime();
        Space sp = SPACES.get(key);
        if (sp != null && now >= sp.at() && now - sp.at() < 100) return sp.cells();
        ConcordData data = ConcordData.get(level.getServer());
        RoomScanner.Result room = RoomCheck.around(level, controller, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        java.util.Set<Long> cells = room.ok()
                ? RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller)) : java.util.Set.of();
        SPACES.put(key, new Space(cells, now));
        return cells;
    }

    /** The tanks a workshop's machines draw water from: in its working space or against it. */
    public static List<BlockPos> tanks(ServerLevel level, BlockPos controller) {
        java.util.Set<BlockPos> found = new java.util.LinkedHashSet<>();
        for (long c : working(level, controller)) {
            BlockPos p = new BlockPos(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            for (BlockPos q : new BlockPos[]{p, p.north(), p.south(), p.east(), p.west(), p.above(), p.below()}) {
                if (level.isLoaded(q) && level.getBlockEntity(q) instanceof dev.concord.block.TankBlockEntity) found.add(q);
            }
        }
        return List.copyOf(found);
    }

    /** Where what belongs to a workshop stands: its working space and what lines it. */
    static java.util.Set<Long> about(ServerLevel level, BlockPos controller) {
        var space = working(level, controller);
        java.util.Set<Long> look = new java.util.HashSet<>(space);
        look.addAll(RoomBoxes.lining(space));
        return look;
    }

    /** The machines of the workshop at pos: in its working space or lining it. */
    public static List<BlockPos> machines(ServerLevel level, BlockPos controller) {
        List<BlockPos> out = new ArrayList<>();
        java.util.Set<Long> look = about(level, controller);
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (long c : look) {
            p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            if (!level.isLoaded(p)) continue;
            if (!isMachine(level.getBlockState(p).getBlock())) continue;
            BlockPos at = p.immutable();
            // A grate of fireboxes is one machine: its lead's. One under a tar still is the still's (its stillman stokes it).
            if (level.getBlockEntity(at) instanceof dev.concord.block.FireboxBlockEntity f) {
                if (TarStills.heats(level, f)) continue;
                at = f.lead().getBlockPos();
            }
            if (!out.contains(at)) out.add(at);
        }
        out.sort(java.util.Comparator.comparingLong(BlockPos::asLong));
        return out;
    }

    /** One chat line: its machines by kind, or that it has none. */
    public static Component summary(ServerLevel level, BlockPos controller) {
        Map<String, Integer> kinds = new TreeMap<>();
        for (BlockPos p : machines(level, controller)) kinds.merge(level.getBlockState(p).getBlock().getName().getString(), 1, Integer::sum);
        if (kinds.isEmpty()) return Component.translatable("concord.workshop.empty");
        MutableComponent out = Component.translatable("concord.workshop.machines");
        boolean first = true;
        for (Map.Entry<String, Integer> e : kinds.entrySet()) {
            out.append(first ? " " : ", ").append(e.getValue() + " × " + e.getKey());
            first = false;
        }
        return out;
    }

    // ---- the flow ----

    /** A machine as the flow sees it: its recipes for the effort it has now, and the power it's given. */
    private static dev.concord.sim.process.Flow.Machine machine(ServerLevel level, BlockPos pos) {
        return machine(level, pos, null, java.util.Set.of());
    }

    /**
     * As above, in a workshop: a firebox burning its first allowed fuel in stock (else its
     * first allowed), and recipes whose input is in a tagged group shown as one recipe on the
     * group, for its first allowed member in stock (else its first allowed): what its workers fetch.
     */
    private static dev.concord.sim.process.Flow.Machine machine(ServerLevel level, BlockPos pos, BlockPos controller, java.util.Set<String> stock) {
        Block b = level.getBlockState(pos).getBlock();
        String type = BuiltInRegistries.BLOCK.getKey(b).toString();
        double power = 0;
        boolean shaft = false;
        if (dev.concord.structure.Machine.at(level, pos) instanceof dev.concord.structure.Machine m) {
            if (!Double.isNaN(m.shaftPower())) {
                shaft = true;
                power = m.shaftPower();
            } else if (!Double.isNaN(m.drive())) {
                power = m.drive(); // an oven's heat (W), a firebox's burning (kg/s)
            }
        }
        List<Recipe> rs = new ArrayList<>();
        for (Recipe r : Processes.all()) {
            if (!r.machine().equals(type)) continue;
            boolean rotation = r.effort().kind() == Recipe.Kind.ROTATION;
            if (rotation == shaft) rs.add(r);
        }
        String fuel = null;
        double burn = 0;
        if (controller != null) {
            ConcordData data = ConcordData.get(level.getServer());
            rs = grouped(level, data, controller, rs, stock);
            if (dev.concord.compat.Kitchen.present() && !rs.isEmpty()) {
                // Another mod's station: its ingredients that could be any of several items, as what's here to use.
                dev.concord.structure.Machine at = dev.concord.structure.Machine.at(level, pos);
                Map<String, Integer> held = at == null ? Map.of() : at.holds();
                Map<String, Long> counts = data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(controller))
                        .map(s -> onHand(level, data, s, controller)).orElse(Map.of());
                rs = dev.concord.compat.Kitchen.fitted(rs, item -> held.getOrDefault(item, 0) + counts.getOrDefault(item, 0L), held);
            }
            if (rs.stream().anyMatch(r -> r.effort().kind() == Recipe.Kind.BURN)) {
                String f = current(level, data, controller, Groups.FUEL, stock, x -> Fuels.spec(Planting.item(x)) != null);
                // With none allowed the import stays (so it can be chosen again), as coal.
                var spec = Fuels.spec(f != null ? Planting.item(f) : net.minecraft.world.item.Items.COAL);
                burn = spec == null ? 1 : spec.mass(); // kg an item
                fuel = FUEL;
            }
        }
        // Fuel is one import whichever fuel is burnt (the owner's ask: it read oddly when it changed
        // from coal to bituminous); its rate is as the fuel it would burn now.
        return new dev.concord.sim.process.Flow.Machine(type, rs, power, fuel == null ? null : FUEL, burn);
    }

    /** Its machines as the flow sees them, each running the recipe the chief picked for it, if it can. */
    private static List<dev.concord.sim.process.Flow.Machine> machines(ServerLevel level, ConcordData data, String dim, BlockPos controller,
                                                                       List<BlockPos> at, java.util.Set<String> stock) {
        Map<Long, String> pins = data.recipes(dim, controller);
        List<dev.concord.sim.process.Flow.Machine> ms = new ArrayList<>();
        for (BlockPos p : at) {
            var m = machine(level, p, controller, stock);
            String pin = pins.get(p.asLong());
            if (pin != null) {
                String id = pinned(m, pin);
                if (id != null) m = m.pin(id);
            } else if (m.recipes().size() > 1) {
                String id = begun(level, p, m);
                if (id != null) m = m.pin(id);
            }
            ms.add(m);
        }
        return ms;
    }

    /**
     * For a machine left to itself that could run several recipes: the one it holds all the inputs
     * of (the first by id), so it goes on with what was brought to it once that's gone from the
     * stockpiles; else one it holds something made by, so that's carried off (what leaves a machine
     * is what its recipe makes). Null: it holds neither, and what's to be had decides.
     */
    private static String begun(ServerLevel level, BlockPos pos, dev.concord.sim.process.Flow.Machine m) {
        dev.concord.structure.Machine at = dev.concord.structure.Machine.at(level, pos);
        if (at == null) return null;
        Map<String, Integer> holds = at.holds();
        if (holds.isEmpty()) return null;
        String best = null, made = null;
        for (Recipe r : m.recipes()) {
            if (r.inputs().isEmpty()) continue;
            boolean all = true, some = false;
            for (Recipe.Stack in : r.inputs()) if (holds.getOrDefault(in.item(), 0) < Math.max(1, Math.round(in.count()))) all = false;
            for (Recipe.Stack out : r.outputs()) if (holds.getOrDefault(out.item(), 0) > 0) some = true;
            if (all && (best == null || best.compareTo(r.id()) > 0)) best = r.id();
            if (some && (made == null || made.compareTo(r.id()) > 0)) made = r.id();
        }
        return best != null ? best : made;
    }

    /**
     * The recipe a pick stands for on a machine now: itself, or a tagged group's recipe (shown as the
     * member it'd take now) if the pick was one of that group's; null if it can't run it now (a quern
     * picked to hand-grind and since put on a shaft).
     */
    private static String pinned(dev.concord.sim.process.Flow.Machine m, String pin) {
        for (Recipe r : m.recipes()) if (r.id().equals(pin)) return pin;
        for (Recipe r : Processes.all()) {
            if (!r.id().equals(pin) || r.inputs().size() != 1) continue;
            String g = Groups.groupOf(r.inputs().get(0).item());
            if (g == null) return null;
            for (Recipe x : m.recipes()) if (x.inputs().size() == 1 && x.inputs().get(0).item().equals(g)) return x.id();
        }
        return null;
    }

    /** A group's member the flow's rates go by: its first allowed one in stock, else its first allowed one (that passes ok). */
    private static String current(ServerLevel level, ConcordData data, BlockPos controller, String group, java.util.Set<String> stock,
                                  java.util.function.Predicate<String> ok) {
        String m = Groups.pick(level, data, controller, group, x -> ok.test(x) && stock.contains(x));
        return m != null ? m : Groups.pick(level, data, controller, group, ok);
    }

    /** A machine's recipes with those on a tagged group's members as one, on the group, for the member it would take now. */
    private static List<Recipe> grouped(ServerLevel level, ConcordData data, BlockPos controller, List<Recipe> rs, java.util.Set<String> stock) {
        List<Recipe> out = new ArrayList<>();
        Map<String, Map<String, Recipe>> byGroup = new java.util.LinkedHashMap<>();
        for (Recipe r : rs) {
            String g = r.inputs().size() == 1 ? Groups.groupOf(r.inputs().get(0).item()) : null;
            if (g == null) out.add(r);
            else byGroup.computeIfAbsent(g, k -> new java.util.HashMap<>()).put(r.inputs().get(0).item(), r);
        }
        byGroup.forEach((g, recipes) -> {
            String m = current(level, data, controller, g, stock, recipes::containsKey);
            // With nothing allowed the import stays (so members can be chosen again), as its first member.
            if (m == null) m = Groups.tagMembers(g).stream().filter(recipes::containsKey).findFirst().orElse(recipes.keySet().iterator().next());
            Recipe r = recipes.get(m);
            out.add(new Recipe(r.id(), r.machine(), List.of(new Recipe.Stack(g, r.inputs().get(0).count())), r.outputs(), r.effort()));
        });
        return out;
    }

    /**
     * Products a workshop could also make: for each machine group working a tagged group, every
     * other allowed member's product (the flow's rates follow one member at a time). Pairs of the
     * flow's group id and the product.
     */
    public static List<Map.Entry<String, String>> alsoMakes(ServerLevel level, ConcordData data, BlockPos controller,
                                                          dev.concord.sim.process.Flow.Result flow) {
        List<Map.Entry<String, String>> out = new ArrayList<>();
        java.util.Set<String> made = new java.util.HashSet<>();
        for (var e : flow.exports()) made.add(e.item());
        for (var g : flow.groups()) {
            if (g.recipe() == null || g.recipe().inputs().size() != 1 || !Groups.TAGGED.contains(g.recipe().inputs().get(0).item())) continue;
            String group = g.recipe().inputs().get(0).item();
            for (String m : Groups.allowed(level, data, controller, group)) {
                for (Recipe r : Processes.all()) {
                    if (!r.machine().equals(g.type()) || r.inputs().size() != 1 || !r.inputs().get(0).item().equals(m)) continue;
                    for (var o : r.outputs()) if (made.add(o.item())) out.add(Map.entry(g.id(), o.item()));
                }
            }
        }
        return out;
    }

    /**
     * What a machine holds from a recipe it's no longer on: something it makes by another of its recipes
     * (hot blooms on a forge since set to copper), or an input its recipe doesn't take. No line carries
     * these, so the board clears them (Tasks).
     */
    static java.util.Set<String> left(ServerLevel level, BlockPos pos, dev.concord.structure.Machine m, dev.concord.sim.process.Flow.Result flow, String group) {
        Recipe on = flow.groups().stream().filter(g -> g.id().equals(group)).findFirst().map(dev.concord.sim.process.Flow.Group::recipe).orElse(null);
        if (on == null) return java.util.Set.of();
        java.util.Set<String> out = new java.util.HashSet<>();
        String type = null;
        for (String item : m.holds().keySet()) {
            String in = Groups.groupOf(item);
            if (on.takes(item) > 0 && !m.stray(item) || in != null && on.takes(in) > 0) continue;
            if (on.outputs().stream().anyMatch(o -> o.item().equals(item))) continue;
            if (type == null) type = BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).toString();
            String t = type;
            if (m.stray(item) || Processes.all().stream().anyMatch(r -> r.machine().equals(t) && r.outputs().stream().anyMatch(o -> o.item().equals(item)))) out.add(item);
        }
        return out;
    }

    /** The flow's name for a heat machine's fuel, whichever of the allowed fuels it is. */
    public static final String FUEL = "concord:fuel";

    /** The member of a grouped import the stockpiles could bring: the first allowed one they have, or null. */
    static String toStock(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String group) {
        return Groups.pick(level, data, controller, group, m -> piled(level, data, s, controller, m) > 0);
    }

    /** Whether a flow has an import's line to a group: only then is the group filled from the stockpiles. */
    static boolean imported(dev.concord.sim.process.Flow.Result flow, String item, String group) {
        return flow.edges().stream().anyMatch(e -> e.from().startsWith("in:") && e.item().equals(item) && e.to().equals(group));
    }

    /** How many of an item a group's machines can have: from the workshop's stores, and the stockpiles if they're a source of it. */
    static long fetchable(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String item, String group, boolean stockpiles) {
        return WorkshopStores.held(level, data, controller, item, group) + (stockpiles ? piled(level, data, s, controller, item) : 0);
    }

    /** What there is for a workshop to go by: the settlement's stock, and what's in the workshop's own stores (which isn't stock). */
    private static Map<String, Long> onHand(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller) {
        Map<String, Long> stock = Economy.stock(level, data, s), own = Stores.contents(level, data, controller);
        if (own.isEmpty()) return stock;
        Map<String, Long> out = new java.util.HashMap<>(stock);
        own.forEach((item, n) -> out.merge(item, n, Long::sum));
        return out;
    }

    /** How many of an item its workers can fetch: from its own stores, and the stockpiles it draws from. */
    public static long stored(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String item) {
        return Stores.contents(level, data, controller).getOrDefault(item, 0L) + piled(level, data, s, controller, item);
    }

    /** How many of an item the stockpiles a workshop draws from hold. */
    static long piled(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller, String item) {
        long n = 0;
        for (Stockpile sp : Logistics.sources(level, data, s, controller, item)) {
            for (var en : sp.view().entries()) if (Planting.id(en.item().getItem()).equals(item)) n += en.count();
        }
        return n;
    }

    /** The workshop's screen data. */
    public static dev.concord.network.WorkshopViewPayload view(ServerLevel level, BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(controller));
        List<BlockPos> at = machines(level, controller);
        java.util.Set<String> stock = new java.util.HashSet<>();
        if (s.isPresent()) onHand(level, data, s.get(), controller).forEach((k, v) -> {
            if (v > 0) stock.add(k);
        });
        markGroups(level, data, controller, stock);
        List<dev.concord.sim.process.Flow.Machine> ms = machines(level, data, dim, controller, at, stock);
        var flow = dev.concord.sim.process.Flow.of(ms, stock, data.plans(dim, controller), data.flowLines(dim, controller));
        Map<String, List<BlockPos>> members = new java.util.HashMap<>();
        for (int i = 0; i < at.size(); i++) members.computeIfAbsent(flow.machineGroups().get(i), k -> new ArrayList<>()).add(at.get(i));
        List<dev.concord.network.WorkshopViewPayload.Node> nodes = new ArrayList<>();
        for (var g : flow.groups()) {
            int hand = 0, shaft = 0, heat = 0;
            double power = 0;
            for (int i = 0; i < ms.size(); i++) {
                var m = ms.get(i);
                if (!m.type().equals(g.type())) continue;
                if (g.recipe() != null && !m.recipes().contains(g.recipe())) continue;
                power += m.power();
                if (g.recipe() == null) continue;
                switch (g.recipe().effort().kind()) {
                    case WORKER -> hand++;
                    case ROTATION -> shaft++;
                    case HEAT -> heat++;
                }
            }
            String out = g.recipe() == null || g.recipe().outputs().isEmpty() ? "" : g.recipe().outputs().get(0).item();
            double made = out.isEmpty() ? -1 : measured(level, members.getOrDefault(g.id(), List.of()), out, false);
            double perBatch = g.recipe() == null || g.recipe().outputs().isEmpty() ? 1 : g.recipe().outputs().get(0).count();
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node(g.id(), "group", g.type(), g.recipe() == null ? "" : g.recipe().id(), out,
                    List.of((float) g.count(), (float) g.capacity(), (float) g.running(), (float) power, (float) hand, (float) shaft, (float) heat,
                            (float) (made < 0 ? -1 : made / perBatch))));
        }
        Map<String, Double> plans = data.plans(dim, controller);
        List<dev.concord.network.WorkshopViewPayload.Link> links = new ArrayList<>();
        for (var e : flow.edges()) links.add(new dev.concord.network.WorkshopViewPayload.Link(e.from(), e.to(), e.item(), (float) e.rate(), e.state().ordinal(),
                (float) actual(level, flow, members, e)));
        for (var e : flow.imports()) {
            double got = -1;
            for (var l : links) if (l.from().equals("in:" + e.item()) && l.actual() >= 0) got = Math.max(0, got) + l.actual();
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node("in:" + e.item(), "in", e.item(), "", e.item(),
                    List.of((float) e.rate(), e.available() ? 1f : 0f, plans.containsKey(e.item()) ? plans.get(e.item()).floatValue() : -1f, (float) got)));
        }
        // Imports nobody's linked: a node each, so a line can be pulled from it again.
        for (String item : flow.unlinked()) {
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node("in:" + item, "in", item, "", item,
                    List.of(0f, stock.contains(item) ? 1f : 0f, plans.containsKey(item) ? plans.get(item).floatValue() : -1f, -1f)));
        }
        // Liquids its recipes take come from tanks, not stockpiles: a node each beside the imports (on the map only;
        // logistics never fetches them). Litres a game hour as things run, and what the workshop's tanks hold.
        Map<String, Double> wanted = new java.util.LinkedHashMap<>();
        for (var g : flow.groups()) {
            if (g.recipe() == null) continue;
            for (var l : g.recipe().fluids()) wanted.merge(l.fluid(), g.running() * l.litres(), Double::sum);
        }
        if (!wanted.isEmpty()) {
            List<BlockPos> tanks = tanks(level, controller);
            for (var w : wanted.entrySet()) {
                double held = w.getKey().equals("water")
                        ? dev.concord.liquid.LiquidStores.freshIn(level, tanks, dev.concord.sim.Thirst.FRESH) : 0;
                String id = "fluid:" + w.getKey();
                nodes.add(new dev.concord.network.WorkshopViewPayload.Node(id, "piped", w.getKey(), "", "",
                        List.of(w.getValue().floatValue(), held > 0 ? 1f : 0f, (float) held)));
                for (var g : flow.groups()) {
                    double litres = g.recipe() == null ? 0 : g.recipe().litres(w.getKey());
                    if (litres <= 0) continue;
                    var state = held > 0 ? dev.concord.sim.process.Flow.State.OK : dev.concord.sim.process.Flow.State.MISSING;
                    links.add(new dev.concord.network.WorkshopViewPayload.Link(id, g.id(), id, (float) (g.running() * litres), state.ordinal(), -1f));
                }
            }
        }
        // For each thing it gives: what the settlement has of it, how many it's set to keep (-1: no limit), and whether that's enough.
        Map<String, Long> counts = s.map(x -> onHand(level, data, x, controller)).orElse(Map.of());
        Map<String, Integer> keeps = data.keeps(dim, controller);
        java.util.function.Function<String, List<Float>> kept = item -> List.of((float) counts.getOrDefault(item, 0L),
                (float) keeps.getOrDefault(item, -1), keeps.containsKey(item) && counts.getOrDefault(item, 0L) >= keeps.get(item) ? 1f : 0f);
        for (var e : flow.exports()) {
            double got = -1;
            for (var l : links) if (l.to().equals("out:" + e.item()) && l.actual() >= 0) got = Math.max(0, got) + l.actual();
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node("out:" + e.item(), "out", e.item(), "", e.item(),
                    nums(List.of((float) e.rate(), 1f, -1f, (float) got), kept.apply(e.item()))));
        }
        // What it could also make from its other allowed members: nothing now, in theory.
        for (var e : alsoMakes(level, data, controller, flow)) {
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node("out:" + e.getValue(), "out", e.getValue(), "", e.getValue(),
                    nums(List.of(0f, 1f, -1f, -1f), kept.apply(e.getValue()))));
            links.add(new dev.concord.network.WorkshopViewPayload.Link(e.getKey(), "out:" + e.getValue(), e.getValue(), 0f, 0, -1f));
        }
        // Power in through the room's wall bearings.
        List<String> bearings = new ArrayList<>();
        double in = 0;
        RoomScanner.Result room = RoomCheck.around(level, controller, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        if (room.ok()) {
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (long c : RoomBoxes.lining(room.cells())) {
                p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
                if (!(level.getBlockState(p).getBlock() instanceof dev.concord.power.WallBearingBlock)) continue;
                double w = dev.concord.power.WallBearingBlock.intoRoom(level, p);
                if (Double.isNaN(w)) continue;
                in += w;
                bearings.add(p.getX() + " " + p.getY() + " " + p.getZ() + "|" + Math.round(w));
            }
        }
        List<String> problems = new ArrayList<>(flow.problems());
        // The chief's containers: lines on the map only (the flow's rates don't know of them).
        List<dev.concord.network.WorkshopViewPayload.Box> boxes = new ArrayList<>();
        Map<Long, String> names = data.partNames(dim, controller);
        List<BlockPos> stores = Stores.out(level, data, controller);
        Map<Block, Integer> alike = new java.util.HashMap<>(), nth = new java.util.HashMap<>();
        for (BlockPos p : stores) alike.merge(level.getBlockState(p).getBlock(), 1, Integer::sum);
        for (BlockPos p : stores) {
            Block b = level.getBlockState(p).getBlock();
            int number = nth.merge(b, 1, Integer::sum);
            String id = WorkshopStores.id(p);
            Map<String, Long> inIt = new TreeMap<>(Stores.contents(level, p));
            List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
            inIt.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, (int) Math.min(Integer.MAX_VALUE, n))));
            held.sort(java.util.Comparator.comparingInt(dev.concord.network.FarmViewPayload.Held::count).reversed());
            boxes.add(new dev.concord.network.WorkshopViewPayload.Box(p, alike.get(b) > 1 ? number : 0, names.getOrDefault(p.asLong(), ""), held));
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node(id, "box", BuiltInRegistries.BLOCK.getKey(b).toString(), "", "",
                    List.of((float) inIt.values().stream().mapToLong(Long::longValue).sum())));
            var box = dev.concord.sim.process.Box.of(id, data.boxLines(dim, controller), flow);
            for (var l : box.in()) links.add(new dev.concord.network.WorkshopViewPayload.Link(l.from(), l.to(), l.item(), -1f, 0, -1f));
            for (var l : box.out()) links.add(new dev.concord.network.WorkshopViewPayload.Link(l.from(), l.to(), l.item(), -1f, 0, -1f));
            for (var l : box.out()) problems.remove("unlinked:" + l.item()); // it comes from here
        }
        exportLinks(level, data, controller, links, problems);
        for (BlockPos p : at) {
            // Dry with nothing to be done about it: plumbed and still short, or carried with no water in the workshop's tanks.
            if (dev.concord.structure.Machine.at(level, p) instanceof dev.concord.structure.Machine t && t.dry()
                    && (!t.carried() || dev.concord.liquid.LiquidStores.freshIn(level, tanks(level, controller), dev.concord.sim.Thirst.FRESH) < 1)) {
                problems.add("dry:" + BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()));
                break;
            }
        }
        // A machine with nowhere to stand beside it inside the workshop: nobody can load or empty it.
        for (BlockPos p : at) {
            if (stand(level, controller, p) != null) continue;
            problems.add("reach:" + BuiltInRegistries.BLOCK.getKey(level.getBlockState(p).getBlock()) + "@" + p.getX() + ", " + p.getY() + ", " + p.getZ());
        }
        var header = new dev.concord.network.WorkshopViewPayload.Header(at.size(), (float) in, bearings, problems);
        // What the chief can change: each group's recipe, and the lines.
        List<dev.concord.network.WorkshopViewPayload.Choice> choices = new ArrayList<>();
        Map<Long, String> picks = data.recipes(dim, controller);
        // Each machine's number among its type, by where it stands: the same whichever box it's in.
        Map<BlockPos, Integer> numbers = new java.util.HashMap<>();
        Map<Block, Integer> count = new java.util.HashMap<>();
        for (BlockPos p : at) numbers.put(p, count.merge(level.getBlockState(p).getBlock(), 1, Integer::sum));
        for (var g : flow.groups()) {
            List<String> takes = new ArrayList<>(), makes = new ArrayList<>(), options = new ArrayList<>();
            if (g.recipe() != null) {
                for (var st : g.recipe().inputs()) if (!takes.contains(st.item())) takes.add(st.item());
                for (var st : g.recipe().outputs()) if (!makes.contains(st.item())) makes.add(st.item());
            }
            String pinned = null;
            boolean all = true, first = true;
            List<dev.concord.network.WorkshopViewPayload.Each> each = new ArrayList<>();
            for (int i = 0; i < ms.size(); i++) {
                if (!flow.machineGroups().get(i).equals(g.id())) continue;
                // What the chief picked, not a recipe it's only partway through (begun).
                String own = picks.containsKey(at.get(i).asLong()) ? ms.get(i).pinned() : null;
                each.add(new dev.concord.network.WorkshopViewPayload.Each(at.get(i), numbers.get(at.get(i)), own == null ? "" : own, names.getOrDefault(at.get(i).asLong(), "")));
                if (first) {
                    for (Recipe r : ms.get(i).recipes()) {
                        options.add(r.id() + "|" + String.join(",", r.inputs().stream().map(Recipe.Stack::item).toList())
                                + "|" + String.join(",", r.outputs().stream().map(Recipe.Stack::item).toList()));
                    }
                    pinned = own;
                    first = false;
                } else if (!java.util.Objects.equals(pinned, own)) {
                    all = false;
                }
            }
            choices.add(new dev.concord.network.WorkshopViewPayload.Choice(g.id(), takes, makes, options, all && pinned != null ? pinned : "", each));
        }
        var lines = new dev.concord.network.WorkshopViewPayload.Lines(data.flowLines(dim, controller) != null || !data.boxLines(dim, controller).isEmpty()
                || !data.exportLines(dim, controller).isEmpty(), choices, boxes);
        return new dev.concord.network.WorkshopViewPayload(controller, data.structureName(dim, controller), s.map(x -> x.name()).orElse(""),
                header, nodes, links, staff(level, data, s.orElse(null), controller), lines);
    }

    /**
     * The export lines as they are (WorkshopStores.exports): a maker's own where it sends the thing away
     * itself, else out of the containers linked for it. A thing left with nowhere to go is a problem
     * ("hanging"), and so is a container with no room for what's linked to it ("full").
     */
    private static void exportLinks(ServerLevel level, ConcordData data, BlockPos controller, List<dev.concord.network.WorkshopViewPayload.Link> links,
                                    List<String> problems) {
        List<dev.concord.network.WorkshopViewPayload.Link> made = links.stream().filter(l -> l.to().startsWith("out:")).toList();
        links.removeAll(made);
        java.util.Set<String> drawn = new java.util.HashSet<>();
        for (var l : made) {
            List<BlockPos> boxes = WorkshopStores.linkedFrom(level, data, controller, l.from(), l.item());
            boolean gone = WorkshopStores.exports(level, data, controller, l.from(), l.item());
            if (gone) links.add(l);
            for (BlockPos p : boxes) {
                if (Stores.room(level, p, new net.minecraft.world.item.ItemStack(Planting.item(l.item()))) <= 0 && !problems.contains("full:" + l.item())) {
                    problems.add("full:" + l.item());
                }
                if (WorkshopStores.keeps(level, data, controller, p, l.item())) { // a machine here takes it from there
                    gone = true;
                } else if (WorkshopStores.exports(level, data, controller, p, l.item())) {
                    gone = true;
                    if (drawn.add(p.asLong() + l.item())) links.add(new dev.concord.network.WorkshopViewPayload.Link(WorkshopStores.id(p), l.to(), l.item(), -1f, 0, -1f));
                }
            }
            if (!gone && !problems.contains("hanging:" + l.item())) problems.add("hanging:" + l.item());
        }
    }

    /** Draws an export's line from a group or a container, or takes it away. False: it has none of that to send. */
    public static boolean export(ServerLevel level, BlockPos controller, String from, String item, boolean on) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        boolean box = dev.concord.sim.process.Box.isBox(from);
        boolean there = box ? Stores.out(level, data, controller).stream().anyMatch(p -> WorkshopStores.id(p).equals(from))
                : plan(level, controller).flow().groups().stream().anyMatch(g -> g.id().equals(from));
        if (!there || Planting.item(item) == null) return false;
        boolean byItself = box || WorkshopStores.linkedFrom(level, data, controller, from, item).isEmpty();
        data.setExportLines(dim, controller, dev.concord.sim.process.Exports.with(data.exportLines(dim, controller), from, item, byItself, on));
        return true;
    }

    /**
     * An edge's measured rate: what the taking group took in (from an import), the taking group's
     * intake shared by what each maker made (inside), or what a maker made past what was taken inside
     * (to an export); -1 if nothing was measured.
     */
    private static double actual(ServerLevel level, dev.concord.sim.process.Flow.Result flow, Map<String, List<BlockPos>> members,
                                 dev.concord.sim.process.Flow.Edge e) {
        String item = e.item();
        if (e.from().startsWith("in:")) return measured(level, members.getOrDefault(e.to(), List.of()), item, true);
        double madeAll = 0, takenAll = 0;
        boolean any = false;
        java.util.Set<String> makers = new java.util.HashSet<>(), takers = new java.util.HashSet<>();
        for (var x : flow.edges()) {
            if (!x.item().equals(item)) continue;
            if (!x.from().startsWith("in:")) makers.add(x.from());
            if (!x.to().startsWith("out:")) takers.add(x.to());
        }
        for (String m : makers) {
            double v = measured(level, members.getOrDefault(m, List.of()), item, false);
            if (v >= 0) {
                any = true;
                madeAll += v;
            }
        }
        for (String t : takers) {
            double v = measured(level, members.getOrDefault(t, List.of()), item, true);
            if (v >= 0) {
                any = true;
                takenAll += v;
            }
        }
        if (!any) return -1;
        double made = Math.max(0, measured(level, members.getOrDefault(e.from(), List.of()), item, false));
        double share = madeAll > 0 ? made / madeAll : 0;
        if (e.to().startsWith("out:")) return Math.max(0, made - takenAll * share);
        return share * Math.max(0, measured(level, members.getOrDefault(e.to(), List.of()), item, true));
    }

    /** A grouped import counts as in stock while one of its allowed members is. */
    private static void markGroups(ServerLevel level, ConcordData data, BlockPos controller, java.util.Set<String> stock) {
        for (String f : Fuels.allowed(level, data, controller)) if (stock.contains(f)) stock.add(FUEL);
        for (String g : Groups.TAGGED) {
            for (String m : Groups.allowed(level, data, controller, g)) if (stock.contains(m)) stock.add(g);
        }
    }

    /** Its workers, how many it wants, and its grouped imports with every member that could be chosen. */
    private static dev.concord.network.WorkshopViewPayload.Staff staff(ServerLevel level, ConcordData data, dev.concord.data.Settlement s, BlockPos controller) {
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        List<dev.concord.network.StaffView.Group> groups = new ArrayList<>();
        if (s == null) return new dev.concord.network.WorkshopViewPayload.Staff(0, workers, groups, dev.concord.network.FarmViewPayload.Sharing.NONE);
        var sharing = Logistics.sharing(level, data, s, controller);
        for (dev.concord.data.VillagerRecord v : data.villagersOf(s)) {
            if (Shifts.placesOf(data, v).contains(controller)) workers.add(worker(level, v, controller));
        }
        for (var e : plan(level, controller).flow().imports()) {
            if (!Groups.isGroup(e.item())) continue;
            List<String> allowed = Groups.allowed(level, data, controller, e.item());
            List<dev.concord.network.StaffView.Member> members = new ArrayList<>();
            for (String m : Groups.choices(level, data, s, controller, e.item())) {
                members.add(new dev.concord.network.StaffView.Member(m, stored(level, data, s, controller, m), allowed.contains(m),
                        e.item().equals(FUEL) ? Fuels.burn(Planting.item(m)) : 0));
            }
            groups.add(new dev.concord.network.StaffView.Group(e.item(), members));
        }
        return new dev.concord.network.WorkshopViewPayload.Staff(wanted(level, controller), workers, groups, sharing);
    }

    /** A worker as the workshop's screen and the People page show them: their best skill but carrying, what they're doing, their hands. */
    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, dev.concord.data.VillagerRecord v, BlockPos controller) {
        Map<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (net.minecraft.world.item.ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        held.sort(java.util.Comparator.comparingInt(dev.concord.network.FarmViewPayload.Held::count).reversed());
        long best = 0;
        for (Map.Entry<String, Long> e : v.worked().entrySet()) if (!e.getKey().equals(dev.concord.sim.Works.CARRYING.id())) best = Math.max(best, e.getValue());
        String status = controller.equals(Shifts.workingAt(level, v)) ? status(v.id()) : "off_duty";
        return new dev.concord.network.StaffView.Worker(v.name(), dev.concord.sim.Techs.skill(best).name().toLowerCase(java.util.Locale.ROOT),
                "concord.workshop.status." + status, new dev.concord.network.FarmViewPayload.Hands(carryLimit(), held));
    }

    /** What a worker can carry. */
    public static int carryLimit() {
        return dev.concord.ConcordConfig.FARM_CARRY.get();
    }

    /** One of a workshop's machines made so many of a product, with this much standard work a unit (ticks): for the day's labour books. */
    public static void made(ServerLevel level, BlockPos workshop, net.minecraft.world.item.Item item, int units, double workEach) {
        if (units <= 0) return;
        ConcordData data = ConcordData.get(level.getServer());
        data.claimOwner(SettlementService.dimensionId(level), net.minecraft.world.level.ChunkPos.asLong(workshop))
                .ifPresent(s -> Economy.made(level.getServer(), s, workshop, Economy.id(item), units, units * workEach));
    }

    /** What a settlement's workshops hold in their machines, by item id. */
    public static Map<String, Long> inside(ServerLevel level, ConcordData data, dev.concord.data.Settlement s) {
        Map<String, Long> out = new java.util.HashMap<>();
        for (BlockPos c : workshopsOf(level, data, s)) {
            for (var m : inside(level, c)) m.holds().forEach((item, n) -> out.merge(item, (long) n, Long::sum));
        }
        return out;
    }

    /** A machine was placed or broken: plans are worked out again. */
    public static void changed() {
        PLANS.clear();
        WorkshopStores.clear();
    }

    private static List<Float> nums(List<Float> a, List<Float> b) {
        List<Float> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    /** A plan typed in the workshop screen for one of its imports ("" clears it). */
    public static void plan(net.minecraft.server.level.ServerPlayer player, dev.concord.network.PlanPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        if (!(level.getBlockState(p.pos()).getBlock() instanceof dev.concord.block.WorkshopBlock)) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.pos()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        Double rate = null;
        if (!p.rate().isBlank()) {
            try {
                rate = Double.parseDouble(p.rate().trim());
            } catch (NumberFormatException e) {
                return;
            }
            if (!Double.isFinite(rate) || rate < 0) return;
        }
        data.setPlan(dim, p.pos(), p.item(), rate);
        sendView(player, level, p.pos());
    }

    /**
     * The chief's change to a workshop's flow (FlowPayload): "recipe" picks a group's recipe for all
     * its machines (a: the group, b: the recipe, "" to infer it again); "machine" one machine's
     * (a: its BlockPos as a long; {@link #pick}); "link" and "unlink" draw and
     * take away a line (a: from, b: to, c: the item), the first turning what it was doing into its own
     * lines (one to or from a container is kept apart, and leaves them be: {@link #join}); "auto" leaves
     * the lines to itself again; "name" names a machine or a container (a: its BlockPos as a long, b: the name).
     */
    public static void edit(net.minecraft.server.level.ServerPlayer player, dev.concord.network.FlowPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        if (!(level.getBlockState(p.pos()).getBlock() instanceof dev.concord.block.WorkshopBlock)) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.pos()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        Plan plan = plan(level, p.pos());
        var flow = plan.flow();
        switch (p.action()) {
            case "recipe" -> {
                String recipe = p.b().isEmpty() ? null : p.b();
                String type = null;
                for (int i = 0; i < plan.machines().size(); i++) {
                    if (!flow.machineGroups().get(i).equals(p.a())) continue;
                    data.setRecipe(dim, p.pos(), plan.machines().get(i), recipe);
                    type = BuiltInRegistries.BLOCK.getKey(level.getBlockState(plan.machines().get(i)).getBlock()).toString();
                }
                // Its lines follow it to its new name, where it still makes or takes their item (left out otherwise).
                var lines = data.flowLines(dim, p.pos());
                if (type != null && recipe != null) {
                    String to = type + "|" + recipe;
                    java.util.function.UnaryOperator<List<dev.concord.sim.process.Flow.Line>> move = all -> {
                        List<dev.concord.sim.process.Flow.Line> moved = new ArrayList<>();
                        for (var l : all) moved.add(new dev.concord.sim.process.Flow.Line(l.from().equals(p.a()) ? to : l.from(),
                                l.to().equals(p.a()) ? to : l.to(), l.item()));
                        return moved;
                    };
                    if (lines != null) data.setFlowLines(dim, p.pos(), move.apply(lines));
                    data.setBoxLines(dim, p.pos(), move.apply(data.boxLines(dim, p.pos())));
                    data.setExportLines(dim, p.pos(), move.apply(data.exportLines(dim, p.pos())));
                }
            }
            case "machine" -> {
                try {
                    pick(level, p.pos(), BlockPos.of(Long.parseLong(p.a())), p.b().isEmpty() ? null : p.b());
                } catch (NumberFormatException e) {
                    return;
                }
            }
            case "name" -> {
                try {
                    if (!name(level, p.pos(), BlockPos.of(Long.parseLong(p.a())), p.b())) return;
                } catch (NumberFormatException e) {
                    return;
                }
            }
            case "link", "unlink" -> {
                var drawn = new dev.concord.sim.process.Flow.Line(p.a(), p.b(), p.c());
                if (p.b().startsWith("out:")) {
                    if (!p.b().equals("out:" + p.c()) || !export(level, p.pos(), p.a(), p.c(), p.action().equals("link"))) return;
                    break;
                }
                if (dev.concord.sim.process.Box.on(drawn)) { // the flow's own lines stay as they are
                    if (!join(level, p.pos(), drawn, p.action().equals("link"))) return;
                    break;
                }
                var lines = data.flowLines(dim, p.pos());
                List<dev.concord.sim.process.Flow.Line> now = new ArrayList<>();
                if (lines != null) now.addAll(lines);
                else for (var e : flow.edges()) if (!e.to().startsWith("out:")) now.add(new dev.concord.sim.process.Flow.Line(e.from(), e.to(), e.item()));
                now.remove(drawn);
                if (p.action().equals("link")) now.add(drawn);
                data.setFlowLines(dim, p.pos(), now);
            }
            case "auto" -> {
                data.setFlowLines(dim, p.pos(), null);
                data.setBoxLines(dim, p.pos(), List.of());
                data.setExportLines(dim, p.pos(), List.of());
            }
            default -> {
                return;
            }
        }
        PLANS.remove(level.dimension().location() + "@" + p.pos().asLong());
        sendView(player, level, p.pos());
    }

    /**
     * Picks the recipe of one machine of a workshop (null: infer it), leaving the others of its group as
     * they are. If that puts it in a group of its own and the lines are the chief's, it takes with it a
     * copy of its old group's that carry something it still takes or makes.
     */
    public static void pick(ServerLevel level, BlockPos controller, BlockPos machine, String recipe) {
        Plan before = plan(level, controller);
        int i = before.machines().indexOf(machine);
        if (i < 0) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        data.setRecipe(dim, controller, machine, recipe);
        PLANS.remove(level.dimension().location() + "@" + controller.asLong());
        var lines = data.flowLines(dim, controller);
        var boxLines = data.boxLines(dim, controller);
        var exports = data.exportLines(dim, controller);
        if (lines == null && boxLines.isEmpty() && exports.isEmpty()) return;
        Plan after = plan(level, controller);
        int j = after.machines().indexOf(machine);
        if (j < 0) return;
        String old = before.flow().machineGroups().get(i), now = after.flow().machineGroups().get(j);
        if (before.flow().machineGroups().contains(now)) return; // it stayed, or joined a group with lines of its own
        Recipe r = after.flow().groups().stream().filter(g -> g.id().equals(now)).findFirst().map(dev.concord.sim.process.Flow.Group::recipe).orElse(null);
        if (r == null) return;
        if (lines != null) data.setFlowLines(dim, controller, copied(lines, old, now, r));
        data.setBoxLines(dim, controller, copied(boxLines, old, now, r));
        data.setExportLines(dim, controller, copied(exports, old, now, r));
        PLANS.remove(level.dimension().location() + "@" + controller.asLong());
    }

    /** Lines with a copy, for a group split off another, of the old one's that carry something its recipe takes or makes. */
    private static List<dev.concord.sim.process.Flow.Line> copied(List<dev.concord.sim.process.Flow.Line> lines, String old, String now, Recipe r) {
        List<dev.concord.sim.process.Flow.Line> all = new ArrayList<>(lines);
        for (var l : lines) {
            dev.concord.sim.process.Flow.Line copy = null;
            if (l.to().equals(old) && r.inputs().stream().anyMatch(s -> s.item().equals(l.item()))) copy = new dev.concord.sim.process.Flow.Line(l.from(), now, l.item());
            if (l.from().equals(old) && r.outputs().stream().anyMatch(s -> s.item().equals(l.item()))) copy = new dev.concord.sim.process.Flow.Line(now, l.to(), l.item());
            if (copy != null && !all.contains(copy)) all.add(copy);
        }
        return all;
    }

    /** Draws a line to or from one of a workshop's containers, or takes it away. False: it doesn't fit. */
    public static boolean join(ServerLevel level, BlockPos controller, dev.concord.sim.process.Flow.Line line, boolean on) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.sim.process.Flow.Line> now = new ArrayList<>(data.boxLines(dim, controller));
        now.remove(line);
        if (on) {
            var flow = plan(level, controller).flow();
            boolean fits = Stores.out(level, data, controller).stream().map(WorkshopStores::id).anyMatch(id -> {
                var b = dev.concord.sim.process.Box.of(id, List.of(line), flow);
                return !b.in().isEmpty() || !b.out().isEmpty();
            });
            if (!fits) return false;
            now.add(line);
        }
        data.setBoxLines(dim, controller, now);
        return true;
    }

    private static final int NAME_LENGTH = 24;

    /** Names one of a workshop's machines or containers ("": its block's name again). False: it's neither. */
    public static boolean name(ServerLevel level, BlockPos controller, BlockPos part, String name) {
        ConcordData data = ConcordData.get(level.getServer());
        if (!plan(level, controller).machines().contains(part) && !Stores.out(level, data, controller).contains(part)) return false;
        String clean = net.minecraft.util.StringUtil.filterText(name).strip();
        data.setPartName(SettlementService.dimensionId(level), controller, part, clean.substring(0, Math.min(clean.length(), NAME_LENGTH)));
        return true;
    }

    public static void sendView(net.minecraft.server.level.ServerPlayer player, ServerLevel level, BlockPos pos) {
        if (!(level.getBlockState(pos).getBlock() instanceof dev.concord.block.WorkshopBlock)) return;
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, view(level, pos));
    }

    // ---- what the machines really did ----

    private static final int BUCKET = 50, BUCKETS = 20;

    private record MeterKey(String dim, long pos, String item, boolean in) {
    }

    private static final class Ring {
        final double[] b = new double[BUCKETS];
        long last = Long.MIN_VALUE;

        void advance(long slot) {
            if (last == Long.MIN_VALUE) {
                last = slot;
                return;
            }
            for (long s = Math.max(last + 1, slot - BUCKETS + 1); s <= slot; s++) b[(int) Math.floorMod(s, (long) BUCKETS)] = 0;
            last = Math.max(last, slot);
        }

        double sum() {
            double n = 0;
            for (double v : b) n += v;
            return n;
        }
    }

    private static final Map<MeterKey, Ring> METER = new java.util.HashMap<>();

    /** A machine took in (in) or put out so many of an item: measured over the last game hour, in 50-tick buckets. */
    public static void counted(net.minecraft.world.level.Level level, BlockPos machine, String item, boolean in, double n) {
        if (n <= 0 || level.isClientSide) return;
        long slot = Math.floorDiv(level.getGameTime(), BUCKET);
        Ring r = METER.computeIfAbsent(new MeterKey(level.dimension().location().toString(), machine.asLong(), item, in), k -> new Ring());
        r.advance(slot);
        r.b[(int) Math.floorMod(slot, (long) BUCKETS)] += n;
    }

    /** What a machine took in or put out of an item over the last game hour, or -1 if it never has. */
    private static double perHour(ServerLevel level, BlockPos machine, String item, boolean in) {
        Ring r = METER.get(new MeterKey(level.dimension().location().toString(), machine.asLong(), item, in));
        if (r == null) return -1;
        r.advance(Math.floorDiv(level.getGameTime(), BUCKET));
        return r.sum();
    }

    /** Over machines: the total, or -1 if none of them was ever measured. */
    private static double measured(ServerLevel level, List<BlockPos> machines, String item, boolean in) {
        double sum = 0;
        boolean any = false;
        for (BlockPos p : machines) {
            double v = perHour(level, p, item, in);
            if (v < 0) continue;
            any = true;
            sum += v;
        }
        return any ? sum : -1;
    }

    public static void clear() {
        METER.clear();
    }

    public static void clearCaches() {
        SPACES.clear();
        PLANS.clear();
        CLAIMS.clear();
        WorkshopStores.clear();
    }

    // ---- the work ----

    /** The workshop a machine is one of (in or lining its working space), or null. */
    public static BlockPos stationOf(ServerLevel level, BlockPos machine) {
        ConcordData data = ConcordData.get(level.getServer());
        for (BlockPos c : data.controllersIn(SettlementService.dimensionId(level))) {
            if (c.distManhattan(machine) > 64 || !isWorkshop(level, c)) continue;
            if (machines(level, c).contains(machine)) return c;
        }
        return null;
    }

    public static boolean isWorkshop(net.minecraft.world.level.Level level, BlockPos pos) {
        return dev.concord.structure.StructureKinds.at(level, pos) == dev.concord.structure.StructureKinds.WORKSHOP;
    }

    /** The workshop a villager works at: the one they're on shift at, else any of their week's. */
    public static BlockPos of(ServerLevel level, ConcordData data, dev.concord.data.VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isWorkshop(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isWorkshop(level, p)) return p;
        return null;
    }

    /** Its machines and its flow, worked out at most every five seconds (machine states are read fresh by whoever asks). */
    public record Plan(List<BlockPos> machines, dev.concord.sim.process.Flow.Result flow, java.util.Set<String> enough) {
        /** Whether a machine (by its place in machines) is held off: there's enough of what its group makes. */
        public boolean held(int machine) {
            return enough.contains(flow.machineGroups().get(machine));
        }
    }

    /** The things a workshop makes that the settlement has as many of as it's set to keep (ConcordData.keeps). */
    public static java.util.Set<String> full(ServerLevel level, ConcordData data, BlockPos controller) {
        String dim = SettlementService.dimensionId(level);
        Map<String, Integer> keeps = data.keeps(dim, controller);
        if (keeps.isEmpty()) return java.util.Set.of();
        Map<String, Long> counts = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(controller))
                .map(s -> onHand(level, data, s, controller)).orElse(Map.of());
        java.util.Set<String> out = new java.util.HashSet<>();
        keeps.forEach((item, n) -> {
            if (counts.getOrDefault(item, 0L) >= n) out.add(item);
        });
        return out;
    }

    /** The groups of a flow held off: those whose recipe makes something there's enough of. */
    private static java.util.Set<String> enough(dev.concord.sim.process.Flow.Result flow, java.util.Set<String> full) {
        if (full.isEmpty()) return java.util.Set.of();
        java.util.Set<String> out = new java.util.HashSet<>();
        for (var g : flow.groups()) {
            if (g.recipe() == null) continue;
            for (Recipe.Stack made : g.recipe().outputs()) if (full.contains(made.item())) out.add(g.id());
        }
        return out;
    }

    /** How many of something it makes a workshop keeps, typed in its screen ("" for no limit). */
    public static void keep(net.minecraft.server.level.ServerPlayer player, dev.concord.network.KeepPayload p) {
        if (!(player.level() instanceof ServerLevel level) || player.distanceToSqr(p.pos().getCenter()) > 16 * 16) return;
        if (!(level.getBlockState(p.pos()).getBlock() instanceof dev.concord.block.WorkshopBlock)) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.pos()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        Integer amount = null;
        if (!p.amount().isBlank()) {
            try {
                amount = Integer.parseInt(p.amount().trim());
            } catch (NumberFormatException e) {
                return;
            }
            if (amount < 0) return;
        }
        data.setKeep(dim, p.pos(), p.item(), amount);
        changed();
        sendView(player, level, p.pos());
    }

    private record Known(Plan plan, long at) {
    }

    private static final Map<String, Known> PLANS = new java.util.HashMap<>();

    public static Plan plan(ServerLevel level, BlockPos controller) {
        String key = level.dimension().location() + "@" + controller.asLong();
        long now = level.getGameTime();
        Known k = PLANS.get(key);
        if (k != null && now >= k.at() && now - k.at() < 100) return k.plan();
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(controller));
        List<BlockPos> at = machines(level, controller);
        java.util.Set<String> stock = new java.util.HashSet<>();
        if (s.isPresent()) onHand(level, data, s.get(), controller).forEach((item, n) -> {
            if (n > 0) stock.add(item);
        });
        markGroups(level, data, controller, stock);
        List<dev.concord.sim.process.Flow.Machine> ms = machines(level, data, dim, controller, at, stock);
        var worked = dev.concord.sim.process.Flow.of(ms, stock, data.plans(dim, controller), data.flowLines(dim, controller));
        Plan plan = new Plan(at, worked, enough(worked, full(level, data, controller)));
        // A machine that has to know its recipe (another mod's pot, stocked by the batch) is told it.
        Map<String, Recipe> on = new java.util.HashMap<>();
        for (var g : plan.flow().groups()) on.put(g.id(), g.recipe());
        for (int i = 0; i < at.size(); i++) {
            var m = dev.concord.structure.Machine.at(level, at.get(i));
            if (m != null) {
                m.recipe(on.get(plan.flow().machineGroups().get(i)));
                m.hold(plan.held(i));
            }
        }
        PLANS.put(key, new Known(plan, now));
        return plan;
    }

    /**
     * Workers it could use: one for each hand machine, and carriers for what flows through it (a placeholder:
     * one for every 60 items a game hour), a pail of water carried to a machine nothing plumbs counting as an item.
     */
    public static int wanted(ServerLevel level, BlockPos controller) {
        Plan p = plan(level, controller);
        if (p.machines().isEmpty()) return 0;
        int hand = 0;
        for (BlockPos m : p.machines()) if (dev.concord.structure.Machine.at(level, m) instanceof dev.concord.structure.Machine mm && mm.hand()) hand++;
        double flow = 0;
        for (var e : p.flow().edges()) flow += e.rate();
        for (int i = 0; i < p.machines().size(); i++) {
            if (!(dev.concord.structure.Machine.at(level, p.machines().get(i)) instanceof dev.concord.structure.Machine mm) || !mm.carried()) continue;
            String group = p.flow().machineGroups().get(i);
            for (var g : p.flow().groups()) {
                if (!g.id().equals(group) || g.recipe() == null || g.count() <= 0) continue;
                flow += g.running() / g.count() * g.recipe().litres("water") / dev.concord.block.FluidSlot.PAIL;
            }
        }
        return hand + Math.max(1, (int) Math.ceil(flow / CARRIED_AN_HOUR));
    }

    public static final double CARRIED_AN_HOUR = 60;

    // ---- as a logistics node ----

    /** Its imports as logistics names them: the flow's, fuel as {@link Logistics#FUEL}. */
    public static List<String> imports(ServerLevel level, BlockPos controller) {
        List<String> out = new ArrayList<>();
        for (var e : plan(level, controller).flow().imports()) out.add(e.item().equals(FUEL) ? Logistics.FUEL : e.item());
        for (String item : WorkshopStores.imports(level, ConcordData.get(level.getServer()), controller)) {
            String good = item.equals(FUEL) ? Logistics.FUEL : item;
            if (!out.contains(good)) out.add(good);
        }
        return out;
    }

    /** What leaves it: the flow's exports. */
    public static List<String> exports(ServerLevel level, BlockPos controller) {
        List<String> out = new ArrayList<>();
        var flow = plan(level, controller).flow();
        for (var e : flow.exports()) out.add(e.item());
        for (var e : alsoMakes(level, ConcordData.get(level.getServer()), controller, flow)) out.add(e.getValue());
        return out;
    }

    private static List<dev.concord.structure.Machine> inside(ServerLevel level, BlockPos controller) {
        List<dev.concord.structure.Machine> out = new ArrayList<>();
        for (BlockPos p : plan(level, controller).machines()) {
            if (level.isLoaded(p) && dev.concord.structure.Machine.at(level, p) instanceof dev.concord.structure.Machine m) out.add(m);
        }
        return out;
    }

    /** Room its machines have for an item brought in. */
    public static long roomFor(ServerLevel level, BlockPos controller, String item) {
        long n = 0;
        for (var m : inside(level, controller)) n += m.room(item);
        return n;
    }

    /** Room for one of its imports; a grouped one (fuel too) in items of its first allowed member. */
    public static long importRoom(ServerLevel level, ConcordData data, BlockPos controller, String good) {
        String group = good.equals(Logistics.FUEL) ? FUEL : good;
        if (!Groups.isGroup(group)) return roomFor(level, controller, good);
        List<String> allowed = Groups.allowed(level, data, controller, group);
        return allowed.isEmpty() ? 0 : roomFor(level, controller, allowed.get(0));
    }

    /** Puts goods brought in into its machines, the emptiest first; what didn't fit. */
    public static net.minecraft.world.item.ItemStack putIn(ServerLevel level, BlockPos controller, net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.ItemStack left = stack.copy();
        String item = Planting.id(stack.getItem());
        List<dev.concord.structure.Machine> ms = new ArrayList<>(inside(level, controller));
        ms.removeIf(m -> m.room(item) <= 0);
        ms.sort(java.util.Comparator.comparingInt(m -> m.holds().getOrDefault(item, 0)));
        for (var m : ms) {
            if (left.isEmpty()) break;
            left.shrink(m.put(left));
        }
        return left;
    }

    /** Where a carrier stands to hand goods in: by the first machine that can be stood by; null if none can. */
    public static Access.Destination dropAt(ServerLevel level, BlockPos controller) {
        for (BlockPos p : plan(level, controller).machines()) {
            Access.Destination at = stand(level, controller, p);
            if (at != null) return at;
        }
        return null;
    }

    /** The workshops of a settlement. */
    public static List<BlockPos> workshopsOf(ServerLevel level, ConcordData data, dev.concord.data.Settlement s) {
        return Structures.of(level, data, s, dev.concord.structure.StructureKinds.WORKSHOP);
    }

    // ---- claims: who's doing which task ----

    private record Claim(java.util.UUID by, long until) {
    }

    private static final Map<String, Claim> CLAIMS = new java.util.HashMap<>();
    private static final long CLAIM_TICKS = 200;

    private static String claimKey(BlockPos controller, String claim) {
        return controller.asLong() + "|" + claim;
    }

    /** The tasks others hold in this workshop. */
    public static java.util.Set<String> claimedByOthers(ServerLevel level, BlockPos controller, java.util.UUID me) {
        java.util.Set<String> out = new java.util.HashSet<>();
        long now = level.getGameTime();
        String prefix = controller.asLong() + "|";
        CLAIMS.entrySet().removeIf(e -> e.getValue().until() < now);
        CLAIMS.forEach((k, c) -> {
            if (k.startsWith(prefix) && !c.by().equals(me)) out.add(k.substring(prefix.length()));
        });
        return out;
    }

    public static void claim(ServerLevel level, BlockPos controller, java.util.UUID me, List<String> claims) {
        for (String c : claims) CLAIMS.put(claimKey(controller, c), new Claim(me, level.getGameTime() + CLAIM_TICKS));
    }

    public static void release(BlockPos controller, java.util.UUID me) {
        String prefix = controller.asLong() + "|";
        CLAIMS.entrySet().removeIf(e -> e.getKey().startsWith(prefix) && e.getValue().by().equals(me));
    }

    // ---- statuses ----

    /** A worker's status (set by WorkshopWork): working, fetching, carrying, hauling or waiting. */
    public static String status(java.util.UUID v) {
        String s = WorkPlan.status(v);
        return s == null ? "waiting" : s;
    }

    /** Where a worker stands to use a machine (beside it, inside the workshop's working space), or null. */
    public static Access.Destination stand(ServerLevel level, BlockPos controller, BlockPos machine) {
        var working = working(level, controller);
        if (working.isEmpty()) return null;
        // A grate is one machine at its lead's place, stoked from beside any of its fireboxes.
        List<BlockPos> blocks = List.of(machine);
        if (level.getBlockEntity(machine) instanceof dev.concord.block.FireboxBlockEntity f && f.grate().size() > 1) {
            blocks = f.grate().stream().map(m -> m.getBlockPos()).toList();
        }
        return Access.destination(level, machine, blocks, working);
    }

    /** What a workshop takes in and gives out (settlement/Freight): its flow's imports go into its machines. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Workshops.imports(level, at);
        }

        /** An import by name, or as one of its allowed fuels, or as one of a group it takes. */
        @Override
        public String importOf(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, String item) {
            java.util.List<String> in = Workshops.imports(level, at);
            if (in.contains(item)) return item;
            if (in.contains(Logistics.FUEL) && Fuels.allowed(level, data, at).contains(item)) return Logistics.FUEL;
            String g = Groups.groupOf(item);
            return g != null && in.contains(g) && Groups.allowed(level, data, at, g).contains(item) ? g : null;
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            java.util.Set<String> made = new java.util.LinkedHashSet<>(exports(level, at));
            made.addAll(new java.util.TreeSet<>(data.rulesOf(SettlementService.dimensionId(level), at).keySet()));
            return new java.util.ArrayList<>(made);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            java.util.Map<String, Double> out = new java.util.HashMap<>();
            for (String good : Workshops.imports(level, at)) out.put(good, (double) importRoom(level, data, at, good));
            return out;
        }

        @Override
        public boolean holds() {
            return true;
        }

        /** Its imports stay in its own store till they're used. */
        @Override
        public boolean uses(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, String item) {
            return importOf(level, data, at, item) != null;
        }

        @Override
        public long roomFor(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at, String item) {
            return Workshops.roomFor(level, at, item);
        }

        @Override
        public net.minecraft.world.item.ItemStack putIn(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at, net.minecraft.world.item.ItemStack stack) {
            return Workshops.putIn(level, at, stack);
        }

        @Override
        public Access.Destination dropAt(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Workshops.dropAt(level, at);
        }
    };
}
