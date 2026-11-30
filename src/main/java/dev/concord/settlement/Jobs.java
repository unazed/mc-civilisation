package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.gameevent.GameEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who works where, and the work itself. Study Desks (one worker each) and farms (one per so many
 * plots) staff themselves from villagers without a job, longest-serving first, desks first. Harvesting puts a crop's drops straight
 * into the stockpiles (all or nothing) and replants it from them.
 */
public final class Jobs {
    private Jobs() {
    }

    /** How many workers a farm with this many plots wants. */
    public static int wanted(int plots) {
        if (plots <= 0) return 0;
        return Math.max(1, (int) Math.ceil(plots / (double) ConcordConfig.FARM_PLOTS_PER_WORKER.get()));
    }

    public static List<VillagerRecord> workersOf(ConcordData data, Settlement s, BlockPos farm) {
        List<VillagerRecord> out = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (farm.equals(v.workplace())) out.add(v);
        }
        return out;
    }

    /** Called from Meals' periodic pass for a loaded settlement: staffing, then work for villagers without a body. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> want = new java.util.LinkedHashMap<>();
        for (BlockPos d : Research.desks(level, data, s)) want.put(d, 1);
        for (BlockPos f : Farms.farmsOf(level, data, s)) {
            want.put(f, wanted(Farms.plots(level, data, dim, f).size() - Farms.unreachable(level, data, f).size()));
        }
        List<VillagerRecord> villagers = data.villagersOf(s);
        // Drop jobs at farms that are gone, empty or overstaffed (newest workers go first).
        Map<BlockPos, Integer> kept = new HashMap<>();
        for (VillagerRecord v : villagers) {
            BlockPos w = v.workplace();
            if (w == null) continue;
            if (level.isLoaded(w) && !want.containsKey(w)) {
                quit(level, data, v, "workplace gone");
            } else if (want.containsKey(w)) {
                int n = kept.merge(w, 1, Integer::sum);
                if (n > want.get(w)) quit(level, data, v, "farm needs fewer workers");
            }
        }
        // Then fill open places, longest-serving first.
        for (VillagerRecord v : villagers) {
            if (v.workplace() != null) continue;
            for (Map.Entry<BlockPos, Integer> e : want.entrySet()) {
                if (kept.getOrDefault(e.getKey(), 0) < e.getValue()) {
                    kept.merge(e.getKey(), 1, Integer::sum);
                    data.setWorkplace(v, e.getKey());
                    DebugLog.log(level.getServer(), "jobs", v.name() + " now works the "
                            + (Research.isDesk(level, e.getKey()) ? "Study Desk" : "farm") + " at " + e.getKey().toShortString());
                    break;
                }
            }
        }
        if (level.isDay()) {
            for (VillagerRecord v : villagers) {
                if (v.workplace() != null && want.containsKey(v.workplace()) && Farms.isFarm(level, v.workplace())) {
                    data.addWorked(v, FARMER, 100);
                }
            }
        }
        simulate(level, data, s);
    }

    public static final String FARMER = "farmer";

    private static void quit(ServerLevel level, ConcordData data, VillagerRecord v, String why) {
        DebugLog.log(level.getServer(), "jobs", v.name() + " left their job at " + v.workplace().toShortString() + " (" + why + ")");
        data.setWorkplace(v, null);
    }

    /** Whether this worker tends their farm in person (a loaded, unstranded body). */
    public static boolean inPerson(ServerLevel level, VillagerRecord v) {
        if (v.entity() == null || Stranded.is(v.id())) return false;
        Entity e = level.getEntity(v.entity());
        return e != null && e.isAlive();
    }

    /** Workers without a body (or a stranded one) harvest a few ripe crops each pass, without walking. */
    private static void simulate(ServerLevel level, ConcordData data, Settlement s) {
        int each = ConcordConfig.FARM_SIMULATED_HARVESTS.get();
        if (each <= 0) return;
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> budget = new HashMap<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (v.workplace() != null && !inPerson(level, v)) budget.merge(v.workplace(), each, Integer::sum);
        }
        for (Map.Entry<BlockPos, Integer> e : budget.entrySet()) {
            BlockPos farm = e.getKey();
            if (!level.isLoaded(farm) || !Farms.isFarm(level, farm)) continue;
            Set<Long> bad = Farms.unreachable(level, data, farm);
            int n = e.getValue();
            boolean seeds = Planting.canPlant(level, data, s, farm);
            for (long p : Farms.plots(level, data, dim, farm)) {
                if (n <= 0) break;
                if (bad.contains(p)) continue;
                BlockPos plot = Farms.unpack(p);
                if (Farms.ripe(level, plot) && harvest(level, data, s, farm, plot, null).done()) n--;
                else if (seeds && Planting.empty(level, plot) && Planting.plant(level, data, s, farm, plot)) n--;
            }
        }
    }

    public enum Outcome { DONE, NOT_RIPE, NO_ROOM }

    /** How a harvest went, and the container that took the most of it (null unless DONE). */
    public record Result(Outcome outcome, BlockPos container) {
        static final Result NOT_RIPE = new Result(Outcome.NOT_RIPE, null), NO_ROOM = new Result(Outcome.NO_ROOM, null);

        public boolean done() {
            return outcome == Outcome.DONE;
        }
    }

    /**
     * Harvests the crop on a plot: its drops go into the stockpiles (all or nothing), and one seed
     * from them replants it. Nothing happens if the stockpiles wouldn't take everything.
     */
    /**
     * Harvests the crop on a plot: all its drops go into the stockpiles (all or nothing), then the
     * plot is replanted with whatever the farm's mix needs most, from the stockpiles.
     */
    public static Result harvest(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot, Entity by) {
        BlockPos pos = plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock crop) || !crop.isMaxAge(st)) return Result.NOT_RIPE;
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(st, level, pos, null));
        drops.removeIf(ItemStack::isEmpty);
        List<Stockpile> stockpiles = Meals.stockpiles(level, data, s);
        if (!Haul.fits(stockpiles, drops)) return Result.NO_ROOM;
        BlockPos container = Haul.store(stockpiles, drops);
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.levelEvent(2001, pos, Block.getId(st)); // break particles and sound
        level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(by, st));
        Planting.plant(level, data, s, farm, plot);
        return new Result(Outcome.DONE, container);
    }

    /** Whether one typical harvest of this crop would fit in the stockpiles right now. */
    public static boolean wouldFit(ServerLevel level, ConcordData data, Settlement s, BlockPos plot) {
        BlockPos pos = plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock crop)) return true;
        BlockState ripe = crop.getStateForAge(crop.getMaxAge());
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(ripe, level, pos, null));
        return Haul.fits(Meals.stockpiles(level, data, s), drops);
    }

    /**
     * Somewhere to stand by a stockpile container (one that took this round's harvest), for the
     * walk after a round. Null if it's no longer part of a working stockpile.
     */
    public static Access.Destination container(ServerLevel level, ConcordData data, Settlement s, BlockPos pos) {
        String dim = SettlementService.dimensionId(level);
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof StockpileBlock)) continue;
            if (c.distSqr(pos) > 64 * 64) continue;
            RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
            if (!room.ok()) continue;
            Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, c));
            long p = RoomScanner.pack(pos.getX(), pos.getY(), pos.getZ());
            if (working.contains(p) || RoomBoxes.lining(working).contains(p)) {
                return Access.destination(level, pos, List.of(pos), working);
            }
        }
        return null;
    }

    /** Somewhere to stand by the nearest stockpile controller, for the walk after a harvest round. */
    public static Access.Destination nearestStockpile(ServerLevel level, ConcordData data, Settlement s, BlockPos from) {
        String dim = SettlementService.dimensionId(level);
        Access.Destination best = null;
        double bestD = Double.MAX_VALUE;
        for (BlockPos c : data.controllersIn(dim)) {
            if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof StockpileBlock)) continue;
            if (!data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(c)).map(o -> o.id().equals(s.id())).orElse(false)) continue;
            double d = c.distSqr(from);
            if (d >= bestD) continue;
            RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
            if (!room.ok()) continue;
            Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, c));
            Access.Destination dest = Access.destination(level, c, List.of(c), working);
            if (dest != null) {
                best = dest;
                bestD = d;
            }
        }
        return best;
    }
}
