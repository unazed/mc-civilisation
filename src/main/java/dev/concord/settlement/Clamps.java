package dev.concord.settlement;

import dev.concord.ConcordRegistry;
import dev.concord.block.CharredStackBlock;
import dev.concord.block.ClampStakeBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.room.Box;
import dev.concord.sim.Charring;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import dev.concord.structure.StructureKinds;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Charcoal clamps in the world (the owner's design, 2026-12-06; the rules are Charring's): a stake
 * with logs stacked round it and covered in earth. Lit (by hand or by its collier) when it's sealed;
 * the burn's kept in ConcordData and goes on by game time, loaded or not; when it's done and the
 * clamp is loaded, its logs turn to charred stacks. Its collier watches it burn (more charcoal),
 * opens it, carries the charcoal off, stacks logs from the stockpiles where the charge was, and
 * lights it again. Its marks are the stake and the charge's cells.
 */
public final class Clamps {
    private Clamps() {
    }

    public static final String CHARCOAL = "minecraft:charcoal";
    /** Ticks a novice takes to open one charred stack, and to stack one log. */
    public static final double OPEN_TICKS = 30, STACK_TICKS = 30;

    public static boolean isClamp(Level level, BlockPos pos) {
        return StructureKinds.at(level, pos) == StructureKinds.CLAMP;
    }

