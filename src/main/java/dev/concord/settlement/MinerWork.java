package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

/**
 * A miner's part of the work (WorkPlan has the rest). On shift with room in their hands: to the
 * mine (Mines#destination's spots round the controller), and down: they dig there (quicker with
 * skill) until their hands are full, then come up and carry it round the stockpiles the mine's rules
 * send each mineral to. The first time a miner goes down in a chunk their colony hasn't surveyed,
 * it's surveyed. A body is out of sight while it digs.
 */
public final class MinerWork extends WorkPlan {
    /** Digging is worked out a second at a time, not every tick. */
    private static final double DIG_EVERY = 20;

    private BlockPos mine;
    private boolean down;
    private int swings;
    /** Time underground not yet dug. */
    private double owed;

    @Override
    public Professions.Profession profession() {
        return Professions.MINER;
    }

    /** Whether they're underground right now (a body is out of sight). */
    public boolean down() {
        return down && target != null && step == Step.DIG;
    }

    @Override
    public boolean hidden() {
        return down();
    }

    @Override
    protected void drop(VillagerRecord v) {
        down = false;
    }

    @Override
    protected boolean pickAt(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, BlockPos here) {
        down = false;
        mine = here;
        boolean carrying = hands.carriedCount() > 0;
        if (haulOn(level, data, s, v, hands, at)) return true;
        if (hands.carriedCount() >= Mines.CARRY) return haul(level, data, s, v, hands, at) || wait("waiting");
        if (Mines.problem(level, here).isPresent()) return carrying && haul(level, data, s, v, hands, at) || wait("blocked");
        if (skipped(level, here)) return wait("unreachable");
        Access.Destination d = Mines.destination(level, here);
        if (d == null) return wait("unreachable");
        target = d;
        return go(Step.DIG);
    }

    /** Down the mine: digs while there's room in their hands, the shaft's open and they're on shift there. */
    @Override
    protected double work(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        BlockPos here = onShiftAt(level, v);
        if (here != null && here.equals(mine) && hands.carriedCount() < Mines.CARRY && Mines.problem(level, here).isEmpty()) {
            if (!down) {
                down = true;
                setStatus(v.id(), "digging");
                Colony c = data.colony(s.colonyId()).orElse(null);
                if (c != null && Mines.known(level, c, new ChunkPos(here)).isEmpty()) Mines.survey(level, c, new ChunkPos(here));
            }
            if (ticks > 0) {
                owed += ticks;
                if (owed >= DIG_EVERY) {
                    hands.carry(Mines.dig(level, data, s, v, here, owed));
                    owed = 0;
                }
                if (++swings % 20 == 0) hands.gesture();
            }
            if (hands.carriedCount() < Mines.CARRY) return ticks;
        }
        down = false;
        owed = 0;
        return NEXT;
    }

    @Override
    protected String doing(ServerLevel level) {
        return "going";
    }

    /** A mine that can't be got to: a breather. */
    @Override
    protected void gaveUp(ServerLevel level, VillagerRecord v) {
        if (step == Step.DIG) rest(level);
        down = false;
    }
}
