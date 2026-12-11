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
public class TarStillScreen extends KitScreen {
    private static final int WIDTH = 280, TOP = 28, HEADING = 14, GAP = 8, LINE = 12, ROW = 13, CHART = 90;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, EMBER = 0xFFE07A30;

    private StillViewPayload view;
    private int scroll;
    private int ticks;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final TitleEdit cutEdit = new TitleEdit(36);
    private final Chart chart = new Chart(0.25, 3);

    private record Row(String label, Cell cell) {
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 62, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell));

    private final Table<Worker> workers = new Table<Worker>(Worker::name)
            .unselectable()
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.admin.col.name"), 0, Worker::name))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.skill"), 70,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.doing"), 100,
                    w -> Component.translatable(w.status()).getString())
                    .colour(w -> WorkerStatus.colour(w.status()))
                    .tip(w -> FarmScreen.carryingTip(w.hands())));

    public TarStillScreen(StillViewPayload view) {
        super(Component.translatable("block.concord.tar_still"));
        this.view = view;
        sections.set("workers", true);
        sections.set("chart", true);
        form.setRows(rows());
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(StillViewPayload view) {
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("still", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("still", view.pos());
    }

    /** The panel's left: centred, or with the tray beside it centred together when both don't fit. */
    private int left() {
        int tray = FluidTray.width(5) + 2, panel = WIDTH + 20;
        int centred = width / 2 - WIDTH / 2;
        if (centred + WIDTH + 10 + tray <= width) return centred;
        return Math.max(10, (width - panel - tray) / 2 + 10);
    }

    private int bottom() {
        return height - 40;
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

    private String workersLabel() {
        return t("workers", view.rest().staff().workers().size(), view.rest().staff().wanted());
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

    private record Layout(int headY, Rect form, int problemsY, int chartY, Rect chart, int workersY, Rect workers, int height) {
    }

    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int head = y;
        y += LINE + 4;
        Rect f = new Rect(left, y, WIDTH, form.height());
        y += f.h() + 4;
        int py = y;
        y += view.problems().size() * LINE + (view.problems().isEmpty() ? 0 : 4) + GAP - 4;
        int cy = y;
        y += HEADING;
        Rect c = new Rect(left, y, WIDTH, sections.isOpen("chart") ? CHART : 0);
        y += c.h() + GAP;
        int wy = y;
        y += HEADING;
        Rect w = new Rect(left, y, WIDTH, sections.isOpen("workers") ? Math.max(workers.height(), Table.HEADER + Table.ROW) : 0);
        y += w.h() + GAP;
        return new Layout(head, f, py, cy, c, wy, w, y - start);
    }

    private Rect tray() {
        return FluidTray.place(width, left() - 10, 4, WIDTH + 20, height - 8, 5);
    }

    private List<FluidTray.Entry> trayEntries() {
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

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(left() + WIDTH / 2 - 75, height - 28, 150, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, TOP - 6, left + WIDTH + 10, TOP - 5, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(view.place().name(), "concord.screen.still.title", view.place().settlement());
        nameEdit.render(g, font, title, left + WIDTH / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        workers.setRows(view.rest().staff().workers());
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());

        Component head = headline();
        boolean bar = running() && font.width(head) < 164;
        text(g, head, left, l.headY() + 2, bar ? 164 : WIDTH, headColour());
        if (bar) {
            int bx = left + 170, bw = 76, by = l.headY() + 3;
            double p = Math.max(0, Math.min(1, view.num(5)));
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, left + WIDTH - font.width(pct), l.headY() + 2, GREY);
        }

        form.render(g, this, l.form());
        int py = l.problemsY();
        for (String p : problemLines()) {
            text(g, Component.literal(p), left, py + 2, WIDTH, RED);
            py += LINE;
        }

        heading(g, l.chartY(), "chart", t("chart"));
        if (sections.isOpen("chart")) chart.render(g, this, l.chart(), HeatChart.panes(view.rest().chart(), Float.NaN), HeatChart.CLOCK);
        heading(g, l.workersY(), "workers", workersLabel());
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());
        g.disableScissor();
        cutEdit.renderOpen(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) {
            int sb = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - sb) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + sb, 0xFF808080);
        }
        List<Component> over = FluidTray.render(g, font, tray(), trayEntries(), mouseX(), mouseY());
        if (over != null) tooltip(over);
    }

    private void heading(GuiGraphics g, int y, String key, String text) {
        String s = sections.label(key, text);
        if (headingRect(y, s).contains(mouseX(), mouseY())) g.fill(left() - 2, y, left() + font.width(s) + 2, y + 12, 0x30FFFFFF);
        g.drawString(font, s, left(), y + 2, GOLD);
    }

    private Rect headingRect(int y, String label) {
        return new Rect(left() - 2, y, font.width(label) + 4, 12);
    }

    private boolean toggled(int y, String key, String text, double x, double my) {
        if (!headingRect(y, sections.label(key, text)).contains(x, my)) return false;
        sections.toggle(key);
        return true;
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (cutEdit.editing() && cutEdit.click(font, x, y, "", Component.empty(), 0, v -> {
        })) return true;
        if (button == 0 && nameEdit.click(font, x, y, view.place().name(), Component.translatable("concord.structure.still"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom()) return false;
        Layout l = layout();
        if (button == 0) {
            if (toggled(l.chartY(), "chart", t("chart"), x, y)) return true;
            if (toggled(l.workersY(), "workers", workersLabel(), x, y)) return true;
            if (sections.isOpen("chart") && chart.press(l.chart(), x, y)) return true;
        }
        return form.click(this, l.form(), x, y, button)
                || (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button));
    }

    @Override
    protected boolean dragged(double x, double y) {
        return sections.isOpen("chart") && chart.drag(layout().chart(), x);
    }

    @Override
    protected boolean released(double x, double y) {
        return chart.release();
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        Layout l = layout();
        if (sections.isOpen("chart") && l.chart().contains(x, y)) return chart.scroll(l.chart(), x, y, amount);
        if (hasShiftDown()) return sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount);
        TitleEdit.stop();
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
