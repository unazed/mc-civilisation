package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.Planting;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Stranded;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

import java.util.EnumSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * By day, a farm worker walks to ripe crops and empty plots, their own patch first, then anywhere
 * on the farm, and harvests or sows them, carrying the harvest (see Jobs#harvest). With their hands
 * full, nothing left to harvest, or their shift over, they carry it to the stockpile nearest the
 * farm by path and put it in once beside its controller. With nothing to do, they walk their patch
 * (tending it). Their hauling walks teach how long real walks take (Walking).
 */
public class FarmWorkGoal extends Goal implements Described {
    private static final double REACH = 1.9;
    /** Between rounds, and after finding nothing to do. */
    private static final int REST_TICKS = 100;
    /** How long a plot that couldn't be pathed to, or whose harvest didn't fit, is left alone. */
    private static final int SKIP_TICKS = 600;
    /** Give up on a walk that takes longer than this. */
    private static final int WALK_LIMIT = 400;

    /** How long they stand at a plot they're tending. */
    private static final int TEND_TICKS = 60;

    private enum Phase { HARVEST, HAUL, TEND }

    private final ConcordVillager villager;
    private Phase phase;
    private Access.Destination target;
    private int harvested;
    /** A container this round's harvest went into: where the walk after the round goes. */
    private BlockPos haulTo;
    private int walking;
    private int restUntil;
    private int tending;
    private final Map<BlockPos, Integer> skip = new HashMap<>();
    /** The haul walk under way: when it started (-1: none) and its planned length. */
    private int walkStart = -1;
    private double walkBlocks;

    public FarmWorkGoal(ConcordVillager villager) {
        this.villager = villager;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    private Optional<ServerLevel> server() {
        return villager.level() instanceof ServerLevel sl ? Optional.of(sl) : Optional.empty();
    }

    private Optional<VillagerRecord> record(ServerLevel level) {
        return villager.recordId().flatMap(id -> ConcordData.get(level.getServer()).villager(id));
    }

    /** The farm they're on shift at right now, or null. */
    private static BlockPos farm(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Farms.isFarm(level, w) ? w : null;
    }

    private boolean onDuty(ServerLevel level) {
        if (villager.isSleeping()) return false;
        Optional<VillagerRecord> v = record(level);
        return v.isPresent() && !Stranded.is(v.get().id()) && farm(level, v.get()) != null;
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < restUntil) return false;
        Optional<ServerLevel> sl = server();
        if (sl.isEmpty() || villager.isSleeping()) return false;
        boolean duty = onDuty(sl.get());
        if (villager.carriedCount() > 0 && (!duty || full()) && nextStockpile(sl.get())) {
            phase = Phase.HAUL;
            return true;
        }
        if (!duty) return false;
        if (nextCrop(sl.get())) {
            phase = Phase.HARVEST;
            return true;
        }
        if (villager.carriedCount() > 0 && nextStockpile(sl.get())) {
            phase = Phase.HAUL;
            return true;
        }
        if (nextTend(sl.get())) {
            phase = Phase.TEND;
            return true;
        }
        restUntil = villager.tickCount + REST_TICKS;
        return false;
    }

    @Override
    public String describe() {
        if (target == null || phase == null) return "farm work";
        BlockPos at = target.key();
        return "farm work: " + status() + " at " + at.toShortString();
    }

    private String status() {
        if (phase == Phase.HAUL) return "hauling";
        if (phase == Phase.TEND) return "tending";
        return target != null && villager.level() instanceof ServerLevel sl && Planting.empty(sl, target.key()) ? "sowing" : "harvesting";
    }

    @Override
    public boolean canContinueToUse() {
        return target != null && (phase == Phase.HAUL || server().map(this::onDuty).orElse(false));
    }

    private boolean full() {
        return villager.carriedCount() >= dev.concord.ConcordConfig.FARM_CARRY.get();
    }

    @Override
    public void start() {
        walking = 0;
        tending = 0;
        villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, status()));
    }

    @Override
    public void stop() {
        target = null;
        villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, null));
        villager.getNavigation().stop();
    }

    @Override
    public boolean requiresUpdateEveryTick() {
        return true;
    }

    @Override
    public void tick() {
        ServerLevel level = server().orElse(null);
        if (level == null || target == null) return;
        BlockPos look = target.blocks().get(target.blocks().size() - 1);
        villager.getLookControl().setLookAt(look.getX() + 0.5, look.getY() + 0.5, look.getZ() + 0.5);
        if (++walking > WALK_LIMIT) {
            skip.put(target.key(), villager.tickCount + SKIP_TICKS);
            next(level);
            return;
        }
        if (!near(target)) {
            if (villager.getNavigation().isDone() && Access.canPlan(villager)) {
                Path p = Access.path(villager, target);
                if (p == null) {
                    skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                    next(level);
                } else {
                    villager.getNavigation().moveTo(p, 0.6);
                    if (phase == Phase.HAUL && walkStart < 0) {
                        walkStart = villager.tickCount;
                        walkBlocks = dev.concord.settlement.Walking.length(p);
                    }
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (phase == Phase.TEND) {
            if (++tending < TEND_TICKS) return;
            target = null; // one plot at a time, then a breather
            restUntil = villager.tickCount + REST_TICKS;
            return;
        }
        if (phase == Phase.HARVEST) {
            Optional<VillagerRecord> rec = record(level);
            rec.flatMap(v -> ConcordData.get(level.getServer()).settlement(v.settlementId())).ifPresent(s -> {
                ConcordData data = ConcordData.get(level.getServer());
                BlockPos farm = farm(level, rec.get());
                if (farm == null) return;
                if (Planting.empty(level, target.key())) {
                    // An empty plot: sow it from the stockpiles.
                    if (Planting.plant(level, data, s, farm, target.key())) villager.swing(InteractionHand.MAIN_HAND);
                    else skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                    return;
                }
                Jobs.Result r = Jobs.harvest(level, data, s, farm, target.key(), villager);
                if (r.outcome() == Jobs.Outcome.FULL) return; // next() hauls: their hands are full
                if (r.done()) {
                    villager.swing(InteractionHand.MAIN_HAND);
                    harvested++;
                    if (r.container() != null) haulTo = r.container();
                } else if (r.outcome() == Jobs.Outcome.NO_ROOM) {
                    skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                }
            });
        } else {
            deliver(level);
            restUntil = villager.tickCount + REST_TICKS;
            target = null;
            return;
        }
        next(level);
    }

    /** Picks the next thing to walk to, or ends the goal (target null) if there's nothing. */
    private void next(ServerLevel level) {
        walking = 0;
        tending = 0;
        villager.getNavigation().stop();
        walkStart = -1;
        if (full() && nextStockpile(level)) {
            phase = Phase.HAUL;
        } else if (onDuty(level) && nextCrop(level)) {
            phase = Phase.HARVEST;
        } else if (villager.carriedCount() > 0 && nextStockpile(level)) {
            phase = Phase.HAUL;
        } else {
            target = null;
        }
        if (target != null) villager.recordId().ifPresent(id -> dev.concord.settlement.Labour.setStatus(id, status()));
    }

    /** A random plot in their patch to walk to and tend. */
    private boolean nextTend(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null) return false;
        java.util.List<Long> patch = new java.util.ArrayList<>(dev.concord.settlement.Labour.patchOf(level, ConcordData.get(level.getServer()), v));
        patch.removeIf(p -> {
            Integer until = skip.get(Farms.unpack(p));
            return until != null && until > villager.tickCount;
        });
        if (patch.isEmpty()) return false;
        target = Farms.destination(level, Farms.unpack(patch.get(villager.getRandom().nextInt(patch.size()))));
        return target != null;
    }

    private boolean near(Access.Destination d) {
        double best = Double.MAX_VALUE;
        for (BlockPos b : d.blocks()) {
            best = Math.min(best, villager.distanceToSqr(b.getX() + 0.5, b.getY() + 0.5, b.getZ() + 0.5));
        }
        double reach = phase == Phase.HAUL ? 2.5 : REACH;
        return best < reach * reach;
    }

    /** The nearest ripe crop or (with seeds to hand) empty plot on this worker's farm that's reachable and not being skipped. */
    private boolean nextCrop(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        BlockPos farm = v == null ? null : farm(level, v);
        if (farm == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        Set<Long> bad = Farms.unreachable(level, data, farm);
        boolean sow = data.settlement(v.settlementId()).map(s -> Planting.canPlant(level, data, s, farm)).orElse(false);
        Set<Long> mine = dev.concord.settlement.Labour.patchOf(level, data, v);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        boolean bestMine = false;
        for (long p : Farms.plots(level, data, SettlementService.dimensionId(level), farm)) {
            if (bad.contains(p)) continue;
            boolean own = mine.contains(p);
            if (bestMine && !own) continue; // their own patch first, then help elsewhere
            BlockPos plot = Farms.unpack(p);
            Integer until = skip.get(plot);
            if (until != null && until > villager.tickCount) continue;
            if (!Farms.ripe(level, plot) && !(sow && Planting.empty(level, plot))) continue;
            double d = villager.distanceToSqr(plot.getX() + 0.5, plot.getY() + 1, plot.getZ() + 0.5);
            if (d < bestD || own && !bestMine) {
                bestD = d;
                best = plot;
                bestMine = own;
            }
        }
        if (best == null) return false;
        target = Farms.destination(level, best);
        return target != null;
    }

    /** The stockpile nearest their farm by path (else the nearest one at all), to carry the harvest to. */
    private boolean nextStockpile(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.settlement(v.settlementId());
        if (s.isEmpty()) return false;
        BlockPos farm = Shifts.farmOf(level, data, v);
        java.util.List<BlockPos> listed = farm == null ? null : dev.concord.settlement.Logistics.deliveries(level, data, s.get(), farm);
        if (listed != null) {
            // A farm with its own list delivers only there: the first of them that can be stood by.
            target = null;
            for (BlockPos c : listed) {
                target = Jobs.stockpileDestination(level, data, s.get(), c);
                if (target != null) break;
            }
            return target != null;
        }
        BlockPos stock = farm == null ? null : dev.concord.settlement.Walking.stockpileFor(level, data, s.get(), farm);
        target = stock == null ? null : Jobs.stockpileDestination(level, data, s.get(), stock);
        if (target == null) target = Jobs.nearestStockpile(level, data, s.get(), villager.blockPosition());
        return target != null;
    }

    /** Beside the stockpile: puts the harvest in (into any stockpile if that one's full), and learns from the walk. */
    private void deliver(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null || target == null) return;
        if (walkStart >= 0) dev.concord.settlement.Walking.walked(level, v, walkBlocks, villager.tickCount - walkStart);
        walkStart = -1;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.settlement(v.settlementId());
        if (s.isEmpty() || villager.carriedCount() == 0) return;
        java.util.List<net.minecraft.world.item.ItemStack> items = villager.carried();
        java.util.List<dev.concord.settlement.Stockpile> here = dev.concord.settlement.Stockpile.open(level, target.key()).stream().toList();
        BlockPos farm = Shifts.farmOf(level, data, v);
        java.util.List<dev.concord.settlement.Stockpile> all = farm == null ? dev.concord.settlement.Meals.stockpiles(level, data, s.get())
                : dev.concord.settlement.Logistics.deliveryStores(level, data, s.get(), farm);
        java.util.List<dev.concord.settlement.Stockpile> into = !here.isEmpty() && dev.concord.settlement.Haul.fits(here, items) ? here
                : dev.concord.settlement.Haul.fits(all, items) ? all : null;
        if (into == null) {
            skip.put(target.key(), villager.tickCount + SKIP_TICKS); // no room anywhere: try again later
            return;
        }
        dev.concord.settlement.Haul.store(into, items);
        villager.dropCarried();
        villager.swing(InteractionHand.MAIN_HAND);
    }
}
