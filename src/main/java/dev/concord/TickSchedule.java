package dev.concord;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.Births;
import dev.concord.settlement.Economy;
import dev.concord.settlement.Homes;
import dev.concord.settlement.Jobs;
import dev.concord.settlement.Productivity;
import dev.concord.settlement.Research;
import dev.concord.settlement.SettlementIntegrity;
import dev.concord.settlement.SettlementService;
import dev.concord.settlement.Shifts;
import dev.concord.settlement.Sleep;
import dev.concord.settlement.Stranded;
import dev.concord.settlement.Villagers;
import dev.concord.settlement.Walking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntSupplier;

/**
 * The server's tick in one place: every system that runs on a level's tick is a named step here,
 * run in the order written in {@link #STEPS}, and every cadence (every N ticks, at an offset) is
 * named here too, its offset chosen so the dear ones don't land on one tick. Each step gets the
 * level whose tick it is; a step only for the overworld says so.
 *
 * <p>Offsets over the 100-tick pass: each settlement's pass its own (from its id), Town Hall rooms
 * 25, research 50; the economy's prune 60 of 2400. Over a
 * second: liquids' half-second 3 and 13, power's check 4 and 14, heat 7, the soil view 11, liquids' second 18. Power
 * syncs every other tick. Block entities' own once-a-second jobs run in their own tick, before
 * these (blower 3, pump 7, wheel and windmill 0).
 *
 * <p>Goals aren't in here: a running goal is checked every other tick by its entity id (vanilla),
 * so a goal check never goes by the game time.
 */
public final class TickSchedule {
    private TickSchedule() {
    }

    /** How often something runs: on the ticks where (game time − offset) is a multiple of every. */
    public record Cadence(IntSupplier every, int offset) {
        static Cadence of(int every, int offset) {
            return new Cadence(() -> every, offset);
        }

        public boolean due(long time) {
            return Math.floorMod(time - offset, Math.max(1, every.getAsInt())) == 0;
        }
    }

    // ---- the cadences ----

    public static final Cadence EVERY_TICK = Cadence.of(1, 0);
    /** How long a settlement's pass is: what it hands out (work, sleep, an unseen villager's time) is this many ticks. */
    public static final int PASS_TICKS = 100;
    /**
     * A loaded settlement's pass: births, sleep, bodies, homes, jobs and work, walking, productivity,
     * hunger. Each settlement has its own offset over the pass, so settlements don't all pass on one
     * tick.
     */
    public static Cadence passOf(Settlement s) {
        return Cadence.of(PASS_TICKS, passOffset(s.id()));
    }

    /** A settlement's offset over the pass: from its id, so it stays put, spread by a multiplicative hash. */
    static int passOffset(java.util.UUID id) {
        long h = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        return (int) Math.floorMod((h * 0x9E3779B97F4A7C15L) >>> 32, (long) PASS_TICKS);
    }

    /** The economy forgets what belonged to settlements that are gone (overworld). */
    public static final Cadence PRUNE = Cadence.of(2400, 60);
    /** Every loaded Town Hall's room checked again, on top of the checks after block changes near one (config). */
    public static final Cadence TOWN_HALLS = new Cadence(() -> ConcordConfig.INTEGRITY_CHECK_TICKS.get(), 25);
    /** How long research's pass is (Research counts each as this many ticks of study). */
    public static final int RESEARCH_TICKS = 100;
    /** Research's pass: every colony's desks studied and its points spent. */
    public static final Cadence RESEARCH = Cadence.of(RESEARCH_TICKS, 50);
    /** Heat's step: bodies, rooms, flues. */
    public static final Cadence HEAT = Cadence.of(20, 7);
    /** Liquids' second: tanks written back, channels, readings, wells and intakes, the flue view. */
    public static final Cadence LIQUID_SECOND = Cadence.of(20, 18);
    /** Liquids' half-second: spills and bursts. */
    public static final Cadence LIQUID_HALF = Cadence.of(10, 3);
    /** Power: speeds sent to the parts' block entities. */
    public static final Cadence POWER_SYNC = Cadence.of(2, 0);
    /** Power: what's overstrained breaks, and the stress view goes to players looking. */
    public static final Cadence POWER_CHECK = Cadence.of(10, 4);
    /** The soil view goes to players holding the soil probe. */
    public static final Cadence SOIL_VIEW = Cadence.of(20, 11);
    /** The journal's tasks: each player's open entries looked at (held, researched, a structure standing near them). */
    public static final Cadence JOURNAL = Cadence.of(40, 23);

