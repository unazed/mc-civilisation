package dev.concord.client;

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
public class BeehiveScreen extends KitScreen {
    private static final int WIDTH = 320, TOP = 28, HEADING = 14, GAP = 8, LINE = 12, ROW = 13, CHART = 90;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, EMBER = 0xFFE07A30, LINK = 0xFF8FC8FF;

    private BeehiveViewPayload view;
    private int scroll;
    private int ticks;
    private boolean outlined;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final Chart chart = new Chart(0.25, 3);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.beehive.share.self");

    private record Row(String label, Cell cell, List<Component> tip) {
        Row(String label, Cell cell) {
            this(label, cell, null);
        }
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 70, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell).tip(Row::tip));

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

    public BeehiveScreen(BeehiveViewPayload view) {
        super(Component.translatable("block.concord.beehive_oven"));
        this.view = view;
        sections.set("workers", true);
        sections.set("chart", true);
        form.setRows(rows());
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(BeehiveViewPayload view) {
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("beehive", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("beehive", view.pos());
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
            out.add(new Row(t("coking"), Cell.dropdown(options.get(b.low() ? 1 : 0).getString(), LINK, options, b.low() ? 1 : 0,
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
        Component title = ClientState.title(view.name(), "concord.screen.beehive.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        workers.setRows(view.body().staff().workers());
        distribution.setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());

        Component head = headline();
        text(g, head, left, l.headY() + 2, WIDTH, headColour());
        if (burning() && font.width(head) < 184) {
            int bx = left + 190, bw = 90, by = l.headY() + 3;
            double p = view.body().burn().progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, EMBER);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, left + WIDTH - font.width(pct), l.headY() + 2, GREY);
        }
        boolean overHead = new Rect(left, l.headY(), font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.beehive.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }

        form.render(g, this, l.form());
        int keepRow = form.height() / ROW - 1;
        if (new Rect(left, l.form().y() + keepRow * ROW, WIDTH, ROW).contains(mouseX(), mouseY())) {
            tooltip(List.of(Component.translatable("concord.screen.beehive.tip.keep_going").withColor(GREY)));
        } else if (new Rect(left, l.form().y() + 2 * ROW, WIDTH, ROW).contains(mouseX(), mouseY())) {
            BeehiveViewPayload.Heating h = view.body().gas().heating();
            if (view.body().gas().byProduct()) {
                tooltip(List.of(Component.translatable("concord.screen.beehive.tip.heating", h.heaters(), f1(h.burntGs()),
                                String.format(Locale.ROOT, "%.0f", h.kW())).withColor(WHITE),
                        Component.translatable("concord.screen.beehive.tip.walls").withColor(GREY)));
            } else {
                tooltip(List.of(Component.translatable("concord.screen.beehive.tip.walls").withColor(GREY)));
            }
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
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.beehive"), ClientState.NAME_MAX,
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
