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

    /** Whether a block is a machine: some recipe runs on it. */
    public static boolean isMachine(Block b) {
        String id = BuiltInRegistries.BLOCK.getKey(b).toString();
        for (Recipe r : Processes.all()) if (r.machine().equals(id)) return true;
        return false;
    }

    /** The machines of the workshop at pos: in its working space or lining it. */
    public static List<BlockPos> machines(ServerLevel level, BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        RoomScanner.Result room = RoomCheck.around(level, controller, dev.concord.ConcordConfig.MAX_ROOM_VOLUME.get());
        List<BlockPos> out = new ArrayList<>();
        if (!room.ok()) return out;
        var space = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(SettlementService.dimensionId(level), controller));
        java.util.Set<Long> look = new java.util.HashSet<>(space);
        look.addAll(RoomBoxes.lining(space));
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (long c : look) {
            p.set(RoomScanner.unpackX(c), RoomScanner.unpackY(c), RoomScanner.unpackZ(c));
            if (isMachine(level.getBlockState(p).getBlock())) out.add(p.immutable());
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
        Block b = level.getBlockState(pos).getBlock();
        String type = BuiltInRegistries.BLOCK.getKey(b).toString();
        double power = 0;
        boolean shaft = false;
        if (level.getBlockEntity(pos) instanceof dev.concord.block.QuernBlockEntity q && q.powered()) {
            shaft = true;
            dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, pos);
            power = dev.concord.block.QuernBlock.GRIND * (n == null ? 0 : Math.abs(n.speed(pos.asLong())));
        }
        List<Recipe> rs = new ArrayList<>();
        for (Recipe r : Processes.all()) {
            if (!r.machine().equals(type)) continue;
            boolean rotation = r.effort().kind() == Recipe.Kind.ROTATION;
            if (rotation == shaft) rs.add(r);
        }
        return new dev.concord.sim.process.Flow.Machine(type, rs, power);
    }

    /** The workshop's screen data. */
    public static dev.concord.network.WorkshopViewPayload view(ServerLevel level, BlockPos controller) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(controller));
        List<BlockPos> at = machines(level, controller);
        List<dev.concord.sim.process.Flow.Machine> ms = new ArrayList<>();
        for (BlockPos p : at) ms.add(machine(level, p));
        java.util.Set<String> stock = new java.util.HashSet<>();
        if (s.isPresent()) Economy.stock(level, data, s.get()).forEach((k, v) -> {
            if (v > 0) stock.add(k);
        });
        var flow = dev.concord.sim.process.Flow.of(ms, stock, data.plans(dim, controller));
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
        for (var e : flow.exports()) {
            double got = -1;
            for (var l : links) if (l.to().equals("out:" + e.item()) && l.actual() >= 0) got = Math.max(0, got) + l.actual();
            nodes.add(new dev.concord.network.WorkshopViewPayload.Node("out:" + e.item(), "out", e.item(), "", e.item(),
                    List.of((float) e.rate(), 1f, -1f, (float) got)));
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
        var header = new dev.concord.network.WorkshopViewPayload.Header(at.size(), (float) in, bearings, flow.problems());
        return new dev.concord.network.WorkshopViewPayload(controller, data.structureName(dim, controller), s.map(x -> x.name()).orElse(""),
                header, nodes, links);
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
}
