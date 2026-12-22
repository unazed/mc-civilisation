package dev.concord.settlement;

import dev.concord.block.ShaftFurnaceBlockEntity;
import dev.concord.sim.Professions;
import net.minecraft.world.item.ItemStack;

import java.util.List;

/**
 * A smelter's part of the work (WorkPlan has the rest), at a shaft furnace (Smelters): done, they tap
 * it and carry off its copper and slag; empty, they charge it from the stockpiles, ore and charcoal
 * a load at a time, and light it once it holds a charge worth lighting; while it burns they work the
 * blower at its tuyere, if one stands there with no shaft to it, and otherwise there's nothing to tend.
 */
public final class SmelterWork extends WorkPlan {
    /** A spell at the blower, before a breather. */
    private static final double BLOW_TICKS = 600;

    /** What the furnace is at, looked up once a pick. */
    private String state = "";

    private final List<Duty> duties = List.of(
            when("tapping", t -> state.equals("to_tap") && roomFor(t), after(t -> Clamps.OPEN_TICKS / skill(t), t -> {
                List<ItemStack> got = Smelters.tap(t.level(), t.s(), t.here());
                if (!got.isEmpty()) t.hands().collect(t.level(), t.here(), got);
                t.hands().gesture();
            })),
            HAUL,
            stopIf(t -> Smelters.problem(t.level(), t.data(), t.here()).orElse(null)),
            when("blowing", this::blows, stay(BLOW_TICKS, this::blows, (t, ticks) -> Smelters.watch(t.level(), t.here(), ticks))),
            stopIf(t -> state.equals("smelting") || state.equals("catching") ? state : null),
            stopIf(t -> state.equals("charging") && !Smelters.setting(t.level(), t.here()).keepGoing() ? "not_kept" : null),
            duty("charging", t -> {
                if (!state.equals("charging")) return null;
                int[] shortOf = Smelters.shortOf(t.level(), t.here());
                boolean[] stock = Smelters.inStock(t.level(), t.data(), t.s(), t.here());
                if (shortOf[0] > 0 && stock[0] || shortOf[1] > 0 && stock[1] && wantsCharcoal(t)) return by(t);
                if (Smelters.charged(t.level(), t.data(), t.s(), t.here())) return null;
                return blocked(shortOf[0] > 0 && !stock[0] ? "no_ore" : "no_charcoal");
            }, pieces(t -> Clamps.STACK_TICKS / skill(t), t -> {
                if (!Smelters.fill(t.level(), t.data(), t.s(), t.here())) return false;
                t.hands().gesture();
                return true;
            })),
            when("lighting", t -> true, once(t -> {
                if (Smelters.light(t.level(), t.data(), t.here(), false) == null) t.hands().gesture();
            })));

    @Override
    public Professions.Profession profession() {
        return Professions.SMELTER;
    }

    @Override
    protected void begin(Turn t) {
        state = Smelters.state(t.level(), t.data(), t.here());
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    /** Whether it burns with a blower at a tuyere that only a hand works. */
    private boolean blows(Turn t) {
        ShaftFurnaceBlockEntity k = Smelters.entity(t.level(), t.here());
        if (k == null || k.burn().phase != dev.concord.sim.Smelting.Phase.BURNING) return false;
        boolean[] b = k.blowers();
        return b[0] && !b[1];
    }

    /** Whether charcoal's still wanted for the ore that's in it (or to come). */
    private static boolean wantsCharcoal(Turn t) {
        ShaftFurnaceBlockEntity k = Smelters.entity(t.level(), t.here());
        if (k == null) return false;
        int[] shortOf = Smelters.shortOf(t.level(), t.here());
        boolean more = shortOf[0] > 0 && Smelters.inStock(t.level(), t.data(), t.s(), t.here())[0];
        return k.charcoal() < Smelters.charcoalFor(t.level(), t.here(), more || shortOf[0] <= 0 ? k.holds() : k.ore());
    }

    /** Whether their hands have room for what tapping it gives: empty hands take it whatever it is. */
    private static boolean roomFor(Turn t) {
        ShaftFurnaceBlockEntity k = Smelters.entity(t.level(), t.here());
        if (k == null) return false;
        int[] gives = k.tapped();
        return t.hands().carriedCount() == 0 || t.hands().fits(gives[0] + gives[1]);
    }

    private Duty when(String name, java.util.function.Predicate<Turn> due, Does does) {
        return duty(name, t -> due.test(t) ? by(t) : null, does);
    }

    private Access.Destination by(Turn t) {
        return spot(t, t.here(), () -> Smelters.destination(t.level(), t.here()));
    }

    private static double skill(Turn t) {
        return t.skill(Professions.SMELTER.work());
    }

    @Override
    public double reach() {
        return hauling() ? super.reach() : Smelters.REACH;
    }
}
