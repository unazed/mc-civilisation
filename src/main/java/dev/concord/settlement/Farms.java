package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.room.Box;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BeetrootBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.pathfinder.Path;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Farms: open-air structures with a range boundary instead of a structural one. Their working
 * space is the tilled farmland (plots) inside the saved boxes and within range of the controller,
 * and every plot must be walkable-to from the top of the controller. Crops sit on top of plots.
 */
public final class Farms {
    /**
     * How long a farm's reach check is trusted (5 min). Blocks placed or broken near a farm make it
     * stale sooner ({@link #touched}); a new working boundary and opening its screen drop it ({@link #forget}).
     */
    private static final long FRESH_TICKS = 6000;
    /** Spots tried per plot when looking for a path (nearest first); keeps a bad farm's check bounded. */
    private static final int SPOTS_TRIED = 3;

    private Farms() {
    }

    public static boolean isFarm(Level level, BlockPos pos) {
        return dev.concord.structure.StructureKinds.ofController(level.getBlockState(pos).getBlock()) == dev.concord.structure.StructureKinds.FARM;
    }

    /** The range boundary: the box a farm's working boundary must stay inside. */
    public static Box range(BlockPos c) {
        int r = ConcordConfig.FARM_RANGE.get(), v = ConcordConfig.FARM_RANGE_VERTICAL.get();
        return new Box(c.getX() - r, c.getY() - v, c.getZ() - r, c.getX() + r, c.getY() + v, c.getZ() + r);
    }

    /**
     * A plot: tilled farmland, mud under a block of water where something's sown in water (Paddies),
     * or the ground under a plant that stands from harvest to harvest (Standing: cane, a berry bush).
     */
    public static boolean isPlot(BlockGetter level, BlockPos pos) {
        return level.getBlockState(pos).getBlock() instanceof FarmBlock || Paddies.is(level, pos) || Standing.is(level, pos);
    }

    /** Whether a column is on the farm's claim (always, for a farm on none): its range is clipped to it. */
    public static java.util.function.LongPredicate claim(Level level, BlockPos controller) {
        java.util.function.LongPredicate c = level instanceof ServerLevel sl ? RoomCheck.claim(sl, controller) : null;
        return c != null ? c : chunk -> true;
    }