    // ---- the steps, in order ----

    private record Step(String name, Cadence when, Consumer<ServerLevel> run) {
    }

    private static final List<Step> STEPS = List.of(
            new Step("rooms touched", EVERY_TICK, SettlementIntegrity::touched),
            new Step("town halls", TOWN_HALLS, SettlementIntegrity::sweep),
            new Step("calendar", EVERY_TICK, TickSchedule::calendar),
            new Step("research", RESEARCH, TickSchedule::research),
            new Step("economy prune", PRUNE, TickSchedule::prune),
            new Step("settlements", EVERY_TICK, TickSchedule::settlements),
            new Step("flues", EVERY_TICK, dev.concord.heat.Flues::spread),
            new Step("heat", HEAT, dev.concord.heat.Heat::step),
            new Step("liquids", EVERY_TICK, dev.concord.liquid.Liquids::step),
            new Step("engines", EVERY_TICK, dev.concord.steam.Engines::step),
            new Step("condensers", EVERY_TICK, dev.concord.steam.Condensers::step),
            new Step("power", EVERY_TICK, dev.concord.power.Power::tick),
            new Step("soil view", SOIL_VIEW, dev.concord.settlement.Soils::view),
            new Step("journals", JOURNAL, dev.concord.settlement.Journals::step));

