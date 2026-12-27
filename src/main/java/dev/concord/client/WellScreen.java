package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.network.HeatReadingPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A well head's screen (liquids slice 4b, the approved mock-up): how far down the water is, how far
 * it's drawn down of the most it can be, what's refilling it now and at most, what's being drawn, and
 * how far its shaft is open; then the last few game hours as a chart. Refreshes every second.
 */
public class WellScreen extends KitScreen {
    private static final int W = 260, H = 202, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, AMBER = 0xFFE8A06A;
    private final BlockPos pos;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    public WellScreen(BlockPos pos) {
        super(Component.translatable("block.concord.well"));
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("well", pos);
    }

    @Override
    public void removed() {
        ClientState.closed("well", pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 100, b.w() - 12, b.h() - 106);
    }

    private static String signed(float v) {
        int n = Math.round(v);
        return n > 0 ? "+" + n : String.valueOf(n);
    }

    private static String f(String format, float v) {
        return String.format(Locale.ROOT, format, v);
    }

    private void row(GuiGraphics g, int x, int y, String key, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.well." + key), x, y, GREY);
        g.drawString(font, value, x + 60, y, colour);
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, HeatReadingPayload.WELL);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        if (r == null) return;
        int x = b.x() + 6, y = b.y() + 6;
        g.drawString(font, title, x, y, GOLD);
        y += 14;
        row(g, x, y, "water", Component.translatable("concord.well.down", f("%.1f", r.num(0))), WHITE);
        y += 12;
        row(g, x, y, "drawn", Component.translatable("concord.well.of", f("%.1f", r.num(1)), f("%.0f", (float) dev.concord.sim.flows.Aquifer.DRAWDOWN)), WHITE);
        y += 12;
        row(g, x, y, "refills", Component.translatable("concord.well.refill", f("%.2f", r.num(2)), f("%.2f", r.num(3))), WHITE);
        y += 12;
        row(g, x, y, "drawing", Component.literal(f("%.2f", r.num(4)) + " L/s"), WHITE);
        y += 12;
        boolean shortShaft = r.num(6) > 0.5f;
        row(g, x, y, "shaft", Component.translatable(shortShaft ? "concord.well.shaft_short" : "concord.well.shaft_open", f("%.0f", r.num(5))),
                shortShaft ? AMBER : WHITE);
        y += 12;
        if (r.num(7) >= 0) {
            int chunks = Math.round(r.num(7)), metres = Math.round(r.num(8));
            Component h = metres == 0 ? Component.translatable("concord.well.headings_none")
                    : Component.translatable("concord.well.headings_reach", chunks, metres);
            row(g, x, y, "headings", h, WHITE);
            if (chunks > 0 && mouseX() >= x && mouseX() < b.right() - 6 && mouseY() >= y - 1 && mouseY() < y + 10) {
                List<Component> tip = new ArrayList<>();
                for (int i = 0; i < chunks; i++) {
                    int at = 9 + 5 * i;
                    tip.add(Rows.named(Component.translatable("concord.well.heading_chunk", signed(r.num(at)), signed(r.num(at + 1))), Rows.value("heading",
                            Math.round(r.num(at + 2)), f("%.2f", r.num(at + 4)), f("%.2f", r.num(at + 3)))));
                }
                tooltip(tip);
            }
        }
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
