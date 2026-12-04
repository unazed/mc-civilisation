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
 * <p>Offsets over the 100-tick pass: the settlement pass 0, Town Hall rooms 25, research 50. Over a
 * second: liquids' half-second 3 and 13, power's check 4 and 14, heat 7, liquids' second 18. Power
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
    /** A loaded settlement's pass: births, sleep, bodies, homes, jobs and work, walking, productivity, hunger. */
    public static final Cadence PASS = Cadence.of(PASS_TICKS, 0);
    /** The economy forgets what belonged to settlements that are gone (a pass tick: 2400 is a multiple of the pass). */
    public static final Cadence PRUNE = Cadence.of(2400, 0);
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

    // ---- the steps, in order ----

    private record Step(String name, Cadence when, Consumer<ServerLevel> run) {
    }

    private static final List<Step> STEPS = List.of(
            new Step("rooms touched", EVERY_TICK, SettlementIntegrity::touched),
            new Step("town halls", TOWN_HALLS, SettlementIntegrity::sweep),
            new Step("calendar", EVERY_TICK, TickSchedule::calendar),
            new Step("research", RESEARCH, TickSchedule::research),
            new Step("settlements", EVERY_TICK, TickSchedule::settlements),
            new Step("heat", HEAT, dev.concord.heat.Heat::step),
            new Step("liquids", EVERY_TICK, dev.concord.liquid.Liquids::step),
            new Step("power", EVERY_TICK, dev.concord.power.Power::tick));

    public static void register(IEventBus bus) {
        bus.addListener(LevelTickEvent.Post.class, e -> {
            if (e.getLevel() instanceof ServerLevel level) tick(level);
        });
    }

    private static void tick(ServerLevel level) {
        long now = level.getGameTime();
        for (Step s : STEPS) if (s.when().due(now)) s.run().accept(level);
    }

    /** Which day of the week it is (overworld). */
    private static void calendar(ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD) Shifts.today(level);
    }

    private static void research(ServerLevel level) {
        if (level.dimension() == Level.OVERWORLD) Research.tick(level.getServer());
    }

    /**
     * Every loaded settlement in this level, a settlement at a time: its pass when due, homes again
     * when a bed was placed or broken, and the economy every tick. A settlement whose Town Hall
     * isn't loaded stands still.
     */
    private static void settlements(ServerLevel level) {
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        boolean pass = PASS.due(level.getGameTime());
        for (Settlement s : List.copyOf(data.allSettlements())) {
            if (!s.dimension().equals(dim) || !level.isLoaded(s.townHall())) continue; // its time stands still
            if (pass) pass(level, data, s);
            else if (Homes.takeTouched(s.id())) Homes.refresh(level, data, s); // a bed was placed or broken
            Economy.tick(level, data, s, pass);
        }
    }

    /** A settlement's pass, in this order. */
    private static void pass(ServerLevel level, ConcordData data, Settlement s) {
        Births.tick(level, data, s);
        Sleep.tick(level, data, s);
        Villagers.embodyMissing(level, data, s);
        Homes.takeTouched(s.id());
        Homes.Result homes = Homes.refresh(level, data, s);
        Homes.checkFromHall(level, data, s, homes.usable()); // beds are judged from the Town Hall alone
        Stranded.tick(level, data, s);
        Jobs.tick(level, data, s);
        Walking.tick(level, data, s);
        Productivity.update(level, data, s, homes);
    }
}