    public static void register(IEventBus bus) {
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel level) tick(level);
        });
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> HOMES.clear());
    }

    private static void tick(ServerLevel level) {
        long now = level.getGameTime();
        java.util.Map<String, long[]> m = measured;
        for (Step s : STEPS) {
            if (!s.when().due(now)) continue;
            if (m == null) {
                s.run().accept(level);
                continue;
            }
            long b = allocated(), t = System.nanoTime();
            s.run().accept(level);
            long took = System.nanoTime() - t;
            long[] a = m.computeIfAbsent(s.name(), k -> new long[4]);
            a[0] += took;
            a[1]++;
            a[2] = Math.max(a[2], took);
            a[3] += allocated() - b;
            if (thisTick != now) {
                thisTick = now;
                lastTick.clear();
            }
            lastTick.merge(s.name(), took, Long::sum);
        }
    }

    /** While measuring: the game time of the tick last run and each step's time in it (ns), for whoever finds that tick slow. */
    private static long thisTick = Long.MIN_VALUE;
    private static final java.util.Map<String, Long> lastTick = new java.util.LinkedHashMap<>();

    /** Each step's time in the tick just run (ns), while measuring: step → ns, dearest first. */
    public static java.util.List<java.util.Map.Entry<String, Long>> lastTick() {
        java.util.List<java.util.Map.Entry<String, Long>> es = new java.util.ArrayList<>(java.util.Map.copyOf(lastTick).entrySet());
        es.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        return es;
    }

    /** The bytes this thread has made so far (what the garbage collector has to clear), where the JVM says. */
    public static long allocated() {
        return THREADS instanceof com.sun.management.ThreadMXBean t ? t.getThreadAllocatedBytes(Thread.currentThread().threadId()) : 0;
    }

    private static final java.lang.management.ThreadMXBean THREADS = java.lang.management.ManagementFactory.getThreadMXBean();

    /** Each step's time (ns), runs and worst run while measuring is on (the stress tests); null when off, so nothing is counted. */
    private static volatile java.util.Map<String, long[]> measured;

    /** Starts measuring each step's time afresh, or stops. */
    public static void measure(boolean on) {
        measured = on ? new java.util.LinkedHashMap<>() : null;
    }

    /** What's been measured since measuring started (or last taken): step → {ns, runs, worst run's ns}, in step order; and starts again. */
    public static java.util.Map<String, long[]> takeMeasured() {
        java.util.Map<String, long[]> m = measured;
        if (m == null) return java.util.Map.of();
        measured = new java.util.LinkedHashMap<>();
        return m;
    }

    /** Which day of the week it is (overworld). */
    private static void calendar(ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD) Shifts.today(level);
    }

    private static void prune(ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD) dev.concord.settlement.Economy.prune(level.getServer());
    }

    private static void research(ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD) Research.tick(level.getServer());
    }

    /**
     * Every loaded settlement in this level, a settlement at a time: its pass when due (at its own
     * offset, a stage a tick over the first STAGES ticks of it), homes again when a bed was placed or
     * broken, and the economy every tick (its pass part on the pass's first tick). A settlement whose
     * Town Hall isn't loaded stands still.
     */
    private static void settlements(ServerLevel level) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        long now = level.getGameTime();
        for (Settlement s : List.copyOf(data.allSettlements())) {
            if (!s.dimension().equals(dim) || !level.isLoaded(s.townHall())) continue; // its time stands still
            int stage = (int) Math.floorMod(now - passOffset(s.id()), (long) PASS_TICKS);
            if (stage < STAGES) pass(level, data, s, stage);
            part("stranded", () -> Stranded.tick(level, data, s)); // a body or two a tick, each on its own tick
            if (stage != HOMES_STAGE && Homes.takeTouched(s.id())) timed("homes: a bed touched", () -> Homes.refresh(level, data, s)); // a bed was placed or broken
            Economy.tick(level, data, s, stage == 0);
        }
        timed("reach checks", () -> dev.concord.settlement.Farms.reachChecks(level));
    }

    /**
     * A settlement's pass is in stages, one a tick, in this order: on one tick, the pass of a busy
     * settlement took 13 ms (and over 100 at its worst), its parts each a few.
     */
    private static final int STAGES = 5, HOMES_STAGE = 1;
    /** The homes worked out in a pass's homes stage, for its productivity stage. */
    private static final java.util.Map<java.util.UUID, Homes.Result> HOMES = new java.util.HashMap<>();

    /** One stage of a settlement's pass. */
    private static void pass(ServerLevel level, ConcordData data, Settlement s, int stage) {
        switch (stage) {
            case 0 -> {
                part("births", () -> Births.tick(level, data, s));
                part("sleep", () -> Sleep.tick(level, data, s));
                part("bodies", () -> Villagers.embodyMissing(level, data, s));
            }
            case HOMES_STAGE -> {
                Homes.takeTouched(s.id());
                part("homes", () -> {
                    Homes.Result homes = Homes.refresh(level, data, s);
                    HOMES.put(s.id(), homes);
                    Homes.checkFromHall(level, data, s, homes.usable()); // beds are judged from the Town Hall alone
                });
            }
            case 2 -> part("jobs", () -> Jobs.tick(level, data, s));
            case 3 -> {
                part("clamps", () -> dev.concord.settlement.Clamps.tick(level, data, s));
                part("kilns", () -> dev.concord.settlement.Kilns.tick(level, data, s));
                part("ovens", () -> dev.concord.settlement.Beehives.tick(level, data, s));
                part("furnaces", () -> dev.concord.settlement.Smelters.tick(level, data, s));
                part("pens", () -> dev.concord.settlement.Pens.tick(level, data, s));
                part("markets", () -> dev.concord.settlement.Markets.tick(level, data, s));
                part("walking", () -> Walking.tick(level, data, s));
            }
            case 4 -> {
                Homes.Result homes = HOMES.remove(s.id()); // none: loaded part way through a pass
                if (homes != null) part("productivity", () -> Productivity.update(level, data, s, homes));
                part("claim", () -> dev.concord.settlement.Claims.tick(level, data, s));
            }
            default -> {
            }
        }
    }

    /** One part of a settlement's pass, counted as "pass: name" while measuring (the parts are in the settlements step). */
    private static void part(String name, Runnable run) {
        timed("pass: " + name, run);
    }

    /** A part of a step, counted by its own name while measuring (it's in its step's time too). */
    public static void timed(String name, Runnable run) {
        java.util.Map<String, long[]> m = measured;
        if (m == null) {
            run.run();
            return;
        }
        long b = allocated(), t = System.nanoTime();
        run.run();
        long took = System.nanoTime() - t;
        long[] a = m.computeIfAbsent(name, k -> new long[4]);
        a[0] += took;
        a[1]++;
        a[2] = Math.max(a[2], took);
        a[3] += allocated() - b;
        lastTick.merge(name, took, Long::sum);
    }

    public static boolean measuring() {
        return measured != null;
    }

    /** Time spent on something outside the steps (a villager's path search), counted by name while measuring. */
    public static void spent(String name, long nanos) {
        java.util.Map<String, long[]> m = measured;
        if (m == null) return;
        long[] a = m.computeIfAbsent(name, k -> new long[4]);
        a[0] += nanos;
        a[1]++;
        a[2] = Math.max(a[2], nanos);
        lastTick.merge(name, nanos, Long::sum);
    }
}
