package dev.concord.client;

import dev.concord.client.ui.Folds;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.network.ClampViewPayload;
import dev.concord.network.StaffView.Worker;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * A charcoal clamp (the approved mock-up): where it is (the top line, with a bar while it burns or
 * cools; open to the air, hover it to outline the gaps), its charge, the share of the burn watched
 * and the charcoal to expect, its colliers, and how it shares out its charcoal once Logistics is
 * researched. Refreshes every second.
 */
public class ClampScreen extends KitScreen {
    private static final int WIDTH = 320, TOP = 28, HEADING = 14, GAP = 8, LINE = 12, LABEL = 70;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, EMBER = 0xFFE07A30;

    private ClampViewPayload view;
    private int scroll;
    private int ticks;
    private boolean outlined;
    private final Folds sections = Folds.closed();
    private final TitleEdit nameEdit = new TitleEdit(140);
    private final DistributionList distribution = new DistributionList(() -> view.pos(), () -> view.sharing(), "concord.screen.clamp.share.self");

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

    public ClampScreen(ClampViewPayload view) {
        super(Component.translatable("block.concord.clamp_stake"));
        this.view = view;
        sections.set("workers", true);
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(ClampViewPayload view) {
        this.view = view;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("clamp", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("clamp", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int bottom() {
        return height - 40;
    }

    private String state() {
        return view.body().state();
    }

    private boolean burning() {
        return state().equals("burning") || state().equals("cooling");
    }

    private boolean watched() {
        return burning() || state().startsWith("out");
    }

    /** The top line's words. */
    private Component headline() {
        ClampViewPayload.Burn b = view.body().burn();
        ClampViewPayload.Charge c = view.body().charge();
        String key = "concord.screen.clamp.state." + state();
        return switch (state()) {
            case "burning" -> Component.translatable(key, (int) Math.floor(b.days()) + 1, String.format(java.util.Locale.ROOT, "%.1f", b.length()));
            case "open", "out" -> Component.translatable(key, c.leaks().size());
            case "to_open" -> Component.translatable(key, c.charred());
            case "restacking" -> Component.translatable(key, c.cells() - c.missing(), c.cells());
            default -> Component.translatable(key);
        };
    }

    private int headColour() {
        return switch (state()) {
            case "open", "no_charge", "out" -> RED;
            case "burning", "cooling" -> EMBER;
            default -> WHITE;
        };
    }

    /** How far through the burn (or the cooling) it is, 0 to 1. */
    private double progress() {
        ClampViewPayload.Burn b = view.body().burn();
        if (state().equals("burning")) return b.length() <= 0 ? 0 : Math.min(1, b.days() / b.length());
        return b.cool() <= 0 ? 0 : Math.min(1, Math.max(0, b.days() - b.length()) / b.cool());
    }

    private String workersLabel() {
        return Component.translatable("concord.screen.clamp.workers", view.body().staff().workers().size(), view.body().staff().wanted()).getString();
    }

    private record Layout(int headY, int rowsY, int rows, int workersY, Rect workers, int shareY, Rect share, int height) {
    }

    private Layout layout() {
        int left = left(), y = TOP - scroll, start = y;
        int head = y;
        y += LINE + 4;
        int rowsY = y;
        int rows = watched() ? 3 : 1;
        y += rows * LINE + GAP;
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
        return new Layout(head, rowsY, rows, wy, w, dy, d, y - start);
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
        Component title = ClientState.title(view.name(), "concord.screen.clamp.title", view.settlement());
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
            double p = progress();
            g.fill(bx, by, bx + bw, by + 7, 0xFF2A2A2A);
            g.fill(bx, by, bx + (int) Math.round(bw * p), by + 7, state().equals("burning") ? EMBER : 0xFF808080);
            String pct = Math.round(p * 100) + "%";
            g.drawString(font, pct, left + WIDTH - font.width(pct), l.headY() + 2, GREY);
        }
        boolean overHead = new Rect(left, l.headY(), font.width(head), LINE).contains(mouseX(), mouseY());
        List<BlockPos> leaks = view.body().charge().leaks();
        if (overHead && !leaks.isEmpty()) {
            if (!outlined) ClientState.highlight(leaks, true);
            outlined = true;
            tooltip(List.of(Component.translatable("concord.screen.clamp.tip.leaks").withColor(GREY)));
        } else {
            outlined = false;
        }

        ClampViewPayload.Charge c = view.body().charge();
        ClampViewPayload.Burn b = view.body().burn();
        int y = l.rowsY();
        row(g, y, "concord.screen.clamp.charge", Component.translatable(c.leaks().isEmpty() ? "concord.screen.clamp.charge.sealed"
                : "concord.screen.clamp.charge.open", c.logs(), c.leaks().size()).getString());
        if (watched()) {
            row(g, y + LINE, "concord.screen.clamp.tended", Component.translatable("concord.screen.clamp.tended.value",
                    Math.round(b.tended() * 100)).getString());
            row(g, y + 2 * LINE, "concord.screen.clamp.expect", Component.translatable("concord.screen.clamp.expect.value", b.expect()).getString());
            if (new Rect(left, y + LINE, WIDTH, LINE).contains(mouseX(), mouseY())) {
                tooltip(List.of(Component.translatable("concord.screen.clamp.tip.tended").withColor(GREY)));
            }
        }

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

    private void row(GuiGraphics g, int y, String label, String value) {
        g.drawString(font, Component.translatable(label), left(), y + 2, GREY);
        g.drawString(font, value, left() + LABEL, y + 2, WHITE);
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
        if (button == 0 && nameEdit.click(font, x, y, view.name(), Component.translatable("concord.structure.clamp"), ClientState.NAME_MAX,
                n -> ClientState.renameStructure(view.pos(), n))) return true;
        if (y < TOP - 2 || y >= bottom()) return false;
        Layout l = layout();
        if (button == 0) {
            if (toggled(l.workersY(), "workers", workersLabel(), x, y)) return true;
            if (view.sharing().shown() && toggled(l.shareY(), "sharing", Component.translatable("concord.screen.farm.distribution").getString(), x, y)) return true;
        }
        return (sections.isOpen("workers") && workers.click(this, l.workers(), x, y, button))
                || (view.sharing().shown() && sections.isOpen("sharing") && distribution.click(this, l.share(), x, y, button));
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        if (hasShiftDown()) {
            Layout l = layout();
            return (sections.isOpen("workers") && workers.scroll(l.workers(), x, y, amount))
                    || (view.sharing().shown() && sections.isOpen("sharing") && distribution.scroll(l.share(), x, y, amount));
        }
        TitleEdit.stop();
        scroll = Math.max(0, scroll - (int) Math.round(amount * 24));
        return true;
    }
}
