package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Charring;
import dev.concord.sim.Professions;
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
    /** A watch, before a breather. */
    private static final double WATCH_TICKS = 600;

    /** The charge they're working: a clamp's, a kiln's or a coke oven's. What's done to it is the same at each. */
    private Charge charge = Clamps.CHARGE;
    /** What it's at, looked up once a pick: a clamp's phase, a kiln's or an oven's state. */
    private Charring.Phase phase;
    private String state = "";

    // ---- what's done to a charge ----

    /** Opened a cell at a time, while their hands have room for the next. */
    private final Does open = pieces(t -> Clamps.OPEN_TICKS / skill(t), t -> {
        List<BlockPos> left = charge.ready(t.level(), t.data(), t.here());
        if (left.isEmpty() || !fits(t.hands(), charge.nextShare(t.level(), t.here()))) return false;
        List<ItemStack> got = charge.take(t.level(), t.data(), t.s(), t.here(), left.get(0), Clamps.OPEN_TICKS / skill(t));
        if (got != null && !got.isEmpty()) t.hands().collect(t.level(), t.here(), got);
        t.hands().gesture();
        return !full(t) && left.size() > 1;
    });

    /** Filled a cell at a time from the stockpiles. */
    private final Does stack = pieces(t -> Clamps.STACK_TICKS / skill(t), t -> {
        List<BlockPos> left = charge.missing(t.level(), t.data(), t.here());
        if (left.isEmpty() || !charge.put(t.level(), t.data(), t.s(), t.here(), left.get(0))) return false;
        t.hands().gesture();
        return left.size() > 1;
    });

    private final Does light = once(t -> {
        if (charge.light(t.level(), t.data(), t.s(), t.here()) == null) t.hands().gesture();
    });

    /** Watched while it burns (the share watched is more charcoal; a kiln holds its heat only while someone does). */
    private final Does watch = stay(WATCH_TICKS, t -> charge.burning(t.level(), t.data(), t.here()),
            (t, ticks) -> charge.watch(t.level(), t.data(), t.here(), ticks));

    private final Says taking = t -> charge.taking(), filling = t -> charge.filling(), watching = t -> charge.watching();

    // ---- when each is due ----

    /** A clamp: opened once it's out, the charcoal carried off, logs stacked where the charge was, lit, and watched while it burns. */
    private final List<Duty> clamp = List.of(
            when(taking, t -> !lit() && !full(t) && !Clamps.charred(t.level(), t.data(), t.here()).isEmpty(), open),
            HAUL,
            stopIf(t -> lit() && phase != Charring.Phase.BURNING ? "cooling" : null),
            when(watching, t -> lit(), watch),
            duty(filling, t -> Clamps.missing(t.level(), t.data(), t.here()).isEmpty() ? null
                    : Clamps.logs(t.level(), t.data(), t.s(), t.here()).isEmpty() ? blocked("no_logs") : by(t), stack),
            duty("lighting", t -> {
                Charring.Scan scan = Clamps.scan(t.level(), t.here());
                if (scan.charge().isEmpty()) return blocked("no_charge");
                return scan.sealed() ? by(t) : blocked("open");
            }, light));

    /**
     * A kiln: while it burns they work its vents (it holds the heat set only while someone does);
     * sealed, they wait for it to cool; then as at a clamp.
     */
    private final List<Duty> kiln = List.of(
            when(taking, t -> state.equals("to_open") && fits(t.hands(), Kilns.nextShare(t.level(), t.here())), open),
            HAUL,
            when(watching, t -> state.equals("drying") || state.equals("charring"), watch),
            stopIf(t -> state.equals("cooling") ? state : null),
            duty(filling, t -> !state.equals("restacking") ? null
                    : Kilns.logs(t.level(), t.data(), t.s(), t.here()).isEmpty() ? blocked("no_logs") : by(t), stack),
            stopIf(t -> state.equals("ready") || state.equals("out") ? null : state),
            when("lighting", t -> true, light));

    /**
     * A beehive oven: while it cokes there's nothing to tend (it runs as hot as it burns); done,
     * they quench it with the water piped to its doors, then draw the coke and carry it off; kept
     * going, they lay coal where the beds were and light it (unless its walls are still hot enough
     * to). A by-product oven is sealed once its walls are hot, its door opened to warm it if it's cold.
     */
    private final List<Duty> oven = List.of(
            when("sealing", t -> state.equals("to_seal"), once(t -> doors(t, false))),
            when("unsealing", t -> state.equals("too_cold"), once(t -> doors(t, true))),
            when("quenching", t -> state.equals("to_quench"), after(t -> Clamps.OPEN_TICKS / skill(t), t -> {
                Beehives.quench(t.level(), t.here());
                t.hands().gesture();
            })),
            when(taking, t -> state.equals("to_draw") && fits(t.hands(), Beehives.nextShare(t.level(), t.here())), open),
            HAUL,
            stopIf(t -> state.equals("coking") || state.equals("catching") || state.equals("warming") ? state : null),
            duty(filling, t -> !state.equals("charging") ? null
                    : Beehives.coals(t.level(), t.data(), t.s(), t.here()).isEmpty() ? blocked("no_coal") : by(t), stack),
            stopIf(t -> state.equals("ready") || state.equals("out") ? null : state.equals("no_charge") ? "no_coal_laid" : state),
            when("lighting", t -> true, light));

    @Override
    public Professions.Profession profession() {
        return Professions.COLLIER;
    }

    @Override
    protected void begin(Turn t) {
        Charge of = KindRules.at(t.level(), t.here()).charge();
        charge = of == null ? Clamps.CHARGE : of;
        if (charge == Kilns.CHARGE) state = Kilns.state(t.level(), t.data(), t.here());
        else if (charge == Beehives.CHARGE) state = Beehives.state(t.level(), t.data(), t.here());
        else phase = Clamps.burn(t.level(), t.data(), t.here()).phase(t.level().getGameTime());
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return charge == Kilns.CHARGE ? kiln : charge == Beehives.CHARGE ? oven : clamp;
    }

    /** A duty done from the spots round the charge, when it's due. */
    private Duty when(Says name, java.util.function.Predicate<Turn> due, Does does) {
        return duty(name, t -> due.test(t) ? by(t) : null, does);
    }

    private Duty when(String name, java.util.function.Predicate<Turn> due, Does does) {
        return when(t -> name, due, does);
    }

    private Access.Destination by(Turn t) {
        return spot(t, t.here(), () -> charge.destination(t.level(), t.here()));
    }

    private boolean lit() {
        return phase == Charring.Phase.BURNING || phase == Charring.Phase.COOLING || phase == Charring.Phase.DONE;
    }

    private static double skill(Turn t) {
        return t.skill(Professions.COLLIER.work());
    }

    /** Whether so many more go in their hands: empty hands take a bed whatever it holds, else only what's still room for. */
    private static boolean fits(Carrier hands, int more) {
        return hands.carriedCount() == 0 || hands.fits(more);
    }

    private static void doors(Turn t, boolean open) {
        Beehives.doors(t.level(), t.here(), open);
        t.hands().gesture();
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : charge.reach();
    }
}
