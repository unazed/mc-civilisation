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
 * A tank's screen (slice 4, the approved mock-ups): what it holds and of how much, its depth and the
 * pressure at its foot, its temperature, its flow in and out and when it'll be full or empty, and the
 * last 3 game hours as a chart (stored; in and out); beside it a FluidTray of what it holds (hover: its
 * temperature and what it carries). Liquids only, so no inventory. Refreshes every second.
 */
public class TankScreen extends KitScreen {
    private static final int W = 260, H = 190, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0;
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

    private Rect tray() {
        Rect b = box();
        return dev.concord.client.ui.FluidTray.place(width, b.x(), b.y(), b.w(), b.h(), 1);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 82, b.w() - 12, b.h() - 88);
    }

    /** What it carries from 0.05%, the most first: each its name and share (%). */
    private static java.util.List<java.util.Map.Entry<String, Float>> carried(HeatReadingPayload r) {
        String[] parts = r.name().split("\\|", -1);
        java.util.List<java.util.Map.Entry<String, Float>> out = new java.util.ArrayList<>();
        if (parts.length < 2 || parts[1].isEmpty()) return out;
        String[] names = parts[1].split(",");
        for (int i = 0; i < names.length; i++) {
            float share = r.nums().size() > 8 + i ? r.num(8 + i) : i == 0 ? r.num(6) : 0;
            if (share >= 0.05f) out.add(java.util.Map.entry(names[i], share));
        }
        out.sort((a, b) -> Float.compare(b.getValue(), a.getValue()));
        return out;
    }

    /** "Water", or "Water, 3.5% salt" (the most it carries: the tray's hover has the rest). */
    private static Component fluid(HeatReadingPayload r) {
        Component name = Component.translatable("concord.fluid." + r.name().split("\\|", -1)[0]);
        var all = carried(r);
        if (all.isEmpty()) return name;
        var top = all.get(0);
        Component one = Component.translatable("concord.fluid.carrying", name, String.format(Locale.ROOT, "%.1f", top.getValue()),
                Component.translatable("concord.carried." + top.getKey()));
        return all.size() > 1 ? Component.translatable("concord.fluid.carrying_more", one) : one;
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
        textRight(g, f, b.right() - 6, y, b.w() - 18 - font.width(title), WHITE);
        float held = r.num(0), volume = Math.max(1e-6f, r.num(1));
        int tx = x, ty = y + 14;
        g.drawString(font, Component.translatable("concord.tank.held", String.format(Locale.ROOT, "%,.0f", held * 1000),
                String.format(Locale.ROOT, "%,.0f", volume * 1000), String.format(Locale.ROOT, "%.2f", held), String.format(Locale.ROOT, "%.0f", volume)), tx, ty, WHITE);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.depth", String.format(Locale.ROOT, "%.2f", r.num(2)), String.format(Locale.ROOT, "%.1f", r.num(3))), tx, ty, GREY);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.temperature", String.format(Locale.ROOT, "%.0f", r.num(7))), tx, ty, GREY);
        ty += 12;
        g.drawString(font, Component.translatable("concord.tank.in", String.format(Locale.ROOT, "%.2f", r.num(4))), tx, ty, GREY);
        g.drawString(font, Component.translatable("concord.tank.out", String.format(Locale.ROOT, "%.2f", r.num(5))), b.x() + b.w() / 2, ty, GREY);
        ty += 12;
        double net = (r.num(4) - r.num(5)) / 1000.0; // m³/s
        Component when = Math.abs(net) < 1e-6 ? Component.translatable("concord.tank.steady")
                : net > 0 ? (held >= volume - 1e-3 ? Component.translatable("concord.tank.full") : Component.translatable("concord.tank.filling", hours((volume - held) / net)))
                : Component.translatable("concord.tank.emptying", hours(held / -net));
        g.drawString(font, when, tx, ty, GREY);
        chart.render(g, this, plot(), HeatChart.panes(r), HeatChart.CLOCK);
        // The tray: what it holds, in litres; hover for its temperature and what it carries.
        String[] parts = r.name().split("\\|", -1);
        boolean any = held > 1e-4;
        java.util.List<Component> tip = new java.util.ArrayList<>();
        tip.add(Component.translatable("concord.tank.temperature", String.format(Locale.ROOT, "%.0f", r.num(7))));
        java.util.List<String> carrying = new java.util.ArrayList<>();
        if (any) for (var c : carried(r)) {
            carrying.add(c.getKey());
            tip.add(Component.translatable("concord.tank.tray.carrying", String.format(Locale.ROOT, "%.1f", c.getValue()),
                    Component.translatable("concord.carried." + c.getKey())));
        }
        var entry = new dev.concord.client.ui.FluidTray.Entry(any ? Component.translatable("concord.fluid." + parts[0]) : Component.translatable("concord.tank.nothing"),
                dev.concord.client.ui.FluidTray.colour(parts[0]), held * 1000, volume * 1000, 0, any ? dev.concord.client.ui.FluidTray.formula(parts[0], carrying, tip) : java.util.List.of());
        java.util.List<Component> over = dev.concord.client.ui.FluidTray.render(g, font, tray(), java.util.List.of(entry), mouseX(), mouseY());
        if (over != null) tooltip(over);
    }

    @Override
    protected boolean scrolled(double x, double y, double amount) {
        return chart.scroll(plot(), x, y, amount);
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (!box().contains(x, y) && !tray().contains(x, y)) {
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
