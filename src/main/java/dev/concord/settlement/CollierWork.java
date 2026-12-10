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

    private enum Task { OPEN, STACK, LIGHT, WATCH, QUENCH, SEAL, UNSEAL }

    private Task task;
    private double spent;
    /** Working a kiln (Kilns), or a beehive oven (Beehives), not a clamp. */
    private boolean kiln, oven;

    @Override
    public Professions.Profession profession() {
        return Professions.COLLIER;
    }

    private static boolean full(Carrier hands) {
        return hands.carriedCount() >= ConcordConfig.FARM_CARRY.get();
    }

    /** Whether so many more go in their hands: empty hands take a bed whatever it holds, else only what's still room for. */
    private static boolean fits(Carrier hands, int more) {
        return hands.carriedCount() == 0 || hands.carriedCount() + more <= ConcordConfig.FARM_CARRY.get();
    }

    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos clamp) {
        spent = 0;
        task = null;
        kiln = Kilns.isKiln(level, clamp);
        oven = Beehives.isOven(level, clamp);
        if (haulOn(level, data, s, v, hands, at)) return true;
        if (kiln) return pickAtKiln(level, data, s, v, hands, at, clamp);
        if (oven) return pickAtOven(level, data, s, v, hands, at, clamp);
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

    /**
     * At a kiln: while it burns they work its vents (it holds the heat set only while someone does);
     * sealed, they wait for it to cool; then as at a clamp: open the charred stacks, carry the
     * charcoal off, stack logs where the charge was, light it.
     */
    private boolean pickAtKiln(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos crown) {
        boolean carrying = hands.carriedCount() > 0;
        String st = Kilns.state(level, data, crown);
        if (st.equals("drying") || st.equals("charring")) {
            if (carrying && haul(level, data, s, v, hands, at)) return true;
            return at(level, crown, Task.WATCH);
        }
        if (st.equals("cooling")) {
            if (carrying && haul(level, data, s, v, hands, at)) return true;
            return wait("cooling");
        }
        if (st.equals("to_open") && fits(hands, Kilns.nextShare(level, crown))) return at(level, crown, Task.OPEN);
        if (carrying && haul(level, data, s, v, hands, at)) return true;
        if (st.equals("restacking")) return Kilns.logs(level, data, s, crown).isEmpty() ? wait("no_logs") : at(level, crown, Task.STACK);
        if (!st.equals("ready") && !st.equals("out")) return wait(st);
        return at(level, crown, Task.LIGHT);
    }

    /**
     * At a beehive oven: while it cokes there's nothing to tend (it runs as hot as it burns); done,
     * they quench it with the water piped to its doors, then draw the coke and carry it off; kept
     * going, they lay coal where the beds were and light it (unless its walls are still hot enough to).
     */
    private boolean pickAtOven(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos top) {
        boolean carrying = hands.carriedCount() > 0;
        String st = Beehives.state(level, data, top);
        // A by-product oven: sealed once its walls are hot, its door opened to warm it if it's cold.
        if (st.equals("to_seal")) return at(level, top, Task.SEAL);
        if (st.equals("too_cold")) return at(level, top, Task.UNSEAL);
        if (st.equals("coking") || st.equals("catching") || st.equals("warming")) {
            if (carrying && haul(level, data, s, v, hands, at)) return true;
            return wait(st);
        }
        if (st.equals("to_quench")) return at(level, top, Task.QUENCH);
        if (st.equals("to_draw") && fits(hands, Beehives.nextShare(level, top))) return at(level, top, Task.OPEN);
        if (carrying && haul(level, data, s, v, hands, at)) return true;
        if (st.equals("charging")) return Beehives.coals(level, data, s, top).isEmpty() ? wait("no_coal") : at(level, top, Task.STACK);
        if (!st.equals("ready") && !st.equals("out")) return wait(st.equals("no_charge") ? "no_coal_laid" : st);
        return at(level, top, Task.LIGHT);
    }

    private boolean at(ServerLevel level, BlockPos clamp, Task t) {
        if (skipped(level, clamp)) return wait("unreachable");
        target = kiln ? Kilns.destination(level, clamp) : oven ? Beehives.destination(level, clamp) : Clamps.destination(level, clamp);
        if (target == null) return wait("unreachable");
        task = t;
        return go(t == Task.WATCH ? Step.TEND : Step.WORK);
    }

    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos clamp = onShiftAt(level, v);
        if (clamp == null || task == null) return NEXT;
        double skill = Math.max(0.25, Techs.skill(v.worked(Professions.COLLIER.work().id())).multiplier);
        if (kiln) return workKiln(level, data, s, hands, clamp, ticks, skill);
        if (oven) return workOven(level, data, s, hands, clamp, ticks, skill);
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

    private double workKiln(ServerLevel level, ConcordData data, Settlement s, Carrier hands, BlockPos crown, double ticks, double skill) {
        switch (task) {
            case WATCH -> {
                String st = Kilns.state(level, data, crown);
                if (!st.equals("drying") && !st.equals("charring")) return NEXT;
                double used = Math.min(ticks, WATCH_TICKS - spent);
                if (used <= 0) return BREATHER;
                spent += used;
                Kilns.watch(level, crown, used);
                return used;
            }
            case LIGHT -> {
                if (Kilns.light(level, data, crown) == null) hands.gesture();
                return NEXT;
            }
            case OPEN -> {
                spent += ticks;
                double per = Clamps.OPEN_TICKS / skill;
                while (spent >= per) {
                    spent -= per;
                    List<BlockPos> left = Kilns.charred(level, crown);
                    if (left.isEmpty() || !fits(hands, Kilns.nextShare(level, crown))) return NEXT;
                    List<ItemStack> got = Kilns.open(level, s, crown, left.get(0), per);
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
                    List<BlockPos> left = Kilns.missing(level, data, crown);
                    if (left.isEmpty() || !Kilns.stack(level, data, s, crown, left.get(0))) return NEXT;
                    hands.gesture();
                    if (left.size() == 1) return NEXT;
                }
                return ticks;
            }
        }
        return NEXT;
    }

    private double workOven(ServerLevel level, ConcordData data, Settlement s, Carrier hands, BlockPos top, double ticks, double skill) {
        switch (task) {
            case QUENCH -> {
                spent += ticks;
                if (spent < Clamps.OPEN_TICKS / skill) return ticks;
                Beehives.quench(level, top);
                hands.gesture();
                return NEXT;
            }
            case LIGHT -> {
                if (Beehives.light(level, data, top) == null) hands.gesture();
                return NEXT;
            }
            case SEAL, UNSEAL -> {
                Beehives.doors(level, top, task == Task.UNSEAL);
                hands.gesture();
                return NEXT;
            }
            case OPEN -> {
                spent += ticks;
                double per = Clamps.OPEN_TICKS / skill;
                while (spent >= per) {
                    spent -= per;
                    List<BlockPos> left = Beehives.coked(level, top);
                    if (left.isEmpty() || !fits(hands, Beehives.nextShare(level, top))) return NEXT;
                    List<ItemStack> got = Beehives.draw(level, s, top, left.get(0), per);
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
                    List<BlockPos> left = Beehives.missing(level, data, top);
                    if (left.isEmpty() || !Beehives.lay(level, data, s, top, left.get(0))) return NEXT;
                    hands.gesture();
                    if (left.size() == 1) return NEXT;
                }
                return ticks;
            }
            default -> {
                return NEXT;
            }
        }
    }

    /** opening, stacking, lighting, watching or quenching. */
    @Override
    protected String doing(ServerLevel level) {
        if (task == null) return "waiting";
        return switch (task) {
            case OPEN -> kiln ? "opening_kiln" : oven ? "drawing" : "opening";
            case STACK -> oven ? "charging" : "stacking";
            case LIGHT -> "lighting";
            case WATCH -> kiln ? "tending" : "watching";
            case QUENCH -> "quenching";
            case SEAL -> "sealing";
            case UNSEAL -> "unsealing";
        };
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : kiln || oven ? Kilns.REACH : REACH;
    }
}