    /** A settlement's clamps, in a set order. */
    public static List<BlockPos> clampsOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, StructureKinds.CLAMP);
    }

    /** The clamp a villager is working now, else the first they're down for, or null. */
    public static BlockPos of(ServerLevel level, ConcordData data, VillagerRecord v) {
        BlockPos now = Shifts.workingAt(level, v);
        if (now != null && isClamp(level, now)) return now;
        for (BlockPos p : Shifts.placesOf(data, v)) if (isClamp(level, p)) return p;
        return null;
    }

    public static Charring.Clamp burn(ServerLevel level, ConcordData data, BlockPos stake) {
        return data.clamp(SettlementService.dimensionId(level), stake);
    }

    // ---- the stack as it stands ----

    private static boolean isLog(BlockState st) {
        return st.is(BlockTags.LOGS_THAT_BURN);
    }

    /** What a cell is to a clamp: a log, a charred stack, open (air, anything not a full block, a fluid), or sealed. */
    private static Charring.Cell cell(ServerLevel level, BlockPos at) {
        if (!level.isLoaded(at)) return null;
        BlockState st = level.getBlockState(at);
        if (st.getBlock() instanceof CharredStackBlock) return Charring.Cell.CHARRED;
        if (isLog(st)) return Charring.Cell.LOG;
        if (st.isAir() || !st.getFluidState().isEmpty() || !st.isCollisionShapeFullBlock(level, at)) return Charring.Cell.OPEN;
        return Charring.Cell.SEAL;
    }

    private static final dev.concord.sim.Timed<Charring.Scan> SCANS = new dev.concord.sim.Timed<>(40);

    /** The logs joined to the stake and where the earth's open, looked at every two seconds at most (or after a block near it changed). */
    public static Charring.Scan scan(ServerLevel level, BlockPos stake) {
        return SCANS.get(SettlementService.dimensionId(level), stake.asLong(), level.getGameTime(), was -> {
            Charring.Scan scan = Charring.scan((dx, dy, dz) -> cell(level, stake.offset(dx, dy, dz)), Charring.Cell.LOG);
            return scan != null ? scan : new Charring.Scan(List.of(), List.of());
        });
    }

    public static void forget(Level level, BlockPos stake) {
        SCANS.forget(SettlementService.dimensionId(level), stake.asLong());
    }

    /** A block changed: any clamp near enough to have it in its stack looks again. */
    public static void touched(Level level, BlockPos pos) {
        int r = Charring.RADIUS + 1;
        SCANS.forgetIf(SettlementService.dimensionId(level), p -> {
            BlockPos s = BlockPos.of(p);
            return Math.abs(s.getX() - pos.getX()) <= r && Math.abs(s.getZ() - pos.getZ()) <= r
                    && pos.getY() >= s.getY() - 2 && pos.getY() <= s.getY() + r;
        });
    }

    /** The charge's cells as marked when it was last lit (the stake's own box left out). */
    public static List<BlockPos> charge(ServerLevel level, ConcordData data, BlockPos stake) {
        List<BlockPos> out = new ArrayList<>();
        List<Box> marks = data.marks(SettlementService.dimensionId(level), stake);
        if (marks == null) return out;
        for (Box b : marks) {
            BlockPos p = new BlockPos(b.minX(), b.minY(), b.minZ());
            if (!p.equals(stake)) out.add(p);
        }
        return out;
    }

    /** The charge's cells holding charred stacks, nearest the stake's top first. */
    public static List<BlockPos> charred(ServerLevel level, ConcordData data, BlockPos stake) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : charge(level, data, stake)) if (level.isLoaded(p) && level.getBlockState(p).getBlock() instanceof CharredStackBlock) out.add(p);
        out.sort(Comparator.comparingInt((BlockPos p) -> -p.getY()).thenComparingDouble(p -> p.distSqr(stake)));
        return out;
    }

    /** The charge's cells with nothing in them now, lowest first (a stack goes up from the ground). */
    public static List<BlockPos> missing(ServerLevel level, ConcordData data, BlockPos stake) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos p : charge(level, data, stake)) {
            if (!level.isLoaded(p)) continue;
            BlockState st = level.getBlockState(p);
            if (st.isAir() || st.canBeReplaced()) out.add(p);
        }
        out.sort(Comparator.comparingInt((BlockPos p) -> p.getY()).thenComparingDouble(p -> p.distSqr(stake)));
        return out;
    }

    // ---- what it's doing ----

    /**
     * Where a clamp is, as the last part of a lang key: burning, cooling, out, to_open (charred
     * stacks left in it), restacking (cells of its charge empty), open (a leak), no_charge, ready.
     */
    public static String state(ServerLevel level, ConcordData data, BlockPos stake) {
        Charring.Clamp c = burn(level, data, stake);
        long now = level.getGameTime();
        switch (c.phase(now)) {
            case BURNING -> {
                return "burning";
            }
            case COOLING, DONE -> {
                return "cooling";
            }
            default -> {
            }
        }
        if (!charred(level, data, stake).isEmpty()) return "to_open";
        if (!missing(level, data, stake).isEmpty()) return "restacking";
        Charring.Scan s = scan(level, stake);
        if (s.charge().isEmpty()) return "no_charge";
        if (!s.sealed()) return c.phase(now) == Charring.Phase.OUT ? "out" : "open";
        return c.phase(now) == Charring.Phase.OUT ? "out_sealed" : "ready";
    }

    /** Lights a clamp: why it can't be (a lang key's last part: open, no_charge, lit), or null once it's lit. */
    public static String light(ServerLevel level, ConcordData data, Settlement s, BlockPos stake) {
        if (!isClamp(level, stake)) return "no_charge";
        Charring.Clamp c = burn(level, data, stake);
        long now = level.getGameTime();
        Charring.Phase ph = c.phase(now);
        if (ph == Charring.Phase.BURNING || ph == Charring.Phase.COOLING || ph == Charring.Phase.DONE) return "lit";
        forget(level, stake);
        Charring.Scan scan = scan(level, stake);
        if (scan.charge().isEmpty()) return "no_charge";
        if (!scan.sealed()) return "open";
        List<BlockPos> cells = new ArrayList<>();
        for (int[] o : scan.charge()) cells.add(stake.offset(o[0], o[1], o[2]));
        Charge.mark(level, data, stake, cells);
        data.setClamp(SettlementService.dimensionId(level), stake, c.light(now, scan.charge().size(), Charge.kinds(level, cells)));
        lit(level, stake, true);
        return null;
    }

    private static void lit(ServerLevel level, BlockPos stake, boolean on) {
        BlockState st = level.getBlockState(stake);
        if (st.getBlock() instanceof ClampStakeBlock && st.getValue(ClampStakeBlock.LIT) != on) {
            level.setBlock(stake, st.setValue(ClampStakeBlock.LIT, on), Block.UPDATE_ALL);
        }
    }

    /**
     * From a settlement's pass: each loaded clamp's burn moves on. Opened while it burns, it goes
     * out; done, its logs turn to charred stacks, a charcoal's worth spread over them.
     */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        long now = level.getGameTime();
        for (BlockPos stake : clampsOf(level, data, s)) {
            if (!level.isLoaded(stake)) continue;
            Charring.Clamp c = data.clamp(dim, stake);
            Charring.Phase ph = c.phase(now);
            lit(level, stake, ph == Charring.Phase.BURNING || ph == Charring.Phase.COOLING);
            if (ph == Charring.Phase.BURNING && !scan(level, stake).sealed()) {
                data.setClamp(dim, stake, c.out(now));
                lit(level, stake, false);
            } else if (ph == Charring.Phase.DONE) {
                char_(level, data, stake, c);
            }
        }
    }

    private static void char_(ServerLevel level, ConcordData data, BlockPos stake, Charring.Clamp c) {
        List<BlockPos> logs = new ArrayList<>();
        for (BlockPos p : charge(level, data, stake)) if (isLog(level.getBlockState(p))) logs.add(p);
        int count = Charring.yield(logs.size(), c.tended(level.getGameTime()));
        BlockState stack = ConcordRegistry.CHARRED_STACK.get().defaultBlockState();
        for (int i = 0; i < logs.size(); i++) {
            level.setBlock(logs.get(i), stack.setValue(CharredStackBlock.YIELDS, Charring.yields(i, logs.size(), count)), Block.UPDATE_ALL);
        }
        data.setClamp(SettlementService.dimensionId(level), stake, c.charred());
        lit(level, stake, false);
        forget(level, stake);
    }

    /** A collier watched it for ticks. */
    public static void watch(ServerLevel level, ConcordData data, BlockPos stake, double ticks) {
        Charring.Clamp c = burn(level, data, stake);
        Charring.Clamp w = c.watch(level.getGameTime(), ticks);
        if (w != c) data.setClamp(SettlementService.dimensionId(level), stake, w);
    }

    /** Opens one charred stack: what it gave (a charcoal, or nothing), counted as made. Null if it's gone. */
    public static List<ItemStack> open(ServerLevel level, ConcordData data, Settlement s, BlockPos stake, BlockPos at, double ticks) {
        BlockState st = level.getBlockState(at);
        if (!(st.getBlock() instanceof CharredStackBlock)) return null;
        level.removeBlock(at, false);
        Economy.used(level.getServer(), s, stake, Economy.LOG, 1);
        if (!st.getValue(CharredStackBlock.YIELDS)) return List.of();
        Economy.made(level.getServer(), s, stake, CHARCOAL, 1, ticks);
        return List.of(new ItemStack(Items.CHARCOAL));
    }

    /** The logs a clamp is built of that its stockpiles have now, item id to count. */
    public static Map<String, Long> logs(ServerLevel level, ConcordData data, Settlement s, BlockPos stake) {
        return Charge.stocked(level, data, s, stake, burn(level, data, stake).kinds());
    }

    /** Stacks a log from the stockpiles into an empty cell of the charge: false if there's none to be had. */
    public static boolean stack(ServerLevel level, ConcordData data, Settlement s, BlockPos stake, BlockPos at) {
        BlockState there = level.getBlockState(at);
        if (!there.isAir() && !there.canBeReplaced()) return false;
        for (String kind : burn(level, data, stake).kinds()) {
            Item item = Planting.item(kind);
            if (!(item instanceof net.minecraft.world.item.BlockItem bi)) continue;
            for (Stockpile sp : Logistics.sources(level, data, s, stake, kind)) {
                ItemStack taken = sp.extract(new ItemStack(item), 1);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), dev.concord.data.EconomyData.USE);
                level.setBlock(at, bi.getBlock().defaultBlockState(), Block.UPDATE_ALL);
                return true;
            }
        }
        return false;
    }

    /** Where a collier stands to work it: round the stack, nearest first, up to a couple of blocks past its reach. */
    public static Access.Destination destination(ServerLevel level, BlockPos stake) {
        List<BlockPos> spots = new ArrayList<>();
        int r = Charring.RADIUS + 2;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                if (dx == 0 && dz == 0) continue;
                for (int dy = -2; dy <= Charring.RADIUS + 1; dy++) {
                    BlockPos c = stake.offset(dx, dy, dz);
                    if (Access.standable(level, c)) spots.add(c);
                }
            }
        }
        spots.sort(Comparator.comparingDouble(c -> c.distSqr(stake)));
        if (spots.size() > 48) spots = new ArrayList<>(spots.subList(0, 48));
        return spots.isEmpty() ? null : new Access.Destination(stake.immutable(), List.of(stake.immutable()), List.copyOf(spots));
    }

    /** What it gives: charcoal, and anything it has rules for. */
    public static List<String> goods(ServerLevel level, ConcordData data, BlockPos stake) {
        return Charge.goods(level, data, stake, CHARCOAL);
    }

    /** What it draws: the logs it's built of (none until it was first lit). */
    public static List<String> imports(ServerLevel level, ConcordData data, BlockPos stake) {
        return burn(level, data, stake).kinds();
    }

    // ---- its people and its screen ----

    public static String status(ServerLevel level, VillagerRecord v, BlockPos stake) {
        if (!stake.equals(Shifts.workingAt(level, v))) return "concord.collier.off_duty";
        String s = WorkPlan.status(v.id());
        return "concord.collier." + (s == null ? "waiting" : s);
    }

    public static dev.concord.network.StaffView.Worker worker(ServerLevel level, VillagerRecord v, BlockPos stake) {
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (ItemStack it : Logistics.carried(level, v)) counts.merge(Planting.id(it.getItem()), it.getCount(), Integer::sum);
        List<dev.concord.network.FarmViewPayload.Held> held = new ArrayList<>();
        counts.forEach((item, n) -> held.add(new dev.concord.network.FarmViewPayload.Held(item, n)));
        return new dev.concord.network.StaffView.Worker(v.name(),
                Techs.skill(v.worked(Professions.COLLIER.work().id())).name().toLowerCase(java.util.Locale.ROOT),
                status(level, v, stake), new dev.concord.network.FarmViewPayload.Hands(dev.concord.ConcordConfig.FARM_CARRY.get(), held));
    }

    public static dev.concord.network.ClampViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos stake) {
        long now = level.getGameTime();
        Charring.Clamp c = burn(level, data, stake);
        Charring.Scan scan = scan(level, stake);
        String state = state(level, data, stake);
        boolean burning = c.phase(now) == Charring.Phase.BURNING || c.phase(now) == Charring.Phase.COOLING || c.phase(now) == Charring.Phase.OUT;
        int charred = charred(level, data, stake).size(), missing = missing(level, data, stake).size();
        int logs = burning ? c.logs() : scan.charge().size();
        double tended = c.tended(now);
        int expect = burning ? Charring.yield(c.logs(), tended) : 0;
        List<BlockPos> leaks = new ArrayList<>();
        for (int[] o : scan.leaks()) leaks.add(stake.offset(o[0], o[1], o[2]));
        List<dev.concord.network.StaffView.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) if (Shifts.placesOf(data, v).contains(stake)) workers.add(worker(level, v, stake));
        return new dev.concord.network.ClampViewPayload(stake, Naming.place(level, stake), new dev.concord.network.ClampViewPayload.Body(state,
                new dev.concord.network.ClampViewPayload.Burn(c.progress(now) / (double) Charring.DAY, Charring.burnTicks(c.logs()) / (double) Charring.DAY,
                        Charring.COOL / (double) Charring.DAY, tended, expect),
                new dev.concord.network.ClampViewPayload.Charge(logs, charge(level, data, stake).size(), missing, charred, leaks),
                new dev.concord.network.StaffView.Staff(workers, Crew.ONE.wanted(level, data, stake))), Logistics.sharing(level, data, s, stake));
    }

    public static Optional<String> problem(ServerLevel level, ConcordData data, BlockPos stake) {
        String st = state(level, data, stake);
        return st.equals("open") || st.equals("no_charge") ? Optional.of(st) : Optional.empty();
    }

    /** What a clamp takes in and gives out (settlement/Freight): short of the first of its logs by the places still empty. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Clamps.imports(level, data, at);
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Clamps.goods(level, data, at);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            java.util.List<String> in = Clamps.imports(level, data, at);
            return in.isEmpty() ? java.util.Map.of() : java.util.Map.of(in.get(0), (double) missing(level, data, at).size());
        }
    };

    /** A clamp's charge, as a collier works it (settlement/Charge). */
    public static final Charge CHARGE = new Charge() {
        @Override
        public java.util.List<net.minecraft.core.BlockPos> ready(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return charred(level, data, at);
        }

        @Override
        public java.util.List<net.minecraft.world.item.ItemStack> take(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell, double ticks) {
            return open(level, data, s, at, cell, ticks);
        }

        @Override
        public java.util.List<net.minecraft.core.BlockPos> missing(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Clamps.missing(level, data, at);
        }

        @Override
        public boolean put(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at, net.minecraft.core.BlockPos cell) {
            return stack(level, data, s, at, cell);
        }

        @Override
        public String light(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            return Clamps.light(level, data, s, at);
        }

        @Override
        public Access.Destination destination(net.minecraft.server.level.ServerLevel level, net.minecraft.core.BlockPos at) {
            return Clamps.destination(level, at);
        }

        @Override
        public boolean burning(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return burn(level, data, at).phase(level.getGameTime()) == Charring.Phase.BURNING;
        }

        @Override
        public void watch(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, double ticks) {
            Clamps.watch(level, data, at, ticks);
        }

        /** Anywhere round the stack. */
        @Override
        public double reach() {
            return Charring.RADIUS + 3.5;
        }
    };
}
