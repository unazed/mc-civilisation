package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.FluidTray;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.client.ui.UiContext;
import dev.concord.network.StaffView.Worker;
import dev.concord.network.StillPayload;
import dev.concord.network.StillViewPayload;
import dev.concord.sim.TarStill;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A tar still (the approved mock-up): what it's doing (the top line, with a bar while it runs and the
 * cut its head's in), a form of its run (the charge, the pot and its head, the heat, the worm, where its
 * run-off goes, its cuts typed in, its pitch, worked or run by itself), what's wrong with it, a chart of
 * its last three hours, its stillmen; beside it a tray of its pot and each cut's receivers. Refreshes
 * every second.
 */
public class TarStillScreen extends WorkedScreen {
    private static final int LINE = 12, ROW = 13, CHART = 90, EMBER = 0xFFE07A30;

    private StillViewPayload view;
    private final TitleEdit cutEdit = new TitleEdit(36);
    private final Chart chart = new Chart(0.25, 3);

    private record Row(String label, Cell cell) {
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 62, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell));

    private final Table<Worker> workers = staffTable();

    public TarStillScreen(StillViewPayload view) {
        super(Component.translatable("block.concord.tar_still"));
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public BlockPos pos() {
        return view.pos();
    }

    public void update(StillViewPayload view) {
        this.view = view;
        form.setRows(rows());
    }

    @Override
    protected String name() {
        return view.place().name();
    }

    @Override
    protected String settlement() {
        return view.place().settlement();
    }

    @Override
    protected String titleKey() {
        return "concord.screen.still.title";
    }

    @Override
    protected String structureKey() {
        return "concord.structure.still";
    }

    @Override
    protected String refreshKey() {
        return "still";
    }

    @Override
    protected List<Tab> own() {
        Tab still = new Tab("still", Component.translatable("block.concord.tar_still"),
                drawn(() -> LINE + 4 - GAP, this::head),
                table(form),
                drawn(() -> view.problems().isEmpty() ? -GAP : view.problems().size() * LINE, (g, r) -> {
                    int y = r.y();
                    for (String p : problemLines()) {
                        text(g, Component.literal(p), r.x(), y + 2, r.w(), RED);
                        y += LINE;
                    }
                }),
                chart(() -> Component.translatable("concord.screen.still.chart"), CHART, chart,
                        () -> HeatChart.panes(view.rest().chart(), Float.NaN), HeatChart.CLOCK));
        // Nobody stokes it running itself, or over anything but a firebox.
        return automatic() || !view.rest().heats().equals("firebox") ? List.of(still) : List.of(still, fuel(view.rest().fuels()));
    }

    @Override
    protected Tab workers() {
        workers.setRows(view.rest().staff().workers());
        return new Tab("workers", Component.translatable("concord.screen.still.workers", view.rest().staff().workers().size(), view.rest().staff().wanted()),
                table(workers));
    }

    @Override
    protected dev.concord.network.FarmViewPayload.Sharing sharing() {
        return null;
    }

    @Override
    protected int gauges() {
        return 5;
    }

    private String state() {
        return view.state();
    }

    private boolean automatic() {
        return view.num(0) > 0.5f;
    }

    private static String t(String key, Object... args) {
        return Component.translatable("concord.screen.still." + key, args).getString();
    }

    private static String cutName(int i) {
        return Component.translatable("concord.fluid." + TarStill.CUTS.get(Math.max(0, Math.min(TarStill.CUTS.size() - 1, i)))).getString();
    }

    private static String celsius(float c) {
        return Float.isNaN(c) ? "—" : String.format(Locale.ROOT, "%.0f °C", c);
    }

    private void send(String action, float value) {
        PacketDistributor.sendToServer(new StillPayload(view.pos(), action, value));
    }

    // ---- the form ----

    private List<Row> rows() {
        boolean auto = automatic();
        float charge = view.num(1), over = view.num(2);
        List<Row> out = new ArrayList<>();
        Cell chargeCell;
        if (view.num(31) > 0.5f) chargeCell = Cell.text(t("charge.charging", Math.round(charge), Math.round(TarStill.POT)), WHITE);
        else if (charge <= 0) chargeCell = auto ? Cell.text(t("charge.empty"), GREY) : Cell.link(t("charge.start"), Cell.LINK, () -> send("charge", 0));
        else chargeCell = Cell.text(t("charge.value", Math.round(charge), Math.round(over)), WHITE);
        out.add(new Row(t("charge"), chargeCell));
        float head = view.num(4);
        out.add(new Row(t("pot"), Cell.text(Float.isNaN(head) ? celsius(view.num(3)) : t("pot.head", celsius(view.num(3)), celsius(head)), WHITE)));
        String heats = view.rest().heats();
        out.add(new Row(t("heat"), heats.isEmpty() ? Cell.text(t("heat.none"), RED)
                : Cell.text(t("heat.value", String.format(Locale.ROOT, "%.1f", view.num(6)), t("heat." + heats)), WHITE)));
        int worms = Math.round(view.num(30));
        String worm;
        int wormColour = WHITE;
        if (worms == 0) {
            worm = t("worm.none");
            wormColour = RED;
        } else if (view.num(8) > 1e-5f) {
            worm = t("worm.short", String.format(Locale.ROOT, "%.0f", view.num(8) * 1000));
            wormColour = RED;
        } else if (view.num(10) > 1e-4f) {
            worm = t("worm.value", String.format(Locale.ROOT, "%.0f", view.num(10) * 1000), celsius(view.num(11)), celsius(view.num(12)));
        } else {
            worm = t("worm.idle");
            wormColour = GREY;
        }
        out.add(new Row(t("worm"), Cell.text(worm, wormColour)));
        int runoff = Math.round(view.num(13)), current = Math.round(view.num(14));
        if (state().equals("to_turn")) {
            out.add(new Row(t("runoff"), Cell.link(t("runoff.turn", cutName(runoff), cutName(current)), Cell.LINK, () -> send("turn", 0))));
        } else {
            out.add(new Row(t("runoff"), Cell.text(t("runoff.value", cutName(runoff)), WHITE)));
        }
        out.add(new Row(t("cuts"), cutsCell()));
        String pitch = t("pitch.value", Math.round(view.num(27)), Math.round(view.num(28)));
        if (Math.round(view.num(29)) == 0) out.add(new Row(t("pitch"), Cell.text(t("pitch.none"), RED)));
        else if (state().equals("to_draw") && !auto) out.add(new Row(t("pitch"), Cell.link(t("pitch.draw"), Cell.LINK, () -> send("draw", 0))));
        else out.add(new Row(t("pitch"), Cell.text(pitch, WHITE)));
        out.add(new Row(t("mode"), Cell.dropdown(t(auto ? "mode.automatic" : "mode.worked"), WHITE,
                List.of(Component.translatable("concord.screen.still.mode.worked"), Component.translatable("concord.screen.still.mode.automatic")),
                auto ? 1 : 0, i -> send("automatic", i))));
        return out;
    }

    /** Its four cuts, each a number to click and type. */
    private Cell cutsCell() {
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                int x = r.x() + 3, ty = r.y() + (r.h() - 8) / 2;
                for (int i = 0; i < TarStill.CUTS.size(); i++) {
                    String s = String.valueOf(Math.round(view.num(15 + i)));
                    g.drawString(font, s, x, ty, LINK_COLOUR);
                    x += font.width(s);
                    String sep = i + 1 < TarStill.CUTS.size() ? " · " : " °C";
                    g.drawString(font, sep, x, ty, GREY);
                    x += font.width(sep);
                }
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                int x = r.x() + 3;
                for (int i = 0; i < TarStill.CUTS.size(); i++) {
                    String s = String.valueOf(Math.round(view.num(15 + i)));
                    int w = font.width(s), sep = font.width(" · ");
                    if (mx < x + w + sep / 2 || i == TarStill.CUTS.size() - 1) {
                        int cut = i;
                        cutEdit.open(font, new Rect(x - 2, r.y() + 1, w + 4, r.h()), s, 3, text -> {
                            try {
                                int c = Integer.parseInt(text.trim());
                                send("cut", cut * 1000 + Math.max((int) TarStill.LOWEST, Math.min((int) TarStill.HIGHEST, c)));
                            } catch (NumberFormatException ignored) {
                            }
                        });
                        return;
                    }
                    x += w + sep;
                }
            }
        };
    }

    private static final int LINK_COLOUR = Cell.LINK;

    // ---- the top line ----

    private Component headline() {
        return Component.translatable("concord.screen.still.state." + state(), cutName(Math.round(view.num(14))));
    }

    private int headColour() {
        return switch (state()) {
            case "no_heater", "pitch_set" -> RED;
            case "distilling", "heating", "to_turn", "to_draw" -> EMBER;
            default -> WHITE;
        };
    }

    private boolean running() {
        return state().matches("heating|distilling|to_turn");
    }

    private List<String> problemLines() {
        List<String> out = new ArrayList<>();
        for (String p : view.problems()) {
            String[] parts = p.split(":", 2);
            out.add(parts.length > 1 ? Component.translatable("concord.screen.still.problem." + parts[0],
                    Component.translatable("concord.fluid." + parts[1])).getString() : t("problem." + p));
        }
        return out;
    }

    @Override
    protected List<FluidTray.Entry> tray() {
        List<FluidTray.Entry> out = new ArrayList<>();
        double tarL = view.num(1) * 1000 / dev.concord.sim.flows.Fluid.TAR.density();
        out.add(new FluidTray.Entry(Component.translatable("concord.screen.still.tray.pot"), FluidTray.colour("tar"), Math.max(0, tarL),
                TarStill.POT * 1000 / dev.concord.sim.flows.Fluid.TAR.density(), 0,
                FluidTray.formula("tar", List.of(), List.of(FluidTray.temperature(view.num(3)),
                        Component.literal(t("tray.pot.tip", Math.round(view.num(1)), Math.round(view.num(2)))).withColor(GREY)))));
        for (int i = 0; i < TarStill.CUTS.size(); i++) {
            String f = TarStill.CUTS.get(i);
            dev.concord.sim.flows.Fluid fl = dev.concord.liquid.Fluids.get(f);
            double density = fl == null ? 1000 : fl.density();
            int n = Math.round(view.num(23 + i));
            double cap = n * dev.concord.block.StillReceiverBlockEntity.HOLDS * 1000 / density;
            List<Component> tip = new ArrayList<>();
            if (view.num(19 + i) > 0) tip.add(FluidTray.temperature(view.num(32 + i)));
            tip.add(Component.literal(t("tray.cut", Math.round(i == 0 ? TarStill.LOWEST : view.num(14 + i)), Math.round(view.num(15 + i)))).withColor(GREY));
            if (n == 0) tip.add(Component.literal(t("tray.no_receiver")).withColor(RED));
            out.add(new FluidTray.Entry(Component.translatable("concord.fluid." + f), FluidTray.colour(f), view.num(19 + i) * 1000 / density, cap, 0, FluidTray.formula(f, List.of(), tip)));
        }
        return out;
    }

    /** The state it's in, with how far through the charge. */
    private void head(GuiGraphics g, Rect r) {
        Component head = headline();
        boolean bar = running() && font.width(head) < r.w() - 116;
        text(g, head, r.x(), r.y() + 2, bar ? r.w() - 116 : r.w(), headColour());
        if (bar) {
            int bw = 76, bx = r.right() - bw - 34, by = r.y() + 3;
            double p = Math.max(0, Math.min(1, view.num(5)));
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, r.right() - font.width(pct), r.y() + 2, GREY);
        }
    }

    @Override
    protected void over(GuiGraphics g) {
        cutEdit.renderOpen(g, mouseX(), mouseY());
    }

    /** A click while a cut's being typed is the box's. */
    @Override
    protected boolean first(double x, double y, int button) {
        return cutEdit.editing() && cutEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        });
    }
}
