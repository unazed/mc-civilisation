package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.BeehivePayload;
import dev.concord.network.BeehiveViewPayload;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A beehive coke oven (the approved mock-up): where it is (the top line, with a bar while it cokes;
 * open to the air, hover it to outline the gaps), a form of its burn (the charge, the heat inside and
 * in its walls, its doors and flue, the air and draught, the quench water, the coke to expect, and
 * whether it's kept going), a chart of its last three hours, its colliers, and how it shares out its
 * coke once Logistics is researched. Refreshes every second.
 */
public class BeehiveScreen extends WorkedScreen {
    private static final int LINE = 12, ROW = 13, CHART = 90, EMBER = 0xFFE07A30, BLUE = 0xFF8FC8FF;

    private BeehiveViewPayload view;
    private boolean outlined;
    private final Chart chart = new Chart(0.25, 3);

    private record Row(String label, Cell cell, List<Component> tip) {
        Row(String label, Cell cell) {
            this(label, cell, null);
        }
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 70, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell).tip(Row::tip));

    private final Table<Worker> workers = staffTable();

    public BeehiveScreen(BeehiveViewPayload view) {
        super(Component.translatable("block.concord.beehive_oven"));
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(BeehiveViewPayload view) {
        this.view = view;
        form.setRows(rows());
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
        return "concord.screen.beehive.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.beehive";
    }

    @Override
    protected String refreshKey() {
        return "beehive";
    }

    @Override
    protected List<Tab> own() {
        WorkedScreen ui = this;
        Part readings = new Part() {
            @Override
            public int height() {
                return form.height();
            }

            @Override
            public void render(GuiGraphics g, Rect r) {
                form.render(g, ui, r);
                int keepRow = form.height() / ROW - 1;
                if (new Rect(r.x(), r.y() + keepRow * ROW, r.w(), ROW).contains(mouseX(), mouseY())) {
                    tooltip(List.of(Component.translatable("concord.screen.beehive.tip.keep_going").withColor(GREY)));
                } else if (new Rect(r.x(), r.y() + 2 * ROW, r.w(), ROW).contains(mouseX(), mouseY())) {
                    BeehiveViewPayload.Heating h = view.body().gas().heating();
                    if (view.body().gas().byProduct()) {
                        tooltip(List.of(Rows.row("heaters", h.heaters()), Rows.row("gas_burnt", f1(h.burntGs())),
                                Rows.row("wall_heat", String.format(Locale.ROOT, "%.0f", h.kW())),
                                Component.translatable("concord.screen.beehive.tip.walls").withColor(GREY)));
                    } else {
                        tooltip(List.of(Component.translatable("concord.screen.beehive.tip.walls").withColor(GREY)));
                    }
                }
            }

            @Override
            public boolean click(Rect r, double x, double y, int button) {
                return form.click(ui, r, x, y, button);
            }
        };
        Part history = chart(() -> Component.translatable("concord.screen.beehive.chart"), CHART, chart,
                () -> HeatChart.panes(view.chart(), Float.NaN), HeatChart.CLOCK);
        return List.of(new Tab("burn", Component.translatable("concord.screen.clamp.tab.burn"), drawn(() -> LINE + 4 - GAP, this::head), readings, history));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.body().staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.clamp.workers", view.body().staff().workers().size(), view.body().staff().wanted()),
                table(workers));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.beehive.share.self";
    }

    private String state() {
        return view.body().burn().state();
    }

    private boolean burning() {
        return state().matches("catching|coking|warming|to_seal|too_cold");
    }

    private static String t(String key, Object... args) {
        return Component.translatable("concord.screen.beehive." + key, args).getString();
    }

    // ---- the form ----

    private static String celsius(float c) {
        return Float.isNaN(c) ? "—" : String.format(Locale.ROOT, "%.0f °C", c);
    }

    private List<Row> rows() {
        BeehiveViewPayload.Burn b = view.body().burn();
        BeehiveViewPayload.Charge c = view.body().charge();
        BeehiveViewPayload.Air a = view.body().air();
        BeehiveViewPayload.Quench q = view.body().quench();
        BeehiveViewPayload.Gas gas = view.body().gas();
        List<Row> out = new ArrayList<>();
        out.add(new Row(t("charge"), Cell.text(t("charge.value", c.beds(), c.coal()), WHITE)));
        out.add(new Row(t("inside"), Cell.text(celsius(b.insideC()), WHITE)));
        boolean relights = !Float.isNaN(b.wallsC()) && b.wallsC() + 273.15 >= dev.concord.sim.Coking.IGNITES;
        out.add(new Row(t("walls"), Cell.text(Float.isNaN(b.wallsC()) ? "—" : relights ? t("walls.hot", celsius(b.wallsC())) : celsius(b.wallsC()), WHITE)));
        String door = a.doors() == 0 ? t("door.none") : a.opened() ? t("door.opened") : gas.byProduct() ? t("door.sealed")
                : a.gap() > 0 ? t("door.gap", Math.round(a.gap() * 100)) : t("door.luted");
        out.add(new Row(t("door"), Cell.text(door, a.doors() == 0 ? RED : WHITE)));
        if (gas.byProduct()) {
            float flaring = Math.max(0, gas.rawGs() - gas.outGs());
            String off = gas.rawGs() <= 0.05f ? t("offtake.idle") : flaring > 0.05f
                    ? t("offtake.flaring", f1(gas.outGs()), f1(flaring)) : t("offtake.value", f1(gas.outGs()));
            out.add(new Row(t("offtake"), Cell.text(off, flaring > 0.05f ? EMBER : WHITE)));
        }
        out.add(new Row(t("flue"), Cell.text(t(a.flued() ? "flue.joined" : state().equals("capped") ? "flue.capped" : "flue.none"), a.flued() ? WHITE : RED)));
        if (a.flued()) out.add(new Row(t("air"), Cell.text(t("air.value", String.format(Locale.ROOT, "%.0f", a.grams()),
                String.format(Locale.ROOT, "%.1f", a.draught())), WHITE)));
        String quench = q.done() ? t("quench.done") : !q.piped() ? t("quench.none")
                : q.needs() > 0 ? t("quench.needs", Math.round(q.litres()), Math.round(q.needs())) : t("quench.held", Math.round(q.litres()));
        out.add(new Row(t("quench"), Cell.text(quench, q.piped() || q.done() ? WHITE : GREY)));
        out.add(new Row(t("expect"), Cell.text(gas.byProduct()
                ? t("expect.by_product", c.expect(), f1(gas.yield().gas()), f1(gas.yield().tar()), f1(gas.yield().liquor()))
                : t("expect.value", c.expect()), WHITE)));
        if (gas.byProduct()) {
            List<Component> options = List.of(Component.translatable("concord.screen.beehive.coking.high"),
                    Component.translatable("concord.screen.beehive.coking.low"));
            out.add(new Row(t("coking"), Cell.dropdown(options.get(b.low() ? 1 : 0).getString(), BLUE, options, b.low() ? 1 : 0,
                    i -> PacketDistributor.sendToServer(new BeehivePayload(view.pos(), view.body().burn().keepGoing(), i == 1))),
                    List.of(Component.translatable("concord.screen.beehive.coking.tip"))));
        }
        out.add(new Row(t("keep_going"), Cell.toggle(b.keepGoing(), () ->
                PacketDistributor.sendToServer(new BeehivePayload(view.pos(), !view.body().burn().keepGoing(), view.body().burn().low())))));
        return out;
    }

    private static String f1(float v) {
        return String.format(Locale.ROOT, "%.1f", v);
    }

    // ---- the top line ----

    private Component headline() {
        BeehiveViewPayload.Charge c = view.body().charge();
        String key = "concord.screen.beehive.state." + state();
        return switch (state()) {
            case "open" -> Component.translatable(key, c.leaks().size());
            default -> Component.translatable(key);
        };
    }

    private int headColour() {
        return switch (state()) {
            case "open", "no_charge", "no_flue", "capped", "too_big" -> RED;
            case "catching", "coking", "to_quench", "warming", "to_seal" -> EMBER;
            case "too_cold" -> RED;
            default -> WHITE;
        };
    }

    /** The state it's in, with how far through a burn. */
    private void head(GuiGraphics g, Rect r) {
        int left = r.x(), headY = r.y();
        Component head = headline();
        text(g, head, left, headY + 2, r.w(), headColour());
        if (burning() && font.width(head) < 184) {
            int bx = left + 190, bw = 90, by = headY + 3;
            double p = view.body().burn().progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, r.right() - font.width(pct), headY + 2, GREY);
        }
        boolean overHead = new Rect(left, headY, font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.beehive.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }
    }
}
