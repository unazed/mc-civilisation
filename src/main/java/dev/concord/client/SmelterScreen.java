package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.network.SmelterPayload;
import dev.concord.network.SmelterViewPayload;
import dev.concord.network.StaffView.Worker;
import dev.concord.sim.Smelting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A shaft furnace (the approved mock-up, 2026-12-22): where it is (the top line, with a bar while it
 * smelts; open to the air, hover it to outline the gaps), a form of its smelt (the charge, the heat
 * inside and in its walls, its tuyeres and their blower, its flue, the air and draught, what to
 * expect, the charcoal to an ore and whether it's kept going), a chart of its last three hours, its
 * smelters, and how it shares out its copper once Logistics is researched. Refreshes every second.
 */
public class SmelterScreen extends WorkedScreen {
    private static final int LINE = 12, ROW = 13, CHART = 90, EMBER = 0xFFE07A30;

    private SmelterViewPayload view;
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

    public SmelterScreen(SmelterViewPayload view) {
        super(Component.translatable("block.concord.shaft_furnace"));
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(SmelterViewPayload view) {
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
        return "concord.screen.furnace.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.furnace";
    }

    @Override
    protected String refreshKey() {
        return "furnace";
    }

    @Override
    protected List<Tab> own() {
        Part history = chart(() -> Component.translatable("concord.screen.beehive.chart"), CHART, chart,
                () -> HeatChart.panes(view.chart(), Float.NaN), HeatChart.CLOCK);
        return List.of(new Tab("furnace", Component.translatable("concord.structure.furnace"), drawn(() -> LINE + 4 - GAP, this::head), table(form), history));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.body().staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.furnace.workers", view.body().staff().workers().size(), view.body().staff().wanted()),
                table(workers));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return view.sharing();
    }

    @Override
    protected String selfKey() {
        return "concord.screen.furnace.share.self";
    }

    private String state() {
        return view.body().smelt().state();
    }

    private static String t(String key, Object... args) {
        return Component.translatable("concord.screen.furnace." + key, args).getString();
    }

    private static List<Component> tip(String key, Object... args) {
        return List.of(Component.translatable("concord.screen.furnace.tip." + key, args).withColor(GREY));
    }

    private static String celsius(double c) {
        return Double.isNaN(c) ? "—" : String.format(Locale.ROOT, "%.0f °C", c);
    }

    private void send(float charcoal, boolean keepGoing) {
        PacketDistributor.sendToServer(new SmelterPayload(view.pos(), charcoal, keepGoing, false));
    }

    private List<Row> rows() {
        SmelterViewPayload.Smelt s = view.body().smelt();
        SmelterViewPayload.Charge c = view.body().charge();
        SmelterViewPayload.Air a = view.body().air();
        SmelterViewPayload.Set set = view.body().set();
        List<Row> out = new ArrayList<>();
        out.add(new Row(t("charge"), Cell.text(t("charge.value", c.ore(), c.holds(), c.charcoal()), WHITE)));
        out.add(new Row(t("inside"), Cell.text(celsius(s.insideC()), WHITE), tip("inside", celsius(Smelting.RUNS_FREE - 273.15))));
        out.add(new Row(t("walls"), Cell.text(celsius(s.wallsC()), WHITE), tip("walls")));
        out.add(new Row(t("tuyere"), Cell.text(a.tuyeres() == 0 ? t("tuyere.none") : t("tuyere." + a.blower(), a.tuyeres()), a.tuyeres() == 0 ? RED : WHITE),
                tip("tuyere")));
        out.add(new Row(t("flue"), Cell.text(t(a.flued() ? "flue.joined" : state().equals("capped") ? "flue.capped" : "flue.none"), a.flued() ? WHITE : RED)));
        if (a.flued()) out.add(new Row(t("air"), Cell.text(t("air.value", String.format(Locale.ROOT, "%.0f", a.grams()),
                String.format(Locale.ROOT, "%.1f", a.draught())), WHITE)));
        // The owner's yes, 2026-12-22: a blower against its tuyere leaves a hand no face of it to click.
        if (state().equals("to_tap")) out.add(new Row(t("tap"), Cell.link(t("tap.now"), Cell.LINK,
                () -> PacketDistributor.sendToServer(new SmelterPayload(view.pos(), view.body().set().charcoal(), view.body().set().keepGoing(), true))),
                tip("tap")));
        if (c.ore() > 0) out.add(new Row(t("expect"), Cell.text(t("expect.value", metal(c.ingots()), c.slag()), WHITE), tip("expect")));
        out.add(new Row(t("charcoal"), Cell.stepper(t("charcoal.value", String.format(Locale.ROOT, "%.2f", set.charcoal()).replaceAll("0$", "")), WHITE,
                (dir, big) -> send((float) (view.body().set().charcoal() + dir * Smelting.STEP * (big ? 4 : 1)), view.body().set().keepGoing())),
                tip("charcoal")));
        out.add(new Row(t("keep_going"), Cell.toggle(set.keepGoing(), () -> send(view.body().set().charcoal(), !view.body().set().keepGoing())),
                tip("keep_going")));
        return out;
    }

    // ---- the top line ----

    private int headColour() {
        return switch (state()) {
            case "open", "no_shaft", "no_tuyere", "no_flue", "capped" -> RED;
            case "catching", "smelting", "to_tap" -> EMBER;
            default -> WHITE;
        };
    }

    /** The state it's in, with how far through a smelt. */
    private void head(GuiGraphics g, Rect r) {
        int left = r.x(), headY = r.y();
        List<BlockPos> leaks = view.body().charge().leaks();
        Component head = state().equals("open") ? Component.translatable("concord.screen.furnace.state.open", leaks.size())
                : Component.translatable("concord.screen.furnace.state." + state());
        text(g, head, left, headY + 2, r.w(), headColour());
        if ((state().equals("smelting") || state().equals("catching")) && font.width(head) < 184) {
            int bx = left + 190, bw = 90, by = headY + 3;
            double p = view.body().smelt().progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, r.right() - font.width(pct), headY + 2, GREY);
        }
        boolean overHead = new Rect(left, headY, font.width(head), LINE).contains(mouseX(), mouseY());
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(tip("leaks"));
        } else {
            outlined = false;
        }
    }

    /** The metal a tapping would give, as "6 bronze, 2 copper": each ingot's count and its metal's name. */
    private static Component metal(java.util.Map<String, Integer> ingots) {
        if (ingots.isEmpty()) return Component.translatable("concord.screen.furnace.expect.none");
        net.minecraft.network.chat.MutableComponent out = Component.empty();
        boolean first = true;
        for (var e : ingots.entrySet()) {
            if (!first) out.append(", ");
            first = false;
            String path = net.minecraft.resources.ResourceLocation.parse(e.getKey()).getPath().replace("_ingot", "");
            out.append(Component.translatable("concord.screen.furnace.expect.metal", e.getValue(), Component.translatable("concord.metal." + path)));
        }
        return out;
    }
}
