package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.KilnPayload;
import dev.concord.network.KilnViewPayload;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A charcoal kiln (the approved mock-up): where it is (the top line, with a bar while it burns;
 * open to the air, hover it to outline the gaps), a form of its burn (the charge, the heat inside
 * and the heat its burner holds, the smoke, the vents and flue, the air and draught, the charcoal to
 * expect), a chart of its last three hours, its colliers, and how it shares out its charcoal once
 * Logistics is researched. Refreshes every second.
 */
public class KilnScreen extends WorkedScreen {
    private static final int LINE = 12, ROW = 13, CHART = 90, EMBER = 0xFFE07A30, BLUE = 0xFF8FC8FF;

    private KilnViewPayload view;
    private boolean outlined;
    private final Chart chart = new Chart(0.25, 3);

    private record Row(String label, Cell cell) {
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 70, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell));

    private final Table<Worker> workers = staffTable();

    public KilnScreen(KilnViewPayload view) {
        super(Component.translatable("block.concord.kiln_crown"));
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(KilnViewPayload view) {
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
        return "concord.screen.kiln.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.kiln";
    }

    @Override
    protected String refreshKey() {
        return "kiln";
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
                if (new Rect(r.x(), r.y() + 2 * ROW, r.w(), ROW).contains(mouseX(), mouseY())) {
                    tooltip(List.of(Component.translatable("concord.screen.kiln.tip.burn_at").withColor(GREY)));
                }
            }

            @Override
            public boolean click(Rect r, double x, double y, int button) {
                return form.click(ui, r, x, y, button);
            }
        };
        Part history = chart(() -> Component.translatable("concord.screen.kiln.chart"), CHART, chart,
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
        return "concord.screen.kiln.share.self";
    }

    private String state() {
        return view.body().burn().state();
    }

    private boolean burning() {
        return state().equals("drying") || state().equals("charring") || state().equals("cooling");
    }

    private static String t(String key, Object... args) {
        return Component.translatable("concord.screen.kiln." + key, args).getString();
    }

    // ---- the form ----

    private List<Row> rows() {
        KilnViewPayload.Burn b = view.body().burn();
        KilnViewPayload.Charge c = view.body().charge();
        KilnViewPayload.Air a = view.body().air();
        List<Row> out = new ArrayList<>();
        boolean lit = state().equals("drying") || state().equals("charring");
        out.add(new Row(t("charge"), Cell.text(lit ? t("charge.lit", c.logs(), Math.round(c.water() * 100)) : t("charge.value", c.logs()), WHITE)));
        out.add(new Row(t("inside"), Cell.text(Float.isNaN(b.insideC()) ? "—" : String.format(Locale.ROOT, "%.0f °C", b.insideC()), WHITE)));
        out.add(new Row(t("burn_at"), Cell.stepper(b.burnAtC() + " °C", BLUE, (dir, big) ->
                PacketDistributor.sendToServer(new KilnPayload(view.pos(), dir * (big ? 4 : 1))))));
        out.add(new Row(t("smoke"), Cell.text(t("smoke." + b.smoke()), WHITE)));
        out.add(new Row(t("vents"), Cell.text(a.vents() == 0 ? t("vents.none") : t("vents.value", a.vents(), Math.round(a.open() * 100)),
                a.vents() == 0 ? RED : WHITE)));
        out.add(new Row(t("flue"), Cell.text(t(a.flued() ? "flue.joined" : state().equals("capped") ? "flue.capped" : "flue.none"), a.flued() ? WHITE : RED)));
        if (a.flued()) out.add(new Row(t("air"), Cell.text(t("air.value", String.format(Locale.ROOT, "%.0f", a.grams()),
                String.format(Locale.ROOT, "%.1f", a.draught())), WHITE)));
        out.add(new Row(t("expect"), Cell.text(t("expect.value", c.expect()), WHITE)));
        return out;
    }

    // ---- the top line ----

    private Component headline() {
        KilnViewPayload.Charge c = view.body().charge();
        String key = "concord.screen.kiln.state." + state();
        return switch (state()) {
            case "open" -> Component.translatable(key, c.leaks().size());
            default -> Component.translatable(key);
        };
    }

    private int headColour() {
        return switch (state()) {
            case "open", "no_charge", "no_flue", "capped", "too_big" -> RED;
            case "drying", "charring" -> EMBER;
            default -> WHITE;
        };
    }

    /** The state it's in, with how far through a burn. */
    private void head(GuiGraphics g, Rect r) {
        int left = r.x(), headY = r.y();
        Component head = headline();
        text(g, head, left, headY + 2, r.w(), headColour());
        if (burning()) {
            int bx = left + 190, bw = 90, by = headY + 3;
            double p = view.body().burn().progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, state().equals("cooling") ? 0xFF808080 : EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, r.right() - font.width(pct), headY + 2, GREY);
        }
        boolean overHead = new Rect(left, headY, font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.kiln.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }
    }
}
