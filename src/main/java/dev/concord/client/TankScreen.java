package dev.concord.client;

import dev.concord.client.ui.Chart;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.network.HeatReadingPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Locale;

/**
 * A tank's screen (slice 4, the approved mock-up): what it holds and of how much as a gauge, its depth
 * and the pressure at its foot, its flow in and out and when it'll be full or empty, and the last 3
 * game hours as a chart (stored; in and out). Liquids only, so no inventory. Refreshes every second.
 */
public class TankScreen extends KitScreen {
    private static final int W = 260, H = 190, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, FILL = 0xFF3F6FD8, EMPTY = 0xFF3A3A3A;
    private final BlockPos pos;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    public TankScreen(BlockPos pos) {
        super(Component.translatable("block.concord.tank"));
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("tank", pos);
    }

    @Override
    public void removed() {
        ClientState.closed("tank", pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 82, b.w() - 12, b.h() - 88);
    }

    /** "Water", or "Water, 3.5% salt". */
    private static Component fluid(HeatReadingPayload r) {
        String[] parts = r.name().split("\\|", -1);
        Component name = Component.translatable("concord.fluid." + parts[0]);
        float share = r.num(6);
        if (parts.length > 1 && !parts[1].isEmpty() && share >= 0.05f) {
            return Component.translatable("concord.fluid.carrying", name, String.format(Locale.ROOT, "%.1f", share),
                    Component.translatable("concord.carried." + parts[1]));
        }
        return name;
    }

    /** "2.6 h" of game time from seconds (a game hour is 50 s). */
    private static String hours(double seconds) {
        double h = seconds / 50;
        return h >= 1 ? String.format(Locale.ROOT, "%.1f h", h) : String.format(Locale.ROOT, "%.0f min", h * 60);
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, HeatReadingPayload.TANK);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        if (r == null) return;
        int x = b.x() + 6, y = b.y() + 6;
        g.drawString(font, title, x, y, GOLD);
        Component f = r.num(0) > 1e-4 ? fluid(r) : Component.translatable("concord.tank.nothing");
        g.drawString(font, f, b.right() - 6 - font.width(f), y, WHITE);
        // The gauge: how full, bottom up.
        float held = r.num(0), volume = Math.max(1e-6f, r.num(1));
        Rect bar = new Rect(x, y + 14, 14, 60);
        g.fill(bar.x(), bar.y(), bar.right(), bar.bottom(), EMPTY);
        int filled = Math.round(bar.h() * Math.min(1, held / volume));
        g.fill(bar.x(), bar.bottom() - filled, bar.right(), bar.bottom(), FILL);
        g.renderOutline(bar.x() - 1, bar.y() - 1, bar.w() + 2, bar.h() + 2, 0xFF707070);
        int tx = bar.right() + 8, ty = y + 14;
        g.drawString(font, Component.translatable("concord.tank.held", String.format(Locale.ROOT, "%,.0f", held * 1000),
                String.format(Locale.ROOT, "%,.0f", volume * 1000), String.format(Locale.ROOT, "%.2f", held), String.format(Locale.ROOT, "%.0f", volume)), tx, ty, WHITE);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.depth", String.format(Locale.ROOT, "%.2f", r.num(2)), String.format(Locale.ROOT, "%.1f", r.num(3))), tx, ty, GREY);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.in", String.format(Locale.ROOT, "%.2f", r.num(4))), tx, ty, GREY);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.out", String.format(Locale.ROOT, "%.2f", r.num(5))), tx, ty, GREY);
        ty += 12;
        double net = (r.num(4) - r.num(5)) / 1000.0; // m³/s
        Component when = Math.abs(net) < 1e-6 ? Component.translatable("concord.tank.steady")
                : net > 0 ? (held >= volume - 1e-3 ? Component.translatable("concord.tank.full") : Component.translatable("concord.tank.filling", hours((volume - held) / net)))
                : Component.translatable("concord.tank.emptying", hours(held / -net));
        g.drawString(font, when, tx, ty, GREY);
        chart.render(g, this, plot(), HeatChart.panes(r), HeatChart.CLOCK);
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return chart.scroll(plot(), x, y, amount);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (!box().contains(x, y)) {
            onClose();
            return true;
        }
        return button == 0 && chart.press(plot(), x, y);
    }

    @Override
    protected boolean dragged(double x, double y) {
        return chart.drag(plot(), x);
    }

    @Override
    protected boolean released(double x, double y) {
        return chart.release();
    }
}
