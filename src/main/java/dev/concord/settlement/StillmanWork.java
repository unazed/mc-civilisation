package dev.concord.settlement;

import dev.concord.block.TarStillBlockEntity;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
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

    /** What the still's at, looked up once a pick. */
    private String state = "";

    private final List<Duty> duties = List.of(
            when("breaking_out", t -> !full(t) && TarStills.setPitch(t.level(), t.here()) > 0, pieces(t -> BREAK_TICKS / skill(t), t -> {
                List<ItemStack> got = TarStills.breakOut(t.level(), t.here(), 1);
                if (got.isEmpty()) return false;
                t.hands().collect(t.level(), t.here(), got);
                t.hands().gesture();
                return !full(t);
            })),
            HAUL,
            stopIf(this::idle),
            when("charging_it", t -> state.equals("empty"), still((t, s) -> {
                if (s.batch().charge <= 0 && !s.charging()) s.charge(true);
            })),
            when("turning", t -> state.equals("to_turn"), still((t, s) -> s.turn(TarStills.current(s, TarStills.cuts(t.level(), t.here()))))),
            when("drawing", t -> state.equals("to_draw"), still((t, s) -> TarStills.draw(t.level(), t.here()))),
            duty("stoking", t -> !TarStills.wantsFuel(t.level(), t.here()) ? null
                    : TarStills.fuelInStock(t.level(), t.data(), t.s(), t.here()) ? by(t) : blocked("no_fuel"),
                    after(t -> Clamps.STACK_TICKS / skill(t), t -> {
                        if (TarStills.stoke(t.level(), t.data(), t.s(), t.here())) t.hands().gesture();
                    })),
            when("watching", t -> true, stay(WATCH_TICKS, this::running, (t, ticks) -> { })));

    @Override
    public Professions.Profession profession() {
        return Professions.STILLMAN;
    }

    @Override
    protected void begin(Turn t) {
        state = TarStills.state(t.level(), t.here());
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    /** Why there's nothing for them to do at it, if there isn't. */
    private String idle(Turn t) {
        if (TarStills.automatic(t.level(), t.here())) return "automatic";
        return switch (state) {
            case "no_heater", "charging" -> state;
            // Set pitch is warmed till it runs again, if there's a bay to draw it into.
            case "pitch_set" -> TarStills.wantsFuel(t.level(), t.here()) ? null : state;
            case "to_draw" -> TarStills.seen(t.level(), t.here()).bays().stream().anyMatch(b -> b.room() >= 1) ? null : "bay_full";
            default -> null;
        };
    }

    /** Whether it's running with nothing wanted of them but watching its head's thermometer. */
    private boolean running(Turn t) {
        String st = TarStills.state(t.level(), t.here());
        return (st.equals("distilling") || st.equals("heating")) && !TarStills.wantsFuel(t.level(), t.here())
                && TarStills.setPitch(t.level(), t.here()) <= 0;
    }

    private Duty when(String name, java.util.function.Predicate<Turn> due, Does does) {
        return duty(name, t -> due.test(t) ? by(t) : null, does);
    }

    private Access.Destination by(Turn t) {
        return spot(t, t.here(), () -> TarStills.destination(t.level(), t.here()));
    }

    /** Something done to the still itself, in a moment. */
    private static Does still(java.util.function.BiConsumer<Turn, TarStillBlockEntity> act) {
        return once(t -> {
            TarStillBlockEntity s = TarStills.entity(t.level(), t.here());
            if (s == null) return;
            act.accept(t, s);
            t.hands().gesture();
        });
    }

    private static double skill(Turn t) {
        return t.skill(Professions.STILLMAN.work());
    }
}
