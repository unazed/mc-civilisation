package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.kinetics.EngineShape;
import dev.concord.steam.CylinderBlock;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A steam engine's screen (steam slice 5, the approved mock-up): its speed against its governor,
 * power and torque, the steam at its inlets and what it takes, its cutoff and steam a kWh, its
 * flywheel; its worst problem (hover: all of them); a chart of its speed and power over the last 3
 * game hours. Hover the torque or steam for each cylinder's share. Refreshes every second.
 */
public class EngineScreen extends KitScreen {
    private static final int W = 240, H = 190, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            AMBER = 0xFFFFB040, GREEN = 0xFF80E080;
    private final BlockPos pos;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    public EngineScreen(BlockPos pos) {
        super(Component.translatable("concord.engine.title"));
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("engine", pos);
    }

    @Override
    public void removed() {
        ClientState.closed("engine", pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 102, b.w() - 12, b.h() - 108);
    }

    private static String f(String format, double v) {
        return String.format(Locale.ROOT, format, v);
    }

    private static Component problem(String p) {
        return Component.translatable("concord.engine.problem." + p, EngineShape.MOST);
    }

    /** A label at x, a value right-aligned to the column's end; returns the value's left edge. */
    private int cell(GuiGraphics g, int x, int end, int y, String key, Component value, int colour) {
        g.drawString(font, Component.translatable("concord.engine.row." + key), x, y, GREY);
        int at = end - font.width(value);
        g.drawString(font, value, at, y, colour);
        return at;
    }

    private boolean over(int x, int y, int right) {
        return mouseX() >= x && mouseX() < right && mouseY() >= y && mouseY() < y + 10;
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, HeatReadingPayload.ENGINE);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        int x = b.x() + 6, y = b.y() + 6, right = b.right() - 6, mid = b.x() + b.w() / 2;
        int n = r == null ? 0 : Math.round(r.num(8));
        g.drawString(font, Component.translatable("concord.engine.heading", n), x, y, GOLD);
        if (r == null) return;
        boolean formed = r.num(10) > 0.5f;
        Component state = Component.translatable(formed ? "concord.engine.formed" : "concord.engine.unformed");
        g.drawString(font, state, right - font.width(state), y, formed ? GREEN : RED);
        y += 16;
        float governor = r.num(1);
        cell(g, x, mid - 6, y, "speed", Component.literal(f("%.0f rpm", r.num(0))), WHITE);
        cell(g, mid + 4, right, y, "governor", governor > 0 ? Component.literal(f("%.0f rpm", governor))
                : Component.translatable("concord.engine.none"), governor > 0 ? WHITE : AMBER);
        y += 12;
        cell(g, x, mid - 6, y, "power", Component.literal(f("%.1f kW", r.num(2))), WHITE);
        cell(g, mid + 4, right, y, "torque", Component.literal(f("%.0f N·m", r.num(3))), WHITE);
        // Each cylinder's share, on hover over the torque or the steam.
        List<Component> shares = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int at = 11 + 4 * i;
            shares.add(Rows.named(Component.translatable("concord.engine.cylinder", i + 1,
                    Component.translatable(r.num(at) > 0.5f ? "concord.engine.large" : "concord.engine.small")),
                    Rows.value("cylinder", f("%.0f", r.num(at + 1)), f("%.1f", r.num(at + 2)), CylinderBlock.fraction(r.num(at + 3)))));
        }
        boolean shareTip = !shares.isEmpty() && over(mid + 4, y, right);
        y += 12;
        cell(g, x, mid - 6, y, "steam", Component.literal(f("%.0f kPa", r.num(4))), WHITE);
        cell(g, mid + 4, right, y, "use", Component.literal(f("%.1f kg/h", r.num(5))), WHITE);
        shareTip |= !shares.isEmpty() && over(mid + 4, y, right);
        y += 12;
        float cutoff = r.num(6), rate = r.num(7);
        cell(g, x, mid - 6, y, "cutoff", cutoff < -1.5f ? Component.translatable("concord.engine.mixed")
                : Component.literal(CylinderBlock.fraction(cutoff)), WHITE);
        cell(g, mid + 4, right, y, "rate", rate > 0 ? Component.literal(f("%.1f kg/kWh", rate)) : Component.literal("–"), WHITE);
        y += 12;
        boolean fly = r.num(9) > 0.5f;
        cell(g, x, mid - 6, y, "flywheel", Component.translatable(fly ? "concord.engine.fitted" : "concord.engine.none"), fly ? WHITE : AMBER);
        y += 14;
        List<String> problems = new ArrayList<>();
        for (String p : r.name().split("\\|")) if (!p.isEmpty()) problems.add(p);
        if (!problems.isEmpty()) {
            String worst = problems.get(0);
            boolean fatal = EngineShape.fatal(worst) || worst.equals("no_steam");
            g.drawString(font, font.plainSubstrByWidth("⚠ " + problem(worst).getString(), b.w() - 12), x, y, fatal ? RED : AMBER);
            if (over(x, y, right)) {
                List<Component> all = new ArrayList<>();
                for (String p : problems) all.add(problem(p));
                tooltip(all);
            }
        }
        chart.render(g, this, plot(), HeatChart.panes(r), HeatChart.CLOCK);
        if (shareTip) tooltip(shares);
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
