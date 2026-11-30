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

    public static List<VillagerRecord> workersOf(ConcordData data, Settlement s, BlockPos farm) {
        List<VillagerRecord> out = new ArrayList<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            if (Shifts.placesOf(data, v).contains(farm)) out.add(v);
        }
        return out;
    }

    /** Called from Meals' periodic pass for a loaded settlement: staffing, then work for villagers without a body. */
    /** A workplace's kind: farms (food) fill before desks on equal priority. */
    public static String kind(ServerLevel level, BlockPos pos) {
        return Research.isDesk(level, pos) ? "desk" : "farm";
    }

    /** The settlement's workplaces and how many each could use, before caps: farms, then desks. */
    public static Map<BlockPos, Integer> wants(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> want = new java.util.LinkedHashMap<>();
        for (BlockPos f : Farms.farmsOf(level, data, s)) {
            want.put(f, Labour.wanted(level, data, f));
        }
        for (BlockPos d : Research.desks(level, data, s)) want.put(d, 1);
        return want;
    }

    /** The settlement's workplaces and how many each is allowed (after its cap). */
    public static Map<BlockPos, Integer> demand(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> want = wants(level, data, s);
        want.replaceAll((pos, n) -> {
            int cap = data.cap(dim, pos);
            return cap < 0 ? n : Math.min(n, cap);
        });
        return want;
    }

    /** Called from Meals' periodic pass for a loaded settlement: allocation, then work for villagers without a body. */
    public static void tick(ServerLevel level, ConcordData data, Settlement s) {
        Map<BlockPos, Integer> want = allocate(level, data, s);
        for (VillagerRecord v : data.villagersOf(s)) {
            BlockPos w = Shifts.workingAt(level, v);
            if (w != null && want.containsKey(w) && Farms.isFarm(level, w)) {
                data.addWorked(v, FARMER, 100);
                Economy.farmWork(level.getServer(), s, v, w, 100);
            }
        }
        simulate(level, data, s);
    }

    /**
     * Staffing. Workplaces want their workers for a standard day each (worker-hours). Timetable
     * blocks of a set kind are placed first (ShiftAllocation); job allocation then fills what's
     * left with villagers whose timetable has a job block. Returns what each workplace is allowed.
     */
    public static Map<BlockPos, Integer> allocate(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> want = demand(level, data, s);
        List<VillagerRecord> villagers = data.villagersOf(s);
        double day = ConcordConfig.FATIGUE_BASELINE.get();
        Map<String, Double> covered = shifts(level, data, s, want, villagers, day);
        // Workplaces whose chunk isn't loaded can't be judged: their workers stay put and out of the allocation.
        List<dev.concord.sim.JobAllocation.Workplace> places = new ArrayList<>();
        for (Map.Entry<BlockPos, Integer> e : want.entrySet()) {
            String kind = kind(level, e.getKey());
            String key = String.valueOf(e.getKey().asLong());
            int openings = dev.concord.sim.ShiftAllocation.openings(e.getValue() * day, covered.getOrDefault(key, 0.0), day);
            places.add(new dev.concord.sim.JobAllocation.Workplace(key, openings,
                    data.priority(dim, e.getKey()), kind.equals("farm") ? 0 : 1, kind.equals("farm") ? FARMER : Research.SCHOLAR));
        }
        List<dev.concord.sim.JobAllocation.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : villagers) {
            BlockPos w = v.workplace();
            if (!Shifts.of(data, v).hasJob()) {
                // No job block in their timetable: no job to hold.
                if (w != null) {
                    data.setWorkplace(v, null);
                    data.setPinned(v, false);
                }
                continue;
            }
            if (w != null && !level.isLoaded(w)) continue;
            workers.add(new dev.concord.sim.JobAllocation.Worker(v.id().toString(), v.arrivedGameTime(),
                    Map.of(FARMER, v.worked(FARMER), Research.SCHOLAR, v.worked(Research.SCHOLAR)),
                    w == null ? null : String.valueOf(w.asLong()), v.pinned() && w != null && want.containsKey(w)));
        }
        Map<String, String> result = dev.concord.sim.JobAllocation.allocate(places, workers);
        for (VillagerRecord v : villagers) {
            if (!result.containsKey(v.id().toString())) continue;
            String key = result.get(v.id().toString());
            BlockPos next = key == null ? null : BlockPos.of(Long.parseLong(key));
            if (java.util.Objects.equals(next, v.workplace())) continue;
            if (v.workplace() != null) {
                DebugLog.log(level.getServer(), "jobs", v.name() + " left the " + kind(level, v.workplace()) + " at " + v.workplace().toShortString());
            }
            if (next == null && v.pinned()) data.setPinned(v, false); // their workplace is gone
            data.setWorkplace(v, next);
            if (next != null) {
                DebugLog.log(level.getServer(), "jobs", v.name() + " now works the " + kind(level, next) + " at " + next.toShortString());
            }
        }
        return want;
    }

    /** Places villagers' farm and study blocks. Returns the worker-hours placed at each workplace (by key). */
    private static Map<String, Double> shifts(ServerLevel level, ConcordData data, Settlement s, Map<BlockPos, Integer> want,
                                              List<VillagerRecord> villagers, double day) {
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.sim.ShiftAllocation.Place> places = new ArrayList<>();
        for (Map.Entry<BlockPos, Integer> e : want.entrySet()) {
            String kind = Shifts.kind(level, e.getKey());
            boolean desk = kind.equals(dev.concord.sim.Timetables.STUDY);
            places.add(new dev.concord.sim.ShiftAllocation.Place(String.valueOf(e.getKey().asLong()), kind,
                    data.priority(dim, e.getKey()), desk ? 1 : 0, e.getValue() * day, desk ? 1 : 0, ConcordConfig.window(kind)));
        }
        List<dev.concord.sim.ShiftAllocation.Shift> shifts = new ArrayList<>();
        Map<String, VillagerRecord> byId = new HashMap<>();
        for (VillagerRecord v : villagers) {
            byId.put(v.id().toString(), v);
            List<dev.concord.sim.Timetables.Block> blocks = Shifts.of(data, v).blocks();
            for (int i = 0; i < blocks.size(); i++) {
                dev.concord.sim.Timetables.Block b = blocks.get(i);
                if (b.kind().equals(dev.concord.sim.Timetables.JOB)) continue;
                BlockPos was = v.shiftPlace(i);
                shifts.add(new dev.concord.sim.ShiftAllocation.Shift(v.id().toString(), i, b.kind(), b.mask(), v.arrivedGameTime(),
                        was == null ? null : String.valueOf(was.asLong())));
            }
        }
        dev.concord.sim.ShiftAllocation.Result r = dev.concord.sim.ShiftAllocation.assign(places, shifts);
        Map<VillagerRecord, Map<Integer, BlockPos>> next = new HashMap<>();
        for (VillagerRecord v : villagers) next.put(v, new HashMap<>());
        for (dev.concord.sim.ShiftAllocation.Shift sh : shifts) {
            String key = r.placed().get(sh.id());
            if (key != null) next.get(byId.get(sh.worker())).put(sh.block(), BlockPos.of(Long.parseLong(key)));
        }
        next.forEach(data::setShiftPlaces);
        return r.covered();
    }

    /** The settlement's workplaces for the admin menu. */
    public static List<dev.concord.network.AdminSnapshotPayload.WorkplaceView> view(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.network.AdminSnapshotPayload.WorkplaceView> out = new ArrayList<>();
        List<VillagerRecord> villagers = data.villagersOf(s);
        for (Map.Entry<BlockPos, Integer> e : wants(level, data, s).entrySet()) {
            BlockPos pos = e.getKey();
            List<String> names = new ArrayList<>();
            for (VillagerRecord v : villagers) if (pos.equals(v.workplace()) && v.pinned()) names.add(v.name());
            for (VillagerRecord v : villagers) if (pos.equals(v.workplace()) && !v.pinned()) names.add(v.name());
            for (VillagerRecord v : villagers) {
                if (!pos.equals(v.workplace()) && Shifts.placesOf(data, v).contains(pos)) names.add(v.name());
            }
            out.add(new dev.concord.network.AdminSnapshotPayload.WorkplaceView(pos, kind(level, pos), e.getValue(),
                    data.cap(dim, pos), data.priority(dim, pos), names));
        }
        return out;
    }

    /**
     * A change from the admin menu's Jobs or People page. Actions: "priority:N", "cap+", "cap-"
     * (on pos); "pin", "unpin" (on the villager at their workplace); "assign" (the villager to pos, pinned).
     */
    public static void act(net.minecraft.server.level.ServerPlayer player, java.util.UUID settlement, BlockPos pos,
                           java.util.UUID villager, String action) {
        ServerLevel level = player.serverLevel();
        ConcordData data = ConcordData.get(level.getServer());
        Settlement s = data.settlement(settlement).orElse(null);
        if (s == null || !s.dimension().equals(SettlementService.dimensionId(level))
                || !data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(false)) return;
        String dim = s.dimension();
        Map<BlockPos, Integer> wants = wants(level, data, s);
        VillagerRecord v = data.villager(villager).filter(r -> r.settlementId().equals(s.id())).orElse(null);
        if (action.startsWith("priority:") && wants.containsKey(pos)) {
            int p = Math.max(dev.concord.sim.JobAllocation.LOW, Math.min(dev.concord.sim.JobAllocation.HIGH,
                    Integer.parseInt(action.substring(9))));
            data.setWorkplaceSettings(dim, pos, p, data.cap(dim, pos));
        } else if ((action.equals("cap+") || action.equals("cap-")) && wants.containsKey(pos)) {
            int want = wants.get(pos), cap = data.cap(dim, pos);
            int next;
            if (action.equals("cap-")) next = Math.max(0, (cap < 0 ? want : Math.min(cap, want)) - 1);
            else next = cap < 0 || cap + 1 >= want ? -1 : cap + 1;
            data.setWorkplaceSettings(dim, pos, data.priority(dim, pos), next);
        } else if (v != null && (action.equals("pin") || action.equals("unpin"))) {
            data.setPinned(v, action.equals("pin") && v.workplace() != null);
        } else if (v != null && action.equals("assign") && wants.containsKey(pos) && Shifts.of(data, v).hasJob()) {
            data.setWorkplace(v, pos);
            data.setPinned(v, true);
        } else {
            return;
        }
        allocate(level, data, s);
    }

    public static final String FARMER = "farmer";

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
        Map<BlockPos, Double> budget = new HashMap<>();
        for (VillagerRecord v : data.villagersOf(s)) {
            BlockPos w = Shifts.workingAt(level, v);
            if (w != null && !inPerson(level, v)) budget.merge(w, each * Productivity.multiplier(v), Double::sum);
        }
        for (Map.Entry<BlockPos, Double> e : budget.entrySet()) {
            BlockPos farm = e.getKey();
            if (!level.isLoaded(farm) || !Farms.isFarm(level, farm)) continue;
            Set<Long> bad = Farms.unreachable(level, data, farm);
            int n = (int) Math.round(e.getValue());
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
        Economy.harvested(level.getServer(), s, farm, st, drops.stream().map(ItemStack::copy).toList());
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
