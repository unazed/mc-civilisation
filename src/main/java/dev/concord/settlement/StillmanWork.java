package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.block.TarStillBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import dev.concord.sim.Techs;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A stillman's part of the work (WorkPlan has the rest), at a tar still worked by hand (TarStills):
 * empty, they open its charging cock to the tar piped to it; while it runs they keep its firebox
 * stoked and watch its head's thermometer, turning its run-off to the next receiver at each cut; at
 * the end they draw its pitch into its bay, and once that's set they break it out and carry it off.
 */
public final class StillmanWork extends WorkPlan {
    /** A watch, before a breather. */
    private static final double WATCH_TICKS = 600;
    /** Breaking out a piece of set pitch. */
    private static final double BREAK_TICKS = 20;

    private enum Task { CHARGE, STOKE, TURN, DRAW, BREAK, WATCH }

    private Task task;
    private double spent;

    @Override
    public Professions.Profession profession() {
        return Professions.STILLMAN;
    }

    private static boolean full(Carrier hands) {
        return hands.carriedCount() >= ConcordConfig.FARM_CARRY.get();
    }

    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos still) {
        spent = 0;
        task = null;
        if (haulOn(level, data, s, v, hands, at)) return true;
        boolean carrying = hands.carriedCount() > 0;
        if (!full(hands) && TarStills.setPitch(level, still) > 0) return at(level, still, Task.BREAK);
        if (carrying && haul(level, data, s, v, hands, at)) return true;
        if (TarStills.automatic(level, still)) return wait("automatic");
        String st = TarStills.state(level, still);
        switch (st) {
            case "no_heater", "charging" -> {
                return wait(st);
            }
            case "pitch_set" -> {
                // Warmed till it runs again, if there's a bay to draw it into.
                if (!TarStills.wantsFuel(level, still)) return wait(st);
                return TarStills.fuelInStock(level, data, s, still) ? at(level, still, Task.STOKE) : wait("no_fuel");
            }
            case "empty" -> {
                return at(level, still, Task.CHARGE);
            }
            case "to_turn" -> {
                return at(level, still, Task.TURN);
            }
            case "to_draw" -> {
                return TarStills.seen(level, still).bays().stream().anyMatch(b -> b.room() >= 1) ? at(level, still, Task.DRAW) : wait("bay_full");
            }
            default -> {
                if (TarStills.wantsFuel(level, still)) {
                    return TarStills.fuelInStock(level, data, s, still) ? at(level, still, Task.STOKE) : wait("no_fuel");
                }
                return at(level, still, Task.WATCH);
            }
        }
    }

    private boolean at(ServerLevel level, BlockPos still, Task t) {
        if (skipped(level, still)) return wait("unreachable");
        target = TarStills.destination(level, still);
        if (target == null) return wait("unreachable");
        task = t;
        return go(t == Task.WATCH ? Step.TEND : Step.WORK);
    }

    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos still = onShiftAt(level, v);
        if (still == null || task == null) return NEXT;
        TarStillBlockEntity t = TarStills.entity(level, still);
        if (t == null) return NEXT;
        double skill = Math.max(0.25, Techs.skill(v.worked(Professions.STILLMAN.work().id())).multiplier);
        switch (task) {
            case CHARGE -> {
                if (t.batch().charge <= 0 && !t.charging()) t.charge(true);
                hands.gesture();
                return NEXT;
            }
            case TURN -> {
                t.turn(TarStills.current(t, TarStills.cuts(level, still)));
                hands.gesture();
                return NEXT;
            }
            case DRAW -> {
                TarStills.draw(level, still);
                hands.gesture();
                return NEXT;
            }
            case STOKE -> {
                spent += ticks;
                if (spent < Clamps.STACK_TICKS / skill) return ticks;
                if (TarStills.stoke(level, data, s, still)) hands.gesture();
                return NEXT;
            }
            case BREAK -> {
                spent += ticks;
                double per = BREAK_TICKS / skill;
                while (spent >= per) {
                    spent -= per;
                    List<ItemStack> got = TarStills.breakOut(level, still, 1);
                    if (got.isEmpty()) return NEXT;
                    hands.collect(level, still, got);
                    hands.gesture();
                    if (full(hands)) return NEXT;
                }
                return ticks;
            }
            case WATCH -> {
                String st = TarStills.state(level, still);
                if (!st.equals("distilling") && !st.equals("heating")) return NEXT;
                if (TarStills.wantsFuel(level, still) || TarStills.setPitch(level, still) > 0) return NEXT;
                double used = Math.min(ticks, WATCH_TICKS - spent);
                if (used <= 0) return BREATHER;
                spent += used;
                return used;
            }
            default -> {
                return NEXT;
            }
        }
    }

    @Override
    protected String doing(ServerLevel level) {
        if (task == null) return "waiting";
        return switch (task) {
            case CHARGE -> "charging_it";
            case STOKE -> "stoking";
            case TURN -> "turning";
            case DRAW -> "drawing";
            case BREAK -> "breaking_out";
            case WATCH -> "watching";
        };
    }
}
