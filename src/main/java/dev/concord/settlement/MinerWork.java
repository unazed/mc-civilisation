package dev.concord.settlement;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * What a miner does, the same with a body or without. On shift with room in their hands: to the
 * mine, and down: they dig there (quicker with skill) until their hands are full, then come up
 * and carry it round the stockpiles the mine's rules send each mineral to. Off shift, only
 * carrying up what they hold. The first time a miner goes down in a chunk their colony hasn't
 * surveyed, it's surveyed.
 *
 * <p>It picks a place to go ({@link #target}); whoever runs it gets the miner there (a body walks,
 * Unseen charges the walk's time) and then calls {@link #arrive}, which keeps them digging (the
 * ticks used) while there's room. A body is out of sight while it digs (MineWorkGoal).
 */
public final class MinerWork {
    /** A breather after a haul, or with nothing to do; how long a place that couldn't be used is left alone (ticks). */
    public static final int REST_TICKS = 100, SKIP_TICKS = 600;

    public enum Phase { DIG, HAUL }

    private Phase phase;
    private Access.Destination target;
    private BlockPos mine;
    private boolean down;
    private final ArrayDeque<Logistics.Stop> stops = new ArrayDeque<>();
    private final Set<BlockPos> visited = new HashSet<>();
    private final Map<BlockPos, Long> skip = new HashMap<>();
    private boolean spilled;
    private long planAfter, restUntil;
    private int swings;
    private String waiting;
    /** Time underground not yet dug: digging is worked out a second at a time, not every tick. */
    private double owed;
    private static final double DIG_EVERY = 20;

    public Access.Destination target() {
        return target;
    }

    public Phase phase() {
        return phase;
    }

    /** Whether they're underground right now (a body is out of sight). */
    public boolean down() {
        return down && target != null && phase == Phase.DIG;
    }

    public boolean resting(ServerLevel level) {
        return level.getGameTime() < restUntil;
    }

    public void rest(ServerLevel level) {
        restUntil = Math.max(restUntil, level.getGameTime() + REST_TICKS);
    }

    /** The mine they're on shift at right now, or null. */
    public static BlockPos onShiftAt(ServerLevel level, VillagerRecord v) {
        BlockPos w = Shifts.workingAt(level, v);
        return w != null && Mines.isMine(level, w) ? w : null;
    }

    private Set<BlockPos> skipped(ServerLevel level) {
        long now = level.getGameTime();
        Set<BlockPos> out = new HashSet<>();
        skip.forEach((pos, until) -> {
            if (until > now) out.add(pos);
        });
        skip.values().removeIf(until -> until <= now);
        return out;
    }

    /** What to do next, and where (false: nothing, and the status says what they wait for). */
    public boolean choose(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        target = null;
        down = false;
        boolean ok = !resting(level) && pick(level, data, s, v, hands, at);
        if (!ok) target = null;
        Mines.setStatus(v.id(), ok ? (phase == Phase.DIG ? "going" : "hauling") : waiting);
        return ok;
    }

    private boolean pick(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        waiting = null;
        boolean carrying = hands.carriedCount() > 0;
        if (!carrying) {
            stops.clear();
            visited.clear();
            spilled = false;
        }
        BlockPos here = onShiftAt(level, v);
        BlockPos job = here != null ? here : Mines.of(level, data, v);
        if (job == null) return false; // not a miner: what they hold is someone else's work to carry
        mine = job;
        if (carrying && !stops.isEmpty() && planned(level, data, s, job, hands, at)) return go(Phase.HAUL);
        if (here == null) return carrying && planned(level, data, s, job, hands, at) && go(Phase.HAUL);
        if (hands.carriedCount() >= Mines.CARRY) {
            if (planned(level, data, s, job, hands, at)) return go(Phase.HAUL);
            return wait("waiting");
        }
        if (Mines.problem(level, here).isPresent()) {
            if (carrying && planned(level, data, s, job, hands, at)) return go(Phase.HAUL);
            return wait("blocked");
        }
        if (skipped(level).contains(here)) return wait("unreachable");
        Access.Destination d = Mines.destination(level, here);
        if (d == null) return wait("unreachable");
        target = d;
        return go(Phase.DIG);
    }

    private boolean wait(String status) {
        waiting = status;
        return false;
    }

    private boolean go(Phase to) {
        phase = to;
        return true;
    }

    /** Stops: what they were doing is dropped, and they come up. */
    public void stop(VillagerRecord v) {
        target = null;
        down = false;
        Mines.setStatus(v.id(), waiting);
    }

    public String describe() {
        return target == null || phase == null ? "mine work" : "mine work: " + phase.name().toLowerCase() + " at " + target.key().toShortString();
    }

    /**
     * At the target, with up to ticks of time there. Returns the ticks used staying on (digging),
     * or 0 when the visit's done: then the next target is picked (null: none, for now).
     */
    public double arrive(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at, double ticks) {
        switch (phase) {
            case DIG -> {
                BlockPos here = onShiftAt(level, v);
                if (here != null && here.equals(mine) && hands.carriedCount() < Mines.CARRY && Mines.problem(level, here).isEmpty()) {
                    if (!down) {
                        down = true;
                        Mines.setStatus(v.id(), "digging");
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
            }
            case HAUL -> {
                deliver(level, data, s, v, hands, at);
                if (stops.isEmpty()) { // the haul's over: a breather
                    rest(level);
                    stop(v);
                    return 0;
                }
            }
        }
        next(level, data, s, v, hands, at);
        return 0;
    }

    /** A walk that can't be made: the place is left alone for a while, and a stop there is dropped. */
    public void giveUp(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (target != null) skip.put(target.key(), level.getGameTime() + SKIP_TICKS);
        if (phase == Phase.HAUL) stops.poll();
        if (phase == Phase.DIG) rest(level);
        down = false;
        next(level, data, s, v, hands, at);
    }

    private void next(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        if (!choose(level, data, s, v, hands, at)) {
            target = null;
            rest(level);
        }
    }

    /**
     * The next stop of the haul, planning one from what they hold if none is under way. False once
     * there's nowhere to go: then the haul is over, and what no stockpile had room for is thrown away.
     */
    private boolean planned(ServerLevel level, ConcordData data, Settlement s, BlockPos mine, Carrier hands, BlockPos at) {
        if (stops.isEmpty()) {
            if (level.getGameTime() < planAfter) return false;
            Logistics.Round round = Logistics.round(level, data, s, mine, at, hands.carried(), visited, skipped(level));
            stops.addAll(round.stops());
            if (stops.isEmpty()) {
                if (round.full() && !round.spare().isEmpty()) Logistics.discard(hands, round.spare());
                else planAfter = level.getGameTime() + SKIP_TICKS;
                visited.clear();
                spilled = false;
                return false;
            }
        }
        target = stops.peek().at();
        return true;
    }

    /** Beside a stockpile: puts this stop's share in, and plans on past it if something didn't fit. */
    private void deliver(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos at) {
        Logistics.Stop stop = stops.poll();
        if (stop == null) return;
        int before = hands.carriedCount();
        spilled |= Logistics.unload(level, hands, stop) > 0;
        visited.add(stop.store());
        if (hands.carriedCount() < before) hands.gesture();
        if (!stops.isEmpty()) return;
        planAfter = 0;
        BlockPos job = Mines.of(level, data, v);
        if (spilled && hands.carriedCount() > 0 && job != null && planned(level, data, s, job, hands, at)) return;
        visited.clear();
        spilled = false;
    }
}
