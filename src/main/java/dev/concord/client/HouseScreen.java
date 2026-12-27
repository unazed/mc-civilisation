package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Table;
import dev.concord.network.FarmViewPayload;
import dev.concord.network.HouseViewPayload;
import dev.concord.network.HouseViewPayload.Slot;
import dev.concord.sim.Housing;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A House: its floor and how many it sleeps, its quality and what that's made of, then each bed with who lives there or why it doesn't
 * count (click one to see it in the world, red if it has a problem); and, on its own tab, what its fire may burn.
 */
public class HouseScreen extends WorkedScreen {
    // Same order as Homes.State.
    private static final String[] STATES = {"home", "free", "over_capacity", "no_floor", "unreachable"};
    private static final int[] COLOURS = {GREEN, WHITE, AMBER, RED, RED};

    private HouseViewPayload view;

    /** A line of its form; adds: what a part of its quality adds or takes off (NaN: it isn't one). */
    private record Row(String key, Component value, int colour, double adds, List<Component> tip) {
        long percent() {
            return Double.isNaN(adds) ? 0 : Math.round(adds * 100);
        }
    }

    private final Table<Row> form = new Table<Row>(Row::key).form().rowHeight(12)
            .column(new Table.Column<Row>(Component.empty(), 106,
                    r -> (Double.isNaN(r.adds()) ? "" : "  ") + Component.translatable("concord.screen.house.row." + r.key()).getString()).colour(r -> GREY).tip(Row::tip))
            .column(new Table.Column<Row>(Component.empty(), 90, r -> r.value().getString()).colour(Row::colour).tip(Row::tip))
            .column(new Table.Column<Row>(Component.empty(), 0, r -> Double.isNaN(r.adds()) ? ""
                    : (r.percent() > 0 ? "+" : r.percent() < 0 ? "−" : "") + Math.abs(r.percent()) + "%")
                    .colour(r -> r.percent() > 0 ? GREEN : r.percent() < 0 ? AMBER : GREY).tip(Row::tip));

    private final Table<Slot> beds = new Table<Slot>(Slot::head).headerless().unselectable()
            .empty(Component.translatable("concord.screen.house.no_beds"))
            .column(new Table.Column<Slot>(Component.empty(), 106, s -> s.head().getX() + " " + s.head().getY() + " " + s.head().getZ())
                    .colour(s -> GREY).click((s, cell, mx, button) -> show(s)))
            .column(new Table.Column<Slot>(Component.empty(), 0, s -> s.state() == 0 ? s.resident()
                    : Component.translatable("concord.screen.house.state." + STATES[s.state()]).getString())
                    .colour(s -> COLOURS[s.state()]).click((s, cell, mx, button) -> show(s)));

    public HouseScreen(HouseViewPayload view) {
        super(Component.translatable("block.concord.house"));
        update(view);
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(HouseViewPayload view) {
        this.view = view;
        form.setRows(rows());
        beds.setRows(view.slots());
    }

    @Override
    protected String name() {
        return view.name();
    }

    @Override
    protected String settlement() {
        return view.settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.house.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.house";
    }

    @Override
    protected String refreshKey() {
        return "house";
    }

    @Override
    protected List<Tab> own() {
        return List.of(new Tab("house", Component.translatable("block.concord.house"), table(form),
                        table(() -> Component.translatable("concord.screen.house.beds", view.slots().size()), beds)),
                fuel(view.fuels()));
    }

    @Override
    protected Tab workers() {
        return null;
    }

    @Override
    protected FarmViewPayload.Sharing sharing() {
        return null;
    }

    @Override
    protected Button second() {
        return dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.house.show_problems"), b -> {
            ClientState.highlight(problems(), true);
            onClose();
        }).build();
    }

    @Override
    protected boolean secondShown() {
        return !problems().isEmpty();
    }

    private static boolean problem(Slot s) {
        return s.state() >= 2;
    }

    private List<BlockPos> problems() {
        List<BlockPos> out = new ArrayList<>();
        for (Slot s : view.slots()) {
            if (problem(s)) {
                out.add(s.head());
                out.add(s.foot());
            }
        }
        return out;
    }

    /** Shows a bed, and steps out of the way so it can be seen. */
    private void show(Slot s) {
        ClientState.highlight(List.of(s.head(), s.foot()), problem(s));
        onClose();
    }

    private static Component t(String key, Object... args) {
        return Component.translatable("concord.screen.house." + key, args);
    }

    private static Row row(String key, Component value, int colour, List<Component> tip) {
        return new Row(key, value, colour, Double.NaN, tip);
    }

    private List<Row> rows() {
        double first = view.rule().first(), extra = view.rule().extra();
        var living = view.living();
        double lit = living.light(), warm = living.celsius();
        int people = Math.max(1, living.people());
        Housing.Quality q = Housing.quality(lit, warm, view.floorArea(), people, first, extra);
        double next = first + extra * view.capacity(); // floor for one more
        return List.of(
                row("floor", t("m2", view.floorArea()), WHITE, null),
                row("capacity", Component.literal(String.valueOf(view.capacity())), view.capacity() > 0 ? WHITE : RED,
                        List.of(Rows.row("floor_first", fmt(first)), Rows.row("floor_each", fmt(extra)), Rows.row("floor_next", (int) Math.ceil(next - 1e-9)))),
                row("quality", Component.literal(Math.round(q.factor() * 100) + "%"), q.factor() >= 1 ? GREEN : AMBER, null),
                new Row("light", t("light." + (lit <= Housing.DARK ? "dark" : lit < 7 ? "dim" : lit < Housing.BRIGHT ? "lit" : "bright")), WHITE, q.light(),
                        List.of(Rows.row("light", fmt1(lit)), Rows.row("best_light", fmt(Housing.BRIGHT)))),
                new Row("warmth", t("celsius", Math.round(warm)), WHITE, q.warmth(), List.of(Rows.row("best_warmth", fmt(Housing.WARM)))),
                new Row("space", t("each", fmt1(view.floorArea() / (double) people)), WHITE, q.space(),
                        List.of(Rows.row("best_space", (int) Math.ceil(Housing.ROOMY * Housing.least(people, first, extra) - 1e-9), people))));
    }

    private static String fmt1(double v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    private static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((long) v) : fmt1(v);
    }
}
