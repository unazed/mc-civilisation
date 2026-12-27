package dev.concord.client;

import dev.concord.client.ui.Rows;
import dev.concord.client.ui.Chart;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Rect;
import dev.concord.network.HeatReadingPayload;
import dev.concord.sim.flows.CondenserShape;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A condenser's screen (steam slice 6, the approved mock-up): its vacuum and the steam in, the
 * hotwell's temperature and what's condensed, the cooling water in and out and how much; its worst
 * problem (hover: all of them); a chart of its vacuum and what it condenses. Hover the hotwell for
 * the water it holds. Refreshes every second.
 */
public class CondenserScreen extends KitScreen {
    private static final int W = 240, H = 172, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060,
            AMBER = 0xFFFFB040, GREEN = 0xFF80E080;
    private final BlockPos pos;
    private final Chart chart = new Chart(0.25, 3);
    private int ticks;

    public CondenserScreen(BlockPos pos) {
        super(Component.translatable("concord.condenser.title"));
        this.pos = pos;
    }

    public BlockPos pos() {
        return pos;
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("condenser", pos);
    }

    @Override
    public void removed() {
        ClientState.closed("condenser", pos);
    }

    private Rect box() {
        return new Rect((width - W) / 2, (height - H) / 2, W, H);
    }

    private Rect plot() {
        Rect b = box();
        return new Rect(b.x() + 6, b.y() + 88, b.w() - 12, b.h() - 94);
    }

    private static String f(String format, double v) {
        return String.format(Locale.ROOT, format, v);
    }

    private static Component problem(String p) {
        return Component.translatable("concord.condenser.problem." + p, CondenserShape.MOST);
    }

    private void cell(GuiGraphics g, int x, int end, int y, String key, Component value, int colour) {
        Component label = Component.translatable("concord.condenser.row." + key);
        g.drawString(font, label, x, y, GREY);
        textRight(g, value, end, y, end - x - font.width(label) - 8, colour);
    }

    private boolean over(int x, int y, int right) {
        return mouseX() >= x && mouseX() < right && mouseY() >= y && mouseY() < y + 10;
    }

    @Override
    protected void draw(GuiGraphics g) {
        HeatReadingPayload r = ClientState.heat(pos, HeatReadingPayload.CONDENSER);
        Rect b = box();
        g.fill(b.x(), b.y(), b.right(), b.bottom(), 0xF01B1B1B);
        g.renderOutline(b.x(), b.y(), b.w(), b.h(), 0xFF707070);
        int x = b.x() + 6, y = b.y() + 6, right = b.right() - 6, mid = b.x() + b.w() / 2;
        g.drawString(font, title, x, y, GOLD);
        if (r == null) return;
        boolean gas = r.nums().size() > 12 && r.num(12) > 0.5f;
        boolean formed = r.num(11) > 0.5f, working = formed && (gas ? r.num(13) > 0.05f : r.num(2) > 0.05f);
        Component state = Component.translatable(!formed ? "concord.condenser.unformed" : working ? "concord.condenser.working" : "concord.condenser.idle");
        g.drawString(font, state, right - font.width(state), y, !formed ? RED : working ? GREEN : GREY);
        y += 16;
        boolean heldTip = false;
        if (gas) {
            y = gasRows(g, r, x, right, y);
        } else {
        cell(g, x, mid - 6, y, "vacuum", Component.literal(f("%.0f kPa", r.num(0))), WHITE);
        cell(g, mid + 4, right, y, "steam", Component.literal(f("%.1f kg/h", r.num(1))), WHITE);
        y += 12;
        cell(g, x, mid - 6, y, "hotwell", Component.literal(f("%.0f °C", r.num(4))), WHITE);
        heldTip = over(x, y, mid - 6);
        cell(g, mid + 4, right, y, "condensed", Component.literal(f("%.1f kg/h", r.num(2))), WHITE);
        y += 12;
        cell(g, x, mid - 6, y, "water_in", Component.literal(f("%.0f °C", r.num(5))), WHITE);
        cell(g, mid + 4, right, y, "water_out", Component.literal(f("%.0f °C", r.num(6))), WHITE);
        y += 12;
        float water = r.num(7);
        cell(g, x, mid - 6, y, "water", Component.literal(f("%.2f kg/s", water)), water > 0.005f ? WHITE : AMBER);
        y += 14;
        }
        List<String> problems = new ArrayList<>();
        for (String p : r.name().split("\\|")) if (!p.isEmpty()) problems.add(p);
        if (!problems.isEmpty()) {
            String worst = problems.get(0);
            boolean fatal = CondenserShape.fatal(worst) || worst.equals("no_shell");
            text(g, Component.literal("⚠ " + problem(worst).getString()), x, y, b.w() - 12, fatal ? RED : AMBER);
            if (over(x, y, right)) {
                List<Component> all = new ArrayList<>();
                for (String p : problems) all.add(problem(p));
                tooltip(all);
            }
        }
        chart.render(g, this, plot(), HeatChart.panes(r.series(), Float.NaN), HeatChart.CLOCK);
        if (heldTip) {
            tooltip(List.of(Rows.row("hotwell", Math.round(r.num(8))), Rows.row("hotwell_full", Math.round(r.num(9)))));
        }
    }

    /** Cooling coal gas: the gas in and out, what's fallen into its hotwells, its cooling water. Hover the gas out for what it still carries, the hotwells for an hour's. */
    private int gasRows(GuiGraphics g, HeatReadingPayload r, int x, int right, int y) {
        cell(g, x, right, y, "gas_in", Component.literal(f("%.1f g/s", r.num(13)) + " · " + f("%.0f °C", r.num(14))), WHITE);
        y += 12;
        boolean clean = r.num(21) < 0.1f;
        cell(g, x, right, y, "gas_out", Component.literal(f("%.1f g/s", r.num(15)) + " · " + f("%.0f °C", r.num(16)) + " · ")
                .append(Component.translatable(clean ? "concord.condenser.clean" : "concord.condenser.tarry")), clean ? WHITE : AMBER);
        if (over(x, y, right)) tooltip(List.of(Rows.title(Component.translatable("concord.condenser.carries")),
                Rows.row("gas_tar", f("%.2f", r.num(21))), Rows.row("gas_ammonia", f("%.2f", r.num(22))), Rows.row("gas_water", f("%.1f", r.num(23)))));
        y += 12;
        cell(g, x, right, y, "decanter", Component.translatable("concord.condenser.decanter", f("%.1f", r.num(17)), f("%.1f", r.num(18))), WHITE);
        if (over(x, y, right)) tooltip(List.of(Rows.title(Component.translatable("concord.condenser.fallen")),
                Rows.row("fallen_tar", f("%.1f", r.num(19))), Rows.row("fallen_water", f("%.1f", r.num(20)))));
        y += 12;
        float water = r.num(7);
        cell(g, x, right, y, "cooling", Component.literal(f("%.0f °C", r.num(5)) + " → " + f("%.0f °C", r.num(6)) + " · " + f("%.2f kg/s", water)),
                water > 0.005f ? WHITE : AMBER);
        return y + 14;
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
