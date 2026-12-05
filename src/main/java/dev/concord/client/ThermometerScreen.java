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
 * The thermometer's popup (the approved mock-up): a body's name and temperature now, its heat in and
 * out and its room's temperature, and its last 3 game hours as a chart with the least °C its work
 * needs. Refreshes every second.
 */
public class ThermometerScreen extends KitScreen {
    private static final int W = 260, H = 150, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0;
    private final BlockPos pos;
    private final String screen;
    private final int kind;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    /** kind: HeatReadingPayload.HEAT (the thermometer's), or GAS or LIQUID (the pressure gauge's). */
    public ThermometerScreen(BlockPos pos, int kind) {
        super(Component.translatable(kind == HeatReadingPayload.HEAT ? "item.concord.thermometer" : "item.concord.pressure_gauge"));
        this.pos = pos;
        this.kind = kind;
        this.screen = screenOf(kind);
    }

    /** The refresh a kind of reading answers to. */
    public static String screenOf(int kind) {
        return kind == HeatReadingPayload.HEAT ? "heat" : kind == HeatReadingPayload.TANK ? "tank" : "gauge";
    }

    public int kind() {
        return kind;
    }

    public String screen() {
        return screen;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh(screen, pos);
    }

    @Override
    public void removed() {
        ClientState.closed(screen, pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 30, b.w() - 12, b.h() - 36);
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, kind);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        if (r == null) return;
        int x = b.x() + 6, y = b.y() + 6;
        g.drawString(font, Component.translatable(r.name()), x, y, GOLD);
        boolean gas = r.kind() == HeatReadingPayload.GAS, liquid = r.kind() == HeatReadingPayload.LIQUID;
        String now = String.format(Locale.ROOT, gas ? "%.0f Pa" : liquid ? "%.1f kPa" : "%.0f °C", r.num(0));
        g.drawString(font, now, b.right() - 6 - font.width(now), y, WHITE);
        y += 12;
        boolean steam = liquid && r.nums().size() > 4 && r.num(3) > 0.5;
        Component line = steam
                ? Component.translatable("concord.gauge.steam_line", String.format(Locale.ROOT, "%.1f", r.num(1)), String.format(Locale.ROOT, "%.0f", r.num(4)),
                String.format(Locale.ROOT, "%.0f", r.num(2)))
                : liquid
                ? Component.translatable("concord.gauge.liquid_line", String.format(Locale.ROOT, "%.2f", r.num(1)), String.format(Locale.ROOT, "%.0f", r.num(2)))
                : gas
                ? Component.translatable("concord.gauge.line", String.format(Locale.ROOT, "%.1f", r.num(1)), String.format(Locale.ROOT, "%.0f", r.num(2)),
                String.format(Locale.ROOT, "%.1f", r.num(3)))
                : Component.translatable("concord.heat.line", HeatChart.watts(r.num(1)), HeatChart.watts(r.num(2)),
                String.format(Locale.ROOT, "%.0f", r.num(3)));
        g.drawString(font, line, x, y, GREY);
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