    /** Every plot in range and on the farm's claim (loaded chunks only): what the marking tool may include. */
    public static Set<Long> space(Level level, BlockPos controller) {
        Box r = range(controller);
        java.util.function.LongPredicate claimed = claim(level, controller);
        Set<Long> out = new HashSet<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = r.minX(); x <= r.maxX(); x++) {
            for (int z = r.minZ(); z <= r.maxZ(); z++) {
                if (!level.isLoaded(p.set(x, controller.getY(), z)) || !claimed.test(ChunkPos.asLong(x >> 4, z >> 4))) continue;
                for (int y = r.minY(); y <= r.maxY(); y++) {
                    if (isPlot(level, p.set(x, y, z))) out.add(RoomScanner.pack(x, y, z));
                }
            }
        }
        return out;
    }

    /** The plots a farm works: farmland inside its saved boxes, its range and its claim. */
    public static Set<Long> plots(Level level, ConcordData data, String dim, BlockPos controller) {
        Box r = range(controller);
        java.util.function.LongPredicate claimed = claim(level, controller);
        Set<Long> out = new HashSet<>();
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (Box b : data.marks(dim, controller)) {
            for (int x = Math.max(b.minX(), r.minX()); x <= Math.min(b.maxX(), r.maxX()); x++) {
                for (int z = Math.max(b.minZ(), r.minZ()); z <= Math.min(b.maxZ(), r.maxZ()); z++) {
                    if (!claimed.test(ChunkPos.asLong(x >> 4, z >> 4))) continue;
                    for (int y = Math.max(b.minY(), r.minY()); y <= Math.min(b.maxY(), r.maxY()); y++) {
                        if (level.isLoaded(p.set(x, y, z)) && isPlot(level, p)) out.add(RoomScanner.pack(x, y, z));
                    }
                }
            }
        }
        return out;
    }

    public static BlockPos unpack(long p) {
        return new BlockPos(RoomScanner.unpackX(p), RoomScanner.unpackY(p), RoomScanner.unpackZ(p));
    }

    /** The farm controllers in a settlement's claims (with a saved working boundary), loaded ones only. */
    public static List<BlockPos> farmsOf(ServerLevel level, ConcordData data, Settlement s) {
        return Structures.of(level, data, s, dev.concord.structure.StructureKinds.FARM);
    }

    // ---- access ----

    /**
     * Where to stand to tend the crop on a plot: on the plot itself (crops don't block), or beside
     * it, level with the crop or one lower (a terrace edge).
     */
    public static Access.Destination destination(Level level, BlockPos plot) {
        BlockPos crop = plot.above();
        BlockPos surface = Standing.surface(level, plot);
        if (surface != null) {
            // A column standing in deep water (kelp) is worked from the top of the water over it, or the bank beside that.
            List<BlockPos> spots = new ArrayList<>();
            if (passable(level, surface)) spots.add(surface);
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos beside = surface.relative(d);
                if (!level.getFluidState(beside).isEmpty() ? passable(level, beside) : Access.standable(level, beside)) spots.add(beside);
                if (Access.standable(level, beside.above())) spots.add(beside.above());
            }
            return spots.isEmpty() ? null : new Access.Destination(plot.immutable(), List.of(surface), spots);
        }
        List<BlockPos> spots = new ArrayList<>();
        if (passable(level, crop)) spots.add(crop);
        for (Direction d : Direction.Plane.HORIZONTAL) {
            BlockPos level0 = crop.relative(d);
            if (isPlot(level, level0.below()) ? passable(level, level0) : Access.standable(level, level0)) spots.add(level0);
            BlockPos lower = plot.relative(d);
            if (Access.standable(level, lower)) spots.add(lower);
        }
        return spots.isEmpty() ? null : new Access.Destination(plot.immutable(), List.of(plot.immutable(), crop.immutable()), spots);
    }

    /** Nothing in the way of standing there, and nothing that hurts (a berry bush is worked from beside it). */
    private static boolean passable(Level level, BlockPos c) {
        return level.getBlockState(c).getCollisionShape(level, c).isEmpty()
                && level.getBlockState(c.above()).getCollisionShape(level, c.above()).isEmpty()
                && !(level.getBlockState(c).getBlock() instanceof net.minecraft.world.level.block.SweetBerryBushBlock);
    }

    /** Where a farm's reach checks start: on top of the controller block. */
    public static BlockPos start(BlockPos controller) {
        return controller.above();
    }

    /** Plots whose spots one search looks for together: few enough that the search, which weighs every target at each step, stays cheap. */
    private static final int BATCH = 16;

    /**
     * Plots that can't be walked to from the top of the controller. One stand-in villager plans
     * the paths; every cell a found path crosses counts as reached, so most plots need no path of
     * their own. The nearest plots not reached yet are looked for together, a batch at a time, so a
     * search that fails (one that can't get there costs the whole node budget) answers for the
     * whole batch at once rather than for one spot of one plot.
     */
    public static Set<Long> findUnreachable(ServerLevel level, BlockPos controller, Set<Long> plots) {
        return findUnreachable(level, controller, plots, Farms::destination);
    }

    /** As above for places with their own stand spots (a lodge's stands). */
    public static Set<Long> findUnreachable(ServerLevel level, BlockPos controller, Set<Long> plots,
                                            java.util.function.BiFunction<Level, BlockPos, Access.Destination> destinationOf) {
        Search s = search(level, controller, plots, destinationOf);
        while (!s.step()) {
            // a batch at a time until every plot is answered
        }
        return s.bad();
    }

    /** Every tick (TickSchedule): a farm's or lodge's reach check under way carries on a little. */
    public static void reachChecks(ServerLevel level) {
        Reaches.tick(level);
    }

    /** A reach check set up to be done a search at a time (Reaches spreads one over ticks). */
    public static Search search(ServerLevel level, BlockPos controller, Set<Long> plots,
                                java.util.function.BiFunction<Level, BlockPos, Access.Destination> destinationOf) {
        Search s = new Search();
        if (plots.isEmpty()) return s;
        BlockPos top = start(controller);
        if (!passable(level, top)) {
            s.bad.addAll(plots);
            return s;
        }
        s.probe = Access.probe(level, top.getX() + 0.5, top.getY(), top.getZ() + 0.5);
        if (s.probe == null) return s;
        s.reached.add(top);
        // Nearest plots first, so the paths found cover the far ones on the way.
        List<Long> order = new ArrayList<>(plots);
        order.sort(Comparator.comparingDouble(p -> unpack(p).distSqr(top)));
        for (long p : order) {
            Access.Destination d = destinationOf.apply(level, unpack(p));
            if (d == null) {
                s.bad.add(p);
                continue;
            }
            List<BlockPos> spots = new ArrayList<>(d.spots());
            spots.sort(Comparator.comparingDouble(c -> c.distSqr(top)));
            s.spotsOf.put(p, spots);
        }
        s.left.addAll(s.spotsOf.keySet());
        return s;
    }

    /** A reach check under way: its stand-in (its own, kept at the start), what its paths crossed, and the plots still to answer. */
    public static final class Search {
        private PathfinderMob probe;
        private final Set<BlockPos> reached = new HashSet<>();
        private final Map<Long, List<BlockPos>> spotsOf = new LinkedHashMap<>();
        private final List<Long> left = new ArrayList<>();
        private final Set<Long> bad = new HashSet<>();

        /** The search under way and the plots it's for. */
        private SlicedSearch now;
        private List<Long> batch;

        /** One search more, whole. */
        public boolean step() {
            boolean done = step(Long.MAX_VALUE);
            while (!done && now != null) done = step(Long.MAX_VALUE);
            return done;
        }

        /**
         * Carries on for about this long: the search under way, or a new one for the nearest BATCH plots
         * not reached yet. True once every plot is answered.
         */
        public boolean step(long nanos) {
            if (now == null) {
                left.removeIf(p -> spotsOf.get(p).stream().anyMatch(reached::contains));
                if (left.isEmpty() || probe == null) return true;
                batch = new ArrayList<>(left.subList(0, Math.min(BATCH, left.size())));
                Set<BlockPos> targets = new HashSet<>();
                for (long p : batch) {
                    List<BlockPos> spots = spotsOf.get(p);
                    targets.addAll(spots.subList(0, Math.min(SPOTS_TRIED, spots.size())));
                }
                now = new SlicedSearch(probe, targets);
            }
            if (!now.step(nanos)) return false;
            Path path = now.path();
            now = null;
            if (path != null && path.canReach()) {
                for (int n = 0; n < path.getNodeCount(); n++) reached.add(path.getNode(n).asBlockPos());
                reached.add(path.getTarget()); // the spot got to: its plot is done, so every round gets somewhere
            } else {
                bad.addAll(batch); // none of their spots can be got to
                left.removeAll(batch);
            }
            left.removeIf(p -> spotsOf.get(p).stream().anyMatch(reached::contains));
            return left.isEmpty();
        }

        /** The plots found unreachable (all of them once it's done). */
        public Set<Long> bad() {
            return bad;
        }
    }

    private static final Reaches REACH = new Reaches("Farm", FRESH_TICKS,
            (level, data, c) -> plots(level, data, SettlementService.dimensionId(level), c), Farms::destination);

    /** The last reach check's unreachable plots (checked again when stale, a few searches a tick: Reaches). */
    public static Set<Long> unreachable(ServerLevel level, ConcordData data, BlockPos controller) {
        return REACH.unreachable(level, data, controller);
    }

    /** Drops a cached answer (after the working boundary changes). */
    public static void forget(ServerLevel level, BlockPos controller) {
        REACH.forget(level, controller);
    }

    /** Blocks beyond a farm's range that still count as near it: a path to a plot can go round outside. */
    private static final int TOUCH_MARGIN = 8;

    /**
     * A block was placed or broken (by a player): farms near it check their reach again when next
     * asked. Crops come and go all the time and never block a path, so they're left out.
     */
    public static void touched(ServerLevel level, BlockPos pos, BlockState state) {
        if (state.getBlock() instanceof CropBlock) return;
        REACH.touched(level, pos);
    }

    static boolean near(BlockPos controller, BlockPos pos) {
        Box r = range(controller);
        int m = TOUCH_MARGIN;
        return pos.getX() >= r.minX() - m && pos.getX() <= r.maxX() + m && pos.getY() >= r.minY() - m && pos.getY() <= r.maxY() + m
                && pos.getZ() >= r.minZ() - m && pos.getZ() <= r.maxZ() + m;
    }

    // ---- crops ----

    /** The crop growing on a plot, if any. */
    public static Optional<CropBlock> crop(Level level, BlockPos plot) {
        return level.getBlockState(plot.above()).getBlock() instanceof CropBlock c ? Optional.of(c) : Optional.empty();
    }

    public static boolean ripe(Level level, BlockPos plot) {
        BlockState st = level.getBlockState(plot.above());
        return st.getBlock() instanceof CropBlock c && c.isMaxAge(st) || Paddies.ripe(level, plot) || Standing.ripe(level, plot);
    }

    /**
     * Expected game ticks until the crop on a plot is ripe, from vanilla's growth rule: each random
     * tick grows it one stage with chance 1 / (⌊25 / speed⌋ + 1). -1 if it can't grow (too dark).
     */
    public static long ticksToRipe(ServerLevel level, BlockPos plot) {
        BlockPos pos = Paddies.is(level, plot) ? Paddies.top(plot) : plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock c)) return -1;
        int left = c.getMaxAge() - c.getAge(st);
        if (left <= 0) return 0;
        if (level.getRawBrightness(pos, 0) < 9) return -1;
        int rts = level.getGameRules().getInt(GameRules.RULE_RANDOMTICKING);
        if (rts <= 0) return -1;
        double perStage = ((int) (25f / growthSpeed(c, level, pos)) + 1) * 4096.0 / rts;
        if (c instanceof BeetrootBlock) perStage *= 1.5; // beetroot skips a third of its growth ticks
        // A settlement's plot grows by its soil's water (as wet as it is now).
        BlockState soil = level.getBlockState(plot);
        if (soil.getBlock() instanceof FarmBlock && Soils.ours(level, plot)) perStage /= Soils.growth(soil);
        return Math.round(perStage * left);
    }

    /** Vanilla's crop growth speed (CropBlock#getGrowthSpeed): wet farmland and neat rows help. */
    static float growthSpeed(Block block, BlockGetter level, BlockPos pos) {
        float f = soil(level, pos);
        boolean ew = level.getBlockState(pos.west()).is(block) || level.getBlockState(pos.east()).is(block);
        boolean ns = level.getBlockState(pos.north()).is(block) || level.getBlockState(pos.south()).is(block);
        if (ew && ns) {
            f /= 2f;
        } else if (level.getBlockState(pos.west().north()).is(block) || level.getBlockState(pos.east().north()).is(block)
                || level.getBlockState(pos.east().south()).is(block) || level.getBlockState(pos.west().south()).is(block)) {
            f /= 2f;
        }
        return f;
    }

    /** The growth speed the farmland under and around a crop at pos gives it, before the row penalty. */
    public static float soil(BlockGetter level, BlockPos pos) {
        float f = 1f;
        BlockPos below = pos.below();
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                float g = 0f;
                BlockState st = level.getBlockState(below.offset(i, 0, j));
                if (st.is(Blocks.FARMLAND)) {
                    g = st.getValue(FarmBlock.MOISTURE) > 0 ? 3f : 1f;
                }
                if (i != 0 || j != 0) g /= 4f;
                f += g;
            }
        }
        return f;
    }

    /** Groups plots into fields: plots touching sideways, or one step up or down (terraces). */
    public static List<List<Long>> fields(Set<Long> plots) {
        Set<Long> left = new HashSet<>(plots);
        List<List<Long>> out = new ArrayList<>();
        List<Long> order = new ArrayList<>(plots);
        order.sort(Comparator.naturalOrder());
        for (long seed : order) {
            if (!left.remove(seed)) continue;
            List<Long> field = new ArrayList<>();
            ArrayDeque<Long> queue = new ArrayDeque<>();
            queue.add(seed);
            while (!queue.isEmpty()) {
                long p = queue.poll();
                field.add(p);
                int x = RoomScanner.unpackX(p), y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p);
                for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                    for (int dy = -1; dy <= 1; dy++) {
                        long n = RoomScanner.pack(x + d[0], y + dy, z + d[1]);
                        if (left.remove(n)) queue.add(n);
                    }
                }
            }
            out.add(field);
        }
        out.sort(Comparator.comparingInt((List<Long> f) -> -f.size()));
        return out;
    }

    /** What a farm takes in and gives out (settlement/Freight): what's in its mix to plant, kept for itself where structures supply themselves. */
    public static final Freight FREIGHT = new Freight() {
        @Override
        public java.util.List<String> imports(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            java.util.List<String> out = new java.util.ArrayList<>();
            Planting.mix(level, data, at).forEach((seed, pct) -> {
                if (pct > 0) out.add(seed);
            });
            return out;
        }

        @Override
        public String importOf(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, String item) {
            return Planting.isSeed(item) ? item : null;
        }

        @Override
        public java.util.List<String> goods(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at) {
            return Logistics.farmGoods(level, data, at);
        }

        @Override
        public java.util.Map<String, Double> wants(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, dev.concord.data.Settlement s, net.minecraft.core.BlockPos at) {
            java.util.Map<String, Double> out = new java.util.HashMap<>();
            Planting.wanted(level, data, at, new java.util.HashSet<>(Planting.mix(level, data, at).keySet())).forEach((seed, n) -> out.put(seed, (double) n));
            return out;
        }

        @Override
        public boolean sows() {
            return true;
        }

        @Override
        public boolean plants(String good) {
            return Planting.isSeed(good);
        }

        @Override
        public java.util.Map<String, Long> planted(java.util.List<net.minecraft.world.item.ItemStack> load) {
            return Planting.seedsIn(load);
        }

        @Override
        public java.util.Map<String, Long> seeds(net.minecraft.server.level.ServerLevel level, dev.concord.data.ConcordData data, net.minecraft.core.BlockPos at, java.util.Set<String> have) {
            return Planting.wanted(level, data, at, have);
        }
    };
}
