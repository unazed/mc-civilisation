package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Charring;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A collier's part of the work (WorkPlan has the rest), round the clamp (Clamps): while it burns
 * they watch it (the share watched is more charcoal); once it's done they open it a stack at a time,
 * carrying the charcoal off when their hands are full or it's all out; then they stack logs from the
 * stockpiles where the charge was and light it again. Every visit is from the spots round the stack.
 */
public final class CollierWork extends WorkPlan {
    /** How near a body comes to the stake: anywhere round the stack (Clamps.destination). */
    private static final double REACH = Charring.RADIUS + 3.5;
    /** A watch, before a breather. */
    private static final double WATCH_TICKS = 600;

    private enum Task { OPEN, STACK, LIGHT, WATCH }

    private Task task;
    private double spent;

    @Override
    public Professions.Profession profession() {
        return Professions.COLLIER;
    }

    private static boolean full(Carrier hands) {
        return hands.carriedCount() >= ConcordConfig.FARM_CARRY.get();
    }

    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos clamp) {
        spent = 0;
        task = null;
        if (haulOn(level, data, s, v, hands, at)) return true;
        boolean carrying = hands.carriedCount() > 0;
        Charring.Phase ph = Clamps.burn(level, data, clamp).phase(level.getGameTime());
        boolean lit = ph == Charring.Phase.BURNING || ph == Charring.Phase.COOLING || ph == Charring.Phase.DONE;
        if (lit) {
            if (carrying && haul(level, data, s, v, hands, at)) return true;
            if (ph != Charring.Phase.BURNING) return wait("cooling");
            return at(level, clamp, Task.WATCH);
        }
        if (!full(hands) && !Clamps.charred(level, data, clamp).isEmpty()) return at(level, clamp, Task.OPEN);
        if (carrying && haul(level, data, s, v, hands, at)) return true;
        if (!Clamps.missing(level, data, clamp).isEmpty()) {
            return Clamps.logs(level, data, s, clamp).isEmpty() ? wait("no_logs") : at(level, clamp, Task.STACK);
        }
        Charring.Scan scan = Clamps.scan(level, clamp);
        if (scan.charge().isEmpty()) return wait("no_charge");
        if (!scan.sealed()) return wait("open");
        return at(level, clamp, Task.LIGHT);
    }

    private boolean at(ServerLevel level, BlockPos clamp, Task t) {
        if (skipped(level, clamp)) return wait("unreachable");
        target = Clamps.destination(level, clamp);
        if (target == null) return wait("unreachable");
        task = t;
        return go(t == Task.WATCH ? Step.TEND : Step.WORK);
    }

    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos clamp = onShiftAt(level, v);
        if (clamp == null || task == null) return NEXT;
        double skill = Math.max(0.25, Techs.skill(v.worked(Professions.COLLIER.work().id())).multiplier);
        switch (task) {
            case WATCH -> {
                if (Clamps.burn(level, data, clamp).phase(level.getGameTime()) != Charring.Phase.BURNING) return NEXT;
                double used = Math.min(ticks, WATCH_TICKS - spent);
                if (used <= 0) return BREATHER;
                spent += used;
                Clamps.watch(level, data, clamp, used);
                return used;
            }
            case LIGHT -> {
                if (Clamps.light(level, data, s, clamp) == null) hands.gesture();
                return NEXT;
            }
            case OPEN -> {
                spent += ticks;
                double per = Clamps.OPEN_TICKS / skill;
                while (spent >= per) {
                    spent -= per;
                    List<BlockPos> left = Clamps.charred(level, data, clamp);
                    if (left.isEmpty()) return NEXT;
                    List<ItemStack> got = Clamps.open(level, data, s, clamp, left.get(0), per);
                    if (got != null && !got.isEmpty()) hands.carry(got);
                    hands.gesture();
                    if (full(hands) || left.size() == 1) return NEXT;
                }
                return ticks;
            }
            case STACK -> {
                spent += ticks;
                double per = Clamps.STACK_TICKS / skill;
                while (spent >= per) {
                    spent -= per;
                    List<BlockPos> left = Clamps.missing(level, data, clamp);
                    if (left.isEmpty() || !Clamps.stack(level, data, s, clamp, left.get(0))) return NEXT;
                    hands.gesture();
                    if (left.size() == 1) return NEXT;
                }
                return ticks;
            }
        }
        return NEXT;
    }

    /** opening, stacking, lighting or watching. */
    @Override
    protected String doing(ServerLevel level) {
        if (task == null) return "waiting";
        return switch (task) {
            case OPEN -> "opening";
            case STACK -> "stacking";
            case LIGHT -> "lighting";
            case WATCH -> "watching";
        };
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : REACH;
    }
}
