package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.List;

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

    private final Duty dig = duty("going", t -> spot(t, t.here(), () -> Mines.destination(t.level(), t.here())), this::dig);

    /** Full hands are carried off; a shaft that isn't open is waited on (what's in hand carried off meanwhile); else down. */
    private final List<Duty> duties = List.of(
            haul(this::full),
            stopIf(t -> full(t) ? "waiting" : null),
            haul(this::shut),
            stopIf(t -> shut(t) ? "blocked" : null),
            dig);

    @Override
    public Professions.Profession profession() {
        return Professions.MINER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    @Override
    protected void begin(Turn t) {
        down = false;
        mine = t.here();
    }

    private boolean shut(Turn t) {
        return Mines.problem(t.level(), t.here()).isPresent();
    }

    /** Whether they're underground right now (a body is out of sight). */
    public boolean down() {
        return down && on(dig);
    }

    @Override
    public boolean hidden() {
        return down();
    }

    @Override
    protected void drop(VillagerRecord v) {
        down = false;
    }

    /** Down the mine: digs while there's room in their hands, the shaft's open and they're on shift there. */
    private double dig(Turn t, double ticks) {
        BlockPos here = t.here();
        if (here != null && here.equals(mine) && t.hands().room() > 0 && !shut(t)) {
            if (!down) {
                down = true;
                setStatus(t.v().id(), "digging");
                Colony c = t.data().colony(t.s().colonyId()).orElse(null);
                if (c != null && Mines.known(t.level(), c, new ChunkPos(here)).isEmpty()) Mines.survey(t.level(), c, new ChunkPos(here));
            }
            if (ticks > 0) {
                owed += ticks;
                if (owed >= DIG_EVERY) {
                    Mines.owe(t.v().id(), t.hands().carry(Mines.dig(t.level(), t.data(), t.s(), t.v(), here, owed)));
                    owed = 0;
                }
                if (++swings % 20 == 0) t.hands().gesture();
            }
            if (t.hands().room() > 0) return ticks;
        }
        down = false;
        owed = 0;
        return NEXT;
    }

    /** A mine that can't be got to: a breather. */
    @Override
    protected void gaveUp(ServerLevel level, VillagerRecord v) {
        if (!hauling()) rest(level);
        down = false;
    }
}
