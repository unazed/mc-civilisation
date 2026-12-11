package dev.concord.client;

import dev.concord.client.ui.Chart;
import dev.concord.client.ui.FluidTray;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.Boiler;
import dev.concord.sim.flows.BoilerShape;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A boiler's screen (steam slice 4, the approved mock-up): its pressure and temperature, safety
 * valve, heat in, steam out, feed and shell; its worst problem (hover: all of them); a chart of its
 * pressure and steam over the last 3 game hours; and beside it a FluidTray: the water, marked at
 * its crown (the fusible plug's level), and the steam's pressure against its safety valve.
 * Refreshes every second.
 */
public class BoilerScreen extends KitScreen {
    private static final int W = 240, H = 200, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, AMBER = 0xFFFFB040;
    private final BlockPos pos;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    public BoilerScreen(BlockPos pos) {
        super(Component.translatable("block.concord.boiler"));
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("boiler", pos);
    }

    @Override
    public void removed() {
        ClientState.closed("boiler", pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect tray() {
        Rect b = box();
        return FluidTray.place(width, b.x(), b.y(), b.w(), b.h(), 2);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 112, b.w() - 12, b.h() - 118);
    }

    private static String f(String format, double v) {
        return String.format(Locale.ROOT, format, v);
    }

    /** A problem's line: "too_big:40" reads with its numbers. */
    private static Component problem(String p) {
        String[] parts = p.split(":", 2);
        if (parts.length > 1) return Component.translatable("concord.boiler.problem." + parts[0], parts[1], BoilerShape.MOST);
        return Component.translatable("concord.boiler.problem." + p);
    }

    private static boolean warning(String p) {
        return !BoilerShape.fatal(p) && !p.equals("low_water");
    }

    private void row(GuiGraphics g, int x, int y, int right, String key, Component value, int colour) {
        Component label = Component.translatable("concord.boiler.row." + key);
        g.drawString(font, label, x, y, GREY);
        textRight(g, value, right, y, right - x - font.width(label) - 8, colour);
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, HeatReadingPayload.BOILER);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        if (r == null) return;
        int x = b.x() + 6, y = b.y() + 6, right = b.right() - 6;
        g.drawString(font, title, x, y, GOLD);
        float kPa = r.num(3), setting = r.num(5);
        boolean formed = r.num(12) > 0.5f;
        y += 16;
        row(g, x, y, right, "pressure", Component.literal(f("%.0f kPa", kPa) + "  (" + f("%.0f °C", r.num(4)) + ")"), WHITE);
        y += 12;
        Component valve = setting <= 0 ? Component.translatable("concord.boiler.valve.none")
                : Component.translatable(r.num(9) > 0 ? "concord.boiler.valve.lifting" : "concord.boiler.valve.shut", f("%.0f", setting));
        row(g, x, y, right, "safety", valve, setting <= 0 ? RED : r.num(9) > 0 ? AMBER : WHITE);
        y += 12;
        row(g, x, y, right, "heat", Component.literal(f("%.1f kW", r.num(6))), WHITE);
        y += 12;
        row(g, x, y, right, "steam", Component.literal(f("%.1f kg/h", r.num(7))), WHITE);
        y += 12;
        row(g, x, y, right, "feed", Component.literal(f("%.0f L/h", r.num(8))), WHITE);
        y += 12;
        Component shell = Component.translatable(r.num(11) > 0.5f ? "concord.boiler.shell.plug" : "concord.boiler.shell.no_plug",
                f("%.0f", r.num(10)), BoilerShape.MOST);
        row(g, x, y, right, "shell", shell, WHITE);
        y += 14;
        // The worst problem; hover for all of them.
        List<String> problems = new ArrayList<>();
        for (String p : r.name().split("\\|")) if (!p.isEmpty()) problems.add(p);
        if (!problems.isEmpty()) {
            Component worst = problem(problems.get(0));
            int colour = warning(problems.get(0)) ? AMBER : RED;
            String shown = font.plainSubstrByWidth(worst.getString(), b.w() - 12);
            g.drawString(font, shown, x, y, colour);
            if (mouseX() >= x && mouseX() < right && mouseY() >= y && mouseY() < y + 10) {
                List<Component> all = new ArrayList<>();
                for (String p : problems) all.add(problem(p));
                tooltip(all);
            }
        } else if (formed) {
            g.drawString(font, Component.translatable("concord.boiler.ok"), x, y, 0xFF80E080);
        }
        chart.render(g, this, plot(), HeatChart.panes(r), HeatChart.CLOCK);
        // The tray: water against its crown, steam against its safety valve.
        double ceiling = setting > 0 ? setting : Boiler.RATING / 1000;
        // What the water carries (salt and silt its steam left behind), from 0.05%.
        List<String> carrying = new ArrayList<>();
        List<Component> water = new ArrayList<>(List.of(FluidTray.temperature(r.num(4))));
        var carries = dev.concord.sim.flows.Fluid.WATER.carries();
        for (int i = 0; i < carries.size() && 13 + i < r.nums().size(); i++) {
            if (r.num(13 + i) < 0.05f) continue;
            carrying.add(carries.get(i));
            water.add(Component.translatable("concord.tray.carrying", f("%.1f", r.num(13 + i)), Component.translatable("concord.carried." + carries.get(i))));
        }
        water.add(Component.translatable("concord.boiler.tray.crown", FluidTray.litres(r.num(1))));
        List<FluidTray.Entry> entries = List.of(
                new FluidTray.Entry(Component.translatable("concord.fluid.water"), FluidTray.colour("water"), r.num(0), r.num(2), r.num(1),
                        FluidTray.formula("water", carrying, water)),
                new FluidTray.Entry(Component.translatable("concord.fluid.steam"), FluidTray.colour("steam"), kPa, ceiling, 0,
                        FluidTray.formula("steam", List.of(), List.of(FluidTray.temperature(r.num(4)), setting > 0 ? Component.translatable("concord.boiler.tray.valve", f("%.0f", kPa), f("%.0f", setting))
                                : Component.translatable("concord.boiler.tray.no_valve", f("%.0f", ceiling)))), f("%.0f kPa", kPa)));
        List<Component> tip = FluidTray.render(g, font, tray(), entries, mouseX(), mouseY());
        if (tip != null) tooltip(tip);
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
