package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.StockpileBlock;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.debug.DebugLog;
import dev.concord.room.RoomBoxes;
import dev.concord.room.RoomScanner;
import dev.concord.sim.Professions;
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

    /** The profession a workplace is worked by: what its structure is (anything else counts as a farm). */
    public static Professions.Profession professionAt(ServerLevel level, BlockPos pos) {
        if (Research.isDesk(level, pos)) return Professions.SCHOLAR;
        if (Bakehouses.isBakehouse(level, pos)) return Professions.BAKER;
        return Professions.FARMER;
    }

    /** A workplace's kind (its profession's workplace: farm, bakehouse, desk). */
    public static String kind(ServerLevel level, BlockPos pos) {
        return professionAt(level, pos).workplace();
    }

    /** Each settlement's workplaces and their professions as of its last pass, for checks that have no level to look with. */
    private static final Map<java.util.UUID, Map<BlockPos, Professions.Profession>> KNOWN = new java.util.concurrent.ConcurrentHashMap<>();

    /** The profession of one of a settlement's workplaces at its last pass, or null. */
    public static Professions.Profession known(java.util.UUID settlement, BlockPos pos) {
        return pos == null ? null : KNOWN.getOrDefault(settlement, Map.of()).get(pos);
    }

    /** The settlement's workplaces and how many each could use, before caps: farms, then desks. */
    public static Map<BlockPos, Integer> wants(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        Map<BlockPos, Integer> want = new java.util.LinkedHashMap<>();
        for (BlockPos f : Farms.farmsOf(level, data, s)) {
            want.put(f, Labour.wanted(level, data, f));
        }
        for (BlockPos b : Bakehouses.bakehousesOf(level, data, s)) {
            int n = Bakehouses.wanted(level, b);
            if (n > 0) want.put(b, n);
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
        Map<BlockPos, Professions.Profession> known = new HashMap<>();
        for (BlockPos p : want.keySet()) known.put(p.immutable(), professionAt(level, p));
        KNOWN.put(s.id(), known);
        for (VillagerRecord v : data.villagersOf(s)) {
            BlockPos w = Shifts.workingAt(level, v);
            if (w != null && want.containsKey(w) && Farms.isFarm(level, w)) {
                Productivity.worked(level, data, v, Professions.FARMER, 100);
                Economy.farmWork(level.getServer(), s, v, w, 100);
            }
        }
        simulate(level, data, s);
        Bakehouses.tick(level, data, s);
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
            Professions.Profession p = professionAt(level, e.getKey());
            String key = String.valueOf(e.getKey().asLong());
            int openings = dev.concord.sim.ShiftAllocation.openings(e.getValue() * day, covered.getOrDefault(key, 0.0), day);
            places.add(new dev.concord.sim.JobAllocation.Workplace(key, openings, data.priority(dim, e.getKey()), p.tie(), p.id()));
        }
        List<dev.concord.sim.JobAllocation.Worker> workers = new ArrayList<>();
        for (VillagerRecord v : villagers) {
            BlockPos w = v.workplace();
            if (!Shifts.week(data, v).hasJob()) {
                // No job block in their week: no job to hold.
                if (w != null) {
                    data.setWorkplace(v, null);
                    data.setPinned(v, false);
                }
                continue;
            }
            if (w != null && !level.isLoaded(w)) continue;
            Map<String, Long> worked = new HashMap<>();
            for (Professions.Profession p : Professions.ALL) worked.put(p.id(), v.worked(p.id()));
            workers.add(new dev.concord.sim.JobAllocation.Worker(v.id().toString(), v.arrivedGameTime(), worked,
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

    /**
     * Places villagers' farm, bake and study blocks, each day of the week by itself (a block stays
     * where it was that day last week). Returns the worker-hours a day placed at each workplace (by
     * key), averaged over the week, so the jobs left to fill don't change as the days turn.
     */
    private static Map<String, Double> shifts(ServerLevel level, ConcordData data, Settlement s, Map<BlockPos, Integer> want,
                                              List<VillagerRecord> villagers, double day) {
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.sim.ShiftAllocation.Place> places = new ArrayList<>();
        for (Map.Entry<BlockPos, Integer> e : want.entrySet()) {
            Professions.Profession p = professionAt(level, e.getKey());
            places.add(new dev.concord.sim.ShiftAllocation.Place(String.valueOf(e.getKey().asLong()), p.block(),
                    data.priority(dim, e.getKey()), p.tie(), e.getValue() * day, p.seated() ? e.getValue() : 0, ConcordConfig.window(p)));
        }
        Map<String, VillagerRecord> byId = new HashMap<>();
        Map<VillagerRecord, dev.concord.sim.Timetables.Week> weeks = new HashMap<>();
        Map<VillagerRecord, Map<Integer, BlockPos>> next = new HashMap<>();
        for (VillagerRecord v : villagers) {
            byId.put(v.id().toString(), v);
            weeks.put(v, Shifts.week(data, v));
            next.put(v, new HashMap<>());
        }
        Map<String, Double> covered = new HashMap<>();
        for (int d = 0; d < dev.concord.sim.Timetables.DAYS; d++) {
            List<dev.concord.sim.ShiftAllocation.Shift> shifts = new ArrayList<>();
            for (VillagerRecord v : villagers) {
                dev.concord.sim.Timetables.Timetable tt = weeks.get(v).day(d);
                List<dev.concord.sim.Timetables.Block> blocks = tt.blocks();
                for (int i = 0; i < blocks.size(); i++) {
                    dev.concord.sim.Timetables.Block b = blocks.get(i);
                    if (b.kind().equals(dev.concord.sim.Timetables.JOB)) continue;
                    int slot = dev.concord.sim.Timetables.slot(d, i);
                    BlockPos was = v.shiftPlace(slot);
                    shifts.add(new dev.concord.sim.ShiftAllocation.Shift(v.id().toString(), slot, b.kind(), tt.work(b), v.arrivedGameTime(),
                            was == null ? null : String.valueOf(was.asLong())));
                }
            }
            dev.concord.sim.ShiftAllocation.Result r = dev.concord.sim.ShiftAllocation.assign(places, shifts);
            for (dev.concord.sim.ShiftAllocation.Shift sh : shifts) {
                String key = r.placed().get(sh.id());
                if (key != null) next.get(byId.get(sh.worker())).put(sh.block(), BlockPos.of(Long.parseLong(key)));
            }
            r.covered().forEach((k, h) -> covered.merge(k, h / dev.concord.sim.Timetables.DAYS, Double::sum));
        }
        next.forEach(data::setShiftPlaces);
        return covered;
    }

    /** The settlement's workplaces for the admin menu. */
    public static List<dev.concord.network.AdminSnapshotPayload.WorkplaceView> view(ServerLevel level, ConcordData data, Settlement s) {
        String dim = SettlementService.dimensionId(level);
        List<dev.concord.network.AdminSnapshotPayload.WorkplaceView> out = new ArrayList<>();
        List<VillagerRecord> villagers = data.villagersOf(s);
        for (Map.Entry<BlockPos, Integer> e : wants(level, data, s).entrySet()) {
            BlockPos pos = e.getKey();
            List<String> names = new ArrayList<>();
            List<Double> days = new ArrayList<>();
            double day = ConcordConfig.FATIGUE_BASELINE.get();
            List<VillagerRecord> on = new ArrayList<>();
            for (VillagerRecord v : villagers) if (pos.equals(v.workplace()) && v.pinned()) on.add(v);
            for (VillagerRecord v : villagers) if (pos.equals(v.workplace()) && !v.pinned()) on.add(v);
            for (VillagerRecord v : villagers) {
                if (!pos.equals(v.workplace()) && Shifts.placesOf(data, v).contains(pos)) on.add(v);
            }
            for (VillagerRecord v : on) {
                names.add(v.name());
                days.add(Shifts.hoursAt(level, data, v, pos) / day);
            }
            out.add(new dev.concord.network.AdminSnapshotPayload.WorkplaceView(pos, kind(level, pos), e.getValue(),
                    data.cap(dim, pos), data.priority(dim, pos), new dev.concord.network.AdminSnapshotPayload.Staffed(names, days)));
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
        } else if (v != null && action.equals("assign") && wants.containsKey(pos) && Shifts.week(data, v).hasJob()) {
            data.setWorkplace(v, pos);
            data.setPinned(v, true);
        } else {
            return;
        }
        allocate(level, data, s);
    }


    /** Whether this worker tends their farm in person (a loaded, unstranded body). */
    public static boolean inPerson(ServerLevel level, VillagerRecord v) {
        if (v.entity() == null || Stranded.is(v.id())) return false;
        Entity e = level.getEntity(v.entity());
        return e != null && e.isAlive();
    }

    /** Work time a farm's bodiless workers have left over from earlier passes (ticks). */
    private static final Map<BlockPos, Double> LEFT = new HashMap<>();

    /**
     * Workers without a body (or a stranded one) work their farm as time: each pass gives them its
     * ticks, less the share of their shift today's walking to the Hall takes (Walking), scaled by
     * productivity. A harvest takes 100 ÷ simulatedHarvests ticks plus carrying its items to the
     * stockpile (their hauling time an item); sowing takes the harvest time. Time left over carries on.
     */
    private static void simulate(ServerLevel level, ConcordData data, Settlement s) {
        int each = ConcordConfig.FARM_SIMULATED_HARVESTS.get();
        if (each <= 0) return;
        String dim = SettlementService.dimensionId(level);
        double perHarvest = 100.0 / each;
        Map<BlockPos, double[]> budget = new HashMap<>(); // ticks, ticks × hauling an item
        for (VillagerRecord v : data.villagersOf(s)) {
            BlockPos w = Shifts.workingAt(level, v);
            if (w == null || inPerson(level, v)) continue;
            dev.concord.sim.econ.Trace.TravelDay t = Walking.today(level, data, s, v);
            double ticks = 100 * Productivity.multiplier(v) * Walking.workShare(level, data, s, v, w);
            double[] b = budget.computeIfAbsent(w, k -> new double[2]);
            b[0] += ticks;
            b[1] += ticks * (t == null ? 0 : t.haulPerItem());
        }
        LEFT.keySet().removeIf(f -> !budget.containsKey(f));
        for (Map.Entry<BlockPos, double[]> e : budget.entrySet()) {
            BlockPos farm = e.getKey();
            if (!level.isLoaded(farm) || !Farms.isFarm(level, farm)) continue;
            Set<Long> bad = Farms.unreachable(level, data, farm);
            double haul = e.getValue()[0] > 0 ? e.getValue()[1] / e.getValue()[0] : 0;
            double ticks = LEFT.getOrDefault(farm, 0.0) + e.getValue()[0];
            boolean seeds = Planting.canPlant(level, data, s, farm);
            for (long p : Farms.plots(level, data, dim, farm)) {
                if (ticks < perHarvest) break;
                if (bad.contains(p)) continue;
                BlockPos plot = Farms.unpack(p);
                if (Farms.ripe(level, plot)) {
                    Result r = harvest(level, data, s, farm, plot, null);
                    if (r.done()) ticks -= perHarvest + r.items() * haul;
                } else if (seeds && Planting.empty(level, plot) && Planting.plant(level, data, s, farm, plot)) {
                    ticks -= perHarvest;
                }
            }
            LEFT.put(farm, Math.max(0, Math.min(ticks, 100 * perHarvest))); // no stockpiling idle time past a pass's worth
        }
    }

    public enum Outcome { DONE, NOT_RIPE, NO_ROOM, FULL }

    /**
     * How a harvest went: the container that took the most of it (null unless DONE into the
     * stockpiles), and how many items it gave. FULL: the farmer's hands are full; haul first.
     */
    public record Result(Outcome outcome, BlockPos container, int items) {
        static final Result NOT_RIPE = new Result(Outcome.NOT_RIPE, null, 0), NO_ROOM = new Result(Outcome.NO_ROOM, null, 0),
                FULL = new Result(Outcome.FULL, null, 0);

        public boolean done() {
            return outcome == Outcome.DONE;
        }
    }

    /**
     * Harvests the crop on a plot, then replants it with whatever the farm's mix needs most: out of
     * the harvest itself where farms supply themselves (Logistics), else from the stockpiles. A
     * farmer in the world picks up the drops to carry (FULL if they can't carry them all); without
     * one (simulated work) they're shared out straight into the stockpiles by the farm's rules, and
     * what those don't take is thrown away (NO_ROOM, and nothing harvested, if they'd take none of it).
     */
    public static Result harvest(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot, Entity by) {
        BlockPos pos = plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock crop) || !crop.isMaxAge(st)) return Result.NOT_RIPE;
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(st, level, pos, null));
        drops.removeIf(ItemStack::isEmpty);
        int items = drops.stream().mapToInt(ItemStack::getCount).sum();
        boolean self = Logistics.selfSupplies(data, s);
        dev.concord.entity.ConcordVillager carrier = by instanceof dev.concord.entity.ConcordVillager c ? c : null;
        if (carrier != null) {
            if (carrier.carriedCount() + items > ConcordConfig.FARM_CARRY.get() && carrier.carriedCount() > 0) return Result.FULL;
            Economy.harvested(level.getServer(), s, farm, st, drops.stream().map(ItemStack::copy).toList());
            carrier.carry(drops);
        } else {
            if (!Logistics.takes(level, data, s, farm, drops)) return Result.NO_ROOM;
            Economy.harvested(level.getServer(), s, farm, st, drops.stream().map(ItemStack::copy).toList());
        }
        level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        level.levelEvent(2001, pos, Block.getId(st)); // break particles and sound
        level.gameEvent(GameEvent.BLOCK_DESTROY, pos, GameEvent.Context.of(by, st));
        BlockPos container = null;
        if (carrier != null) {
            Planting.plant(level, data, s, farm, plot, Logistics.own(level, data, s, farm, carrier));
        } else {
            if (self) Planting.plant(level, data, s, farm, plot, Logistics.own(level, data, s, farm, Planting.hand(drops)));
            Logistics.deliver(level, data, s, farm, drops);
            if (!self) Planting.plant(level, data, s, farm, plot);
        }
        return new Result(Outcome.DONE, container, items);
    }

    /** Whether one typical harvest of this crop would fit in the stockpiles the farm delivers to right now. */
    public static boolean wouldFit(ServerLevel level, ConcordData data, Settlement s, BlockPos farm, BlockPos plot) {
        BlockPos pos = plot.above();
        BlockState st = level.getBlockState(pos);
        if (!(st.getBlock() instanceof CropBlock crop)) return true;
        BlockState ripe = crop.getStateForAge(crop.getMaxAge());
        List<ItemStack> drops = new ArrayList<>(Block.getDrops(ripe, level, pos, null));
        return Haul.fits(Logistics.deliveryStores(level, data, s, farm), drops);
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

    /** Somewhere to stand by a stockpile's controller, inside its working space, or null. */
    public static Access.Destination stockpileDestination(ServerLevel level, ConcordData data, Settlement s, BlockPos c) {
        if (!level.isLoaded(c) || !(level.getBlockState(c).getBlock() instanceof StockpileBlock)) return null;
        String dim = SettlementService.dimensionId(level);
        RoomScanner.Result room = RoomCheck.around(level, c, ConcordConfig.MAX_ROOM_VOLUME.get());
        if (!room.ok()) return null;
        Set<Long> working = RoomBoxes.clip(RoomCheck.space(level, room), data.marks(dim, c));
        return Access.destination(level, c, List.of(c), working);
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
