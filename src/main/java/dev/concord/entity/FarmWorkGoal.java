package dev.concord.entity;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.settlement.Access;
import dev.concord.settlement.Farms;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.Planting;
import dev.concord.settlement.SettlementService;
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
 * By day, a farm worker walks to ripe crops on their farm and harvests them (the harvest goes
 * straight into the stockpiles, see Jobs#harvest). After a round, they walk to a container the
 * harvest went into (else the nearest stockpile), as if carrying it there, then rest a moment.
 */
public class FarmWorkGoal extends Goal {
    private static final double REACH = 1.9;
    /** Between rounds, and after finding nothing to do. */
    private static final int REST_TICKS = 100;
    /** How long a plot that couldn't be pathed to, or whose harvest didn't fit, is left alone. */
    private static final int SKIP_TICKS = 600;
    /** Give up on a walk that takes longer than this. */
    private static final int WALK_LIMIT = 400;

    private enum Phase { HARVEST, HAUL }

    private final ConcordVillager villager;
    private Phase phase;
    private Access.Destination target;
    private int harvested;
    /** A container this round's harvest went into: where the walk after the round goes. */
    private BlockPos haulTo;
    private int walking;
    private int restUntil;
    private final Map<BlockPos, Integer> skip = new HashMap<>();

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

    private boolean onDuty(ServerLevel level) {
        if (!level.isDay() || villager.isSleeping()) return false;
        Optional<VillagerRecord> v = record(level);
        return v.isPresent() && v.get().workplace() != null && !Stranded.is(v.get().id())
                && level.isLoaded(v.get().workplace()) && Farms.isFarm(level, v.get().workplace());
    }

    @Override
    public boolean canUse() {
        if (villager.tickCount < restUntil) return false;
        Optional<ServerLevel> sl = server();
        if (sl.isEmpty() || !onDuty(sl.get())) return false;
        if (nextCrop(sl.get())) {
            phase = Phase.HARVEST;
            return true;
        }
        if (harvested > 0 && nextStockpile(sl.get())) {
            phase = Phase.HAUL;
            return true;
        }
        restUntil = villager.tickCount + REST_TICKS;
        return false;
    }

    @Override
    public boolean canContinueToUse() {
        return target != null && server().map(this::onDuty).orElse(false);
    }

    @Override
    public void start() {
        walking = 0;
    }

    @Override
    public void stop() {
        target = null;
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
                }
            }
            return;
        }
        villager.getNavigation().stop();
        if (phase == Phase.HARVEST) {
            Optional<VillagerRecord> rec = record(level);
            rec.flatMap(v -> ConcordData.get(level.getServer()).settlement(v.settlementId())).ifPresent(s -> {
                ConcordData data = ConcordData.get(level.getServer());
                BlockPos farm = rec.get().workplace();
                if (Planting.empty(level, target.key())) {
                    // An empty plot: sow it from the stockpiles.
                    if (Planting.plant(level, data, s, farm, target.key())) villager.swing(InteractionHand.MAIN_HAND);
                    else skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                    return;
                }
                Jobs.Result r = Jobs.harvest(level, data, s, farm, target.key(), villager);
                if (r.done()) {
                    villager.swing(InteractionHand.MAIN_HAND);
                    harvested++;
                    if (r.container() != null) haulTo = r.container();
                } else if (r.outcome() == Jobs.Outcome.NO_ROOM) {
                    skip.put(target.key(), villager.tickCount + SKIP_TICKS);
                }
            });
        } else {
            harvested = 0; // hauled
            haulTo = null;
            restUntil = villager.tickCount + REST_TICKS;
            target = null;
            return;
        }
        next(level);
    }

    /** Picks the next thing to walk to, or ends the goal (target null) if there's nothing. */
    private void next(ServerLevel level) {
        walking = 0;
        villager.getNavigation().stop();
        if (onDuty(level) && nextCrop(level)) {
            phase = Phase.HARVEST;
        } else if (harvested > 0 && nextStockpile(level)) {
            phase = Phase.HAUL;
        } else {
            target = null;
        }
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
        if (v == null || v.workplace() == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        BlockPos farm = v.workplace();
        Set<Long> bad = Farms.unreachable(level, data, farm);
        boolean sow = data.settlement(v.settlementId()).map(s -> Planting.canPlant(level, data, s, farm)).orElse(false);
        BlockPos best = null;
        double bestD = Double.MAX_VALUE;
        for (long p : Farms.plots(level, data, SettlementService.dimensionId(level), farm)) {
            if (bad.contains(p)) continue;
            BlockPos plot = Farms.unpack(p);
            Integer until = skip.get(plot);
            if (until != null && until > villager.tickCount) continue;
            if (!Farms.ripe(level, plot) && !(sow && Planting.empty(level, plot))) continue;
            double d = villager.distanceToSqr(plot.getX() + 0.5, plot.getY() + 1, plot.getZ() + 0.5);
            if (d < bestD) {
                bestD = d;
                best = plot;
            }
        }
        if (best == null) return false;
        target = Farms.destination(level, best);
        return target != null;
    }

    private boolean nextStockpile(ServerLevel level) {
        VillagerRecord v = record(level).orElse(null);
        if (v == null) return false;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = data.settlement(v.settlementId());
        if (s.isEmpty()) return false;
        target = haulTo == null ? null : Jobs.container(level, data, s.get(), haulTo);
        if (target == null) target = Jobs.nearestStockpile(level, data, s.get(), villager.blockPosition());
        if (target == null) {
            harvested = 0;
            haulTo = null;
        }
        return target != null;
    }
}
