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
public class KilnScreen extends KitScreen {
    private static final int WIDTH = 320, TOP = 28, HEADING = 14, GAP = 8, LINE = 12, ROW = 13, CHART = 90;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, EMBER = 0xFFE07A30, LINK = 0xFF8FC8FF;

    private KilnViewPayload view;
    private int scroll;
    private int ticks;
    private boolean outlined;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final Chart chart = new Chart(0.25, 3);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.kiln.share.self");

    private record Row(String label, Cell cell) {
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 70, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell));

    private final Table<Worker> workers = new Table<Worker>(Worker::name)
            .unselectable()
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.admin.col.name"), 0, Worker::name))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.skill"), 80,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.doing"), 110,
                    w -> Component.translatable(w.status()).getString())
                    .colour(w -> WorkerStatus.colour(w.status()))
                    .tip(w -> FarmScreen.carryingTip(w.hands())));

    public KilnScreen(KilnViewPayload view) {
        super(Component.translatable("block.concord.kiln_crown"));
        this.view = view;
        sections.set("workers", true);
        sections.set("chart", true);
        form.setRows(rows());
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(KilnViewPayload view) {
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("kiln", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("kiln", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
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
        out.add(new Row(t("burn_at"), Cell.stepper(b.burnAtC() + " °C", LINK, (dir, big) ->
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

    private String workersLabel() {
        return Component.translatable("concord.screen.clamp.workers", view.body().staff().workers().size(), view.body().staff().wanted()).getString();
    }

    private record Layout(int headY, Rect form, int chartY, Rect chart, int workersY, Rect workers, int shareY, Rect share, int height) {
    }

    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int head = y;
        y += LINE + 4;
        Rect f = new Rect(left, y, WIDTH, form.height());
        y += f.h() + GAP;
        int cy = y;
        y += HEADING;
        Rect c = new Rect(left, y, WIDTH, sections.isOpen("chart") ? CHART : 0);
        y += c.h() + GAP;
        int wy = y;
        y += HEADING;
        Rect w = new Rect(left, y, WIDTH, sections.isOpen("workers") ? Math.max(workers.height(), Table.HEADER + Table.ROW) : 0);
        y += w.h() + GAP;
        int dy = y;
        Rect d = new Rect(left, y, WIDTH, 0);
        if (view.sharing().shown()) {
            y += HEADING;
            d = new Rect(left, y, WIDTH, sections.isOpen("sharing") ? distribution.height() : 0);
            y += d.h() + GAP;
        }
        return new Layout(head, f, cy, c, wy, w, dy, d, y - start);
    }

    @Override
    protected void init() {
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 75, height - 28, 150, 20).build());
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
        Component title = ClientState.title(view.name(), "concord.screen.kiln.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        workers.setRows(view.body().staff().workers());
        distribution.setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());

        Component head = headline();
        g.drawString(font, head, left, l.headY() + 2, headColour());
        if (burning()) {
            int bx = left + 190, bw = 90, by = l.headY() + 3;
            double p = view.body().burn().progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, state().equals("cooling") ? 0xFF808080 : EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, left + WIDTH - font.width(pct), l.headY() + 2, GREY);
        }
        boolean overHead = new Rect(left, l.headY(), font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.kiln.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }

        form.render(g, this, l.form());
        if (new Rect(left, l.form().y() + 2 * ROW, WIDTH, ROW).contains(mouseX(), mouseY())) {
            tooltip(List.of(Component.translatable("concord.screen.kiln.tip.burn_at").withColor(GREY)));
        }

        heading(g, l.chartY(), "chart", t("chart"));
        if (sections.isOpen("chart")) chart.render(g, this, l.chart(), HeatChart.panes(view.chart(), Float.NaN), HeatChart.CLOCK);
        heading(g, l.workersY(), "workers", workersLabel());
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());
        if (view.sharing().shown()) {
            heading(g, l.shareY(), "sharing", Component.translatable("concord.screen.farm.distribution").getString());
            if (sections.isOpen("sharing")) distribution.render(g, this, l.share());
        }
        g.disableScissor();
        distribution.renderEdit(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) {
            int bar = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - bar) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + bar, 0xFF808080);
        }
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
        if (distribution.editClick(font, x, y)) return true;
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.kiln"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom()) return false;
        Layout l = layout();
        if (button == 0) {
            if (toggled(l.chartY(), "chart", t("chart"), x, y)) return true;
            if (toggled(l.workersY(), "workers", workersLabel(), x, y)) return true;
            if (view.sharing().shown() && toggled(l.shareY(), "sharing", Component.translatable("concord.screen.farm.distribution").getString(), x, y)) return true;
            if (sections.isOpen("chart") && chart.press(l.chart(), x, y)) return true;
        }
        return form.click(this, l.form(), x, y, button)
                || (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && distribution.click(this, l.share(), x, y, button));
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
        if (hasShiftDown()) {
            return (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && distribution.scroll(l.share(), x, y, amount));
        }
        TitleEdit.stop();
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
