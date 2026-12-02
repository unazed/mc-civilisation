package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.BakehouseViewPayload;
import dev.concord.network.BakehouseViewPayload.Fuel;
import dev.concord.network.BakehouseViewPayload.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.Locale;

/**
 * A bakehouse: its stations and the heat its ovens have left, its bakers (skill, what they're
 * doing; hover for what they carry), the fuels it may burn (tick the ones to allow; the
 * longest-burning is used first), and how it shares out its flour and bread once Logistics is
 * researched (flour's own row for the bakehouse is the share it bakes). Scrolls; refreshes every second.
 */
public class BakehouseScreen extends KitScreen {
    private static final int WIDTH = 360, TOP = 28, HEADING = 14, GAP = 8;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070, RED = 0xFFFF6060, GREEN = 0xFF80E080;

    private BakehouseViewPayload view;
    private int scroll;
    private int ticks;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.bakehouse.share.self");

    private final Table<Worker> workers = new Table<Worker>(Worker::name)
            .unselectable()
            .empty(Component.translatable("concord.screen.farm.no_workers"))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.admin.col.name"), 0, Worker::name))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.skill"), 80,
                    w -> Component.translatable("concord.skill." + w.skill()).getString()).colour(w -> GREY))
            .column(new Table.Column<Worker>(Component.translatable("concord.screen.farm.col.doing"), 104,
                    w -> Component.translatable(statusKey(w.status())).getString()).colour(w -> statusColour(w.status()))
                    .tip(w -> FarmScreen.carryingTip(w.hands())));

    private final Table<Fuel> fuels = new Table<Fuel>(Fuel::item)
            .unselectable()
            .column(new Table.Column<Fuel>(Component.translatable("concord.screen.bakehouse.col.fuel"), 0, f -> DistributionList.goodName(f.item()))
                    .colour(f -> f.allowed() ? WHITE : GREY))
            .column(new Table.Column<Fuel>(Component.translatable("concord.screen.bakehouse.col.loaves"), 56, f -> number(f.loaves()))
                    .colour(f -> GREY).right())
            .column(new Table.Column<Fuel>(Component.translatable("concord.screen.bakehouse.col.stock"), 56, f -> String.valueOf(f.stock()))
                    .colour(f -> f.allowed() && f.stock() == 0 ? RED : GREY).right())
            .column(Table.Column.<Fuel>cells(Component.translatable("concord.screen.bakehouse.col.allowed"), 56,
                    f -> Cell.toggle(f.allowed(), () -> net.neoforged.neoforge.network.PacketDistributor.sendToServer(
                            new dev.concord.network.FuelPayload(view.pos(), f.item(), !f.allowed())))).centre());

    public BakehouseScreen(BakehouseViewPayload view) {
        super(Component.translatable("block.concord.bakehouse"));
        this.view = view;
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(BakehouseViewPayload view) {
        this.view = view;
    }

    /** "8", "1.5": a count that may come in halves and quarters. */
    private static String number(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format(Locale.ROOT, "%.2f", v).replaceAll("0+$", "");
    }

    public static int statusColour(String status) {
        String s = status.substring(status.lastIndexOf('.') + 1);
        return s.startsWith("waiting") || s.equals("blocked") || s.equals("unreachable") ? GREY : s.equals("off_duty") || s.equals("away") ? DIM : GREEN;
    }

    /** A worker's status as a lang key: a baker's are under concord.baker; another job's come as a whole key (concord.miner.digging). */
    public static String statusKey(String status) {
        return status.contains(".") ? status : "concord.baker." + status;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("bakehouse", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("bakehouse", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private record Layout(int problemY, int stationsY, int workersY, Rect workers, int fuelY, Rect fuel, int shareY, Rect share, int height) {
    }

    /** Where everything goes at the current scroll (the same for drawing and clicks). */
    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int problemY = y;
        if (!view.problem().isEmpty()) y += HEADING + 4;
        int sy = y;
        y += HEADING + GAP;
        int wy = y;
        y += HEADING;
        Rect w = new Rect(left, y, WIDTH, sections.isOpen("workers") ? Math.max(workers.height(), Table.HEADER + Table.ROW) : 0);
        y += w.h() + GAP;
        int fy = y;
        y += HEADING;
        Rect f = new Rect(left, y, WIDTH, sections.isOpen("fuel") ? fuels.height() : 0);
        y += f.h() + GAP;
        int dy = y;
        Rect d = new Rect(left, y, WIDTH, 0);
        if (view.sharing().shown()) {
            y += HEADING;
            d = new Rect(left, y, WIDTH, sections.isOpen("sharing") ? distribution.height() : 0);
            y += d.h() + GAP;
        }
        return new Layout(problemY, sy, wy, w, fy, f, dy, d, y - start);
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

    private String workersLabel() {
        return Component.translatable("concord.screen.farm.workers", view.staff().workers().size(), view.staff().wanted()).getString();
    }

    private static String label(String key) {
        return Component.translatable(key).getString();
    }

    @Override
    protected void draw(GuiGraphics g) {
        int left = left();
        Component title = ClientState.title(view.name(), "concord.screen.bakehouse.title", view.settlement());
        nameEdit.render(g, font, title, width / 2 - font.width(title) / 2, 10, GOLD, mouseX(), mouseY());
        workers.setRows(view.staff().workers());
        fuels.setRows(view.works().fuels());
        distribution.setRows();
        Layout l = layout();
        scroll = Math.max(0, Math.min(scroll, Math.max(0, l.height() - (bottom() - TOP))));
        l = layout();
        g.enableScissor(left - 4, TOP - 2, left + WIDTH + 4, bottom());
        if (!view.problem().isEmpty()) g.drawString(font, Component.translatable(view.problem(), view.settlement()), left, l.problemY(), RED);
        BakehouseViewPayload.Works works = view.works();
        g.drawString(font, Component.translatable("concord.screen.bakehouse.stations", works.querns(), works.ovens()), left, l.stationsY() + 2,
                works.querns() + works.ovens() == 0 ? RED : WHITE);
        if (works.ovens() > 0) {
            Component heat = Component.translatable("concord.screen.bakehouse.heat", number(Math.floor(works.heatLoaves() * 4) / 4));
            g.drawString(font, heat, left + WIDTH - font.width(heat), l.stationsY() + 2, GREY);
        }
        heading(g, l.workersY(), "workers", workersLabel());
        if (sections.isOpen("workers")) workers.render(g, this, l.workers());
        heading(g, l.fuelY(), "fuel", label("concord.screen.bakehouse.fuel"));
        if (sections.isOpen("fuel")) fuels.render(g, this, l.fuel());
        if (view.sharing().shown()) {
            heading(g, l.shareY(), "sharing", label("concord.screen.farm.distribution"));
            if (sections.isOpen("sharing")) distribution.render(g, this, l.share());
        }
        g.disableScissor();
        distribution.renderEdit(g, mouseX(), mouseY());

        int shown = bottom() - TOP;
        if (l.height() > shown) { // scroll bar
            int bar = Math.max(10, shown * shown / l.height());
            int by = TOP + (shown - bar) * scroll / Math.max(1, l.height() - shown);
            g.fill(left + WIDTH + 6, by, left + WIDTH + 8, by + bar, 0xFF808080);
        }
    }

    /** A section's heading, "▸ Fuel": click it to fold or unfold. */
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
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.bakehouse"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom() || button != 0) return false;
        Layout l = layout();
        if (toggled(l.workersY(), "workers", workersLabel(), x, y) || toggled(l.fuelY(), "fuel", label("concord.screen.bakehouse.fuel"), x, y)) return true;
        if (view.sharing().shown() && toggled(l.shareY(), "sharing", label("concord.screen.farm.distribution"), x, y)) return true;
        return (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (sections.isOpen("fuel") && fuels.click(this, l.fuel(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && distribution.click(this, l.share(), x, y, button));
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        if (hasShiftDown()) { // sideways, for a table too wide to fit
            Layout l = layout();
            return (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (sections.isOpen("fuel") && fuels.scroll(l.fuel(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && distribution.scroll(l.share(), x, y, amount));
        }
        TitleEdit.stop(); // a box being typed in would be left behind
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
