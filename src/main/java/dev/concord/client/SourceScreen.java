package dev.concord.client;

import dev.concord.client.ui.Cell;
import dev.concord.client.ui.KitScreen;
import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Table;
import dev.concord.client.ui.TitleEdit;
import dev.concord.client.ui.UiContext;
import dev.concord.network.SourcePayload;
import dev.concord.network.SourceViewPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A creative liquid or gas source's or sink's settings, or the heat source's, as a form: the fluid
 * (a source's), the flow and pressure it goes up to (whichever it comes to first) or the heat
 * source's mode and power or temperature, the temperature (a source's); then what it's doing now. A number's "-" and "+" step it (shift: ten steps); click its value to type one.
 * Refreshes every second.
 */
public class SourceScreen extends KitScreen {
    private static final int WIDTH = 240, ROW = 14, GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, LINK = 0xFFA0C8FF;
    /** The part of a number's cell each end gives its "-" or "+". */
    private static final int END = 12;

    private SourceViewPayload view;
    private final TitleEdit edit = new TitleEdit(60);
    private int ticks;

    private record Row(String label, Cell cell) {
    }

    private final Table<Row> form = new Table<Row>(Row::label).form().rowHeight(ROW)
            .column(new Table.Column<Row>(Component.empty(), 80, Row::label).colour(r -> GREY))
            .column(Table.Column.<Row>cells(Component.empty(), 0, Row::cell));

    public SourceScreen(SourceViewPayload view) {
        super(Component.translatable(title(view)));
        this.view = view;
        form.setRows(rows());
    }

    private static String title(SourceViewPayload v) {
        return "block.concord." + switch (v.kind()) {
            case 0 -> "liquid_source";
            case 1 -> "liquid_sink";
            case 2 -> "gas_source";
            case 3 -> "gas_sink";
            default -> "heat_source";
        };
    }

    public BlockPos pos() {
        return view.pos();
    }

    public void update(SourceViewPayload view) {
        this.view = view;
        form.setRows(rows());
    }

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("source", view.pos());
    }

    @Override
    public void removed() {
        TitleEdit.stop();
        ClientState.closed("source", view.pos());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    private int top() {
        return height / 2 - 50;
    }

    private static String t(String key, Object... args) {
        return Component.translatable("concord.screen.source." + key, args).getString();
    }

    // ---- units: what's shown, and the SI it's sent as ----

    /** A flow as shown: kg/s for a liquid, g/s for a gas, W for the heat source. */
    private double flowShown(double si) {
        return view.heat() || view.liquid() ? si : si * 1000;
    }


    private String flowUnit() {
        return view.heat() ? "W" : view.liquid() ? "kg/s" : "g/s";
    }

    /** A pressure as shown: kPa for a liquid, Pa for a gas. */
    private double paShown(double si) {
        return view.liquid() ? si / 1000 : si;
    }


    private String paUnit() {
        return view.liquid() ? "kPa" : "Pa";
    }

    private static String num(double v) {
        double a = Math.abs(v);
        return String.format(Locale.ROOT, a >= 100 || a == Math.rint(a) ? "%.0f" : a >= 10 ? "%.1f" : "%.2f", v);
    }

    // ---- the form ----

    private List<Row> rows() {
        List<Row> out = new ArrayList<>();
        if (view.heat()) {
            out.add(new Row(t("mode"), modes("power", "thermostat", false)));
            if (view.mode()) out.add(new Row(t("temperature"), number(view.celsius(), 5, "°C", "celsius", 1)));
            else out.add(new Row(t("power"), number(view.rate(), 100, "W", "rate", 1)));
            return out;
        }
        if (view.source()) out.add(new Row(t("fluid"), fluids()));
        // Both are limits: it moves its flow unless that takes more than its pressure (a bench supply's current and voltage).
        out.add(new Row(t("flow"), number(flowShown(view.rate()), view.liquid() ? 0.1 : 1, flowUnit(), "rate", view.liquid() ? 1 : 0.001)));
        out.add(new Row(t("pressure"), number(paShown(view.pascals()), 10, paUnit(), "pressure", view.liquid() ? 1000 : 1)));
        if (view.source()) out.add(new Row(t("temperature"), number(view.celsius(), 5, "°C", "celsius", 1)));
        // What its fluid can carry, a row each (none for one that carries nothing).
        for (SourceViewPayload.Carried c : view.carried()) {
            String name = Component.translatable("concord.carried." + c.name()).getString();
            name = name.isEmpty() ? name : Character.toUpperCase(name.charAt(0)) + name.substring(1);
            out.add(new Row(name, number(c.share() * 100, 0.5, "%", "carry", 0.01, c.name())));
        }
        return out;
    }

    private Cell fluids() {
        List<Component> names = new ArrayList<>();
        for (String f : view.fluids()) names.add(Component.translatable("concord.fluid." + f));
        int at = Math.max(0, view.fluids().indexOf(view.fluid()));
        return Cell.dropdown(Component.translatable("concord.fluid." + view.fluid()).getString(), LINK, names, at, i -> {
            if (i != at) send("fluid", 0, view.fluids().get(i));
        });
    }

    /** The mode, as a dropdown of two: what it's called when the view's mode is false, and when true; which comes first. */
    private Cell modes(String whenFalse, String whenTrue, boolean trueFirst) {
        String first = trueFirst ? whenTrue : whenFalse, second = trueFirst ? whenFalse : whenTrue;
        boolean onFirst = view.mode() == trueFirst;
        List<Component> options = List.of(Component.literal(t("mode." + first)), Component.literal(t("mode." + second)));
        return Cell.dropdown(t("mode." + (onFirst ? first : second)), LINK, options, onFirst ? 0 : 1, i -> {
            if ((i == 0) != onFirst) send("mode", 0, "");
        });
    }

    /**
     * A number with its unit: "-" and "+" at the ends step it (shift: ten steps), its middle opens a
     * box to type one. shown and step are in the unit shown; scale turns that into what's sent.
     */
    private Cell number(double shown, double step, String unit, String field, double scale) {
        return number(shown, step, unit, field, scale, "");
    }

    /** The same, sending a name with it (which carried thing it sets). */
    private Cell number(double shown, double step, String unit, String field, double scale, String what) {
        String text = num(shown) + " " + unit;
        return new Cell() {
            public void render(GuiGraphics g, UiContext ui, Rect r, Align align) {
                var font = ui.font();
                int ty = r.y() + (r.h() - 8) / 2;
                g.drawString(font, "-", r.x() + 3, ty, WHITE);
                g.drawString(font, "+", r.right() - 3 - font.width("+"), ty, WHITE);
                int inner = r.w() - 2 * END;
                Page.text(g, font, Component.literal(text), r.x() + END + (inner - Math.min(font.width(text), inner)) / 2, ty, inner, WHITE);
            }

            public int width(net.minecraft.client.gui.Font font) {
                return font.width(text) + 2 * END + 4;
            }

            public boolean interactive() {
                return true;
            }

            public void click(UiContext ui, Rect r, double mx, int button) {
                if (mx < r.x() + END || mx > r.right() - END) {
                    int dir = mx < r.x() + END ? -1 : 1;
                    send(field, (shown + dir * step * (Screen.hasShiftDown() ? 10 : 1)) * scale, what);
                    return;
                }
                edit.open(font, new Rect(r.x() + END, r.y(), r.w() - 2 * END, r.h()), num(shown), 12, typed -> {
                    try {
                        send(field, Double.parseDouble(typed.trim().replace(',', '.')) * scale, what);
                    } catch (NumberFormatException ignored) {
                        // not a number: left as it was
                    }
                });
            }
        };
    }

    private void send(String field, double value, String text) {
        PacketDistributor.sendToServer(new SourcePayload(view.pos(), field, value, text));
    }

    // ---- drawing ----

    private Rect formRect() {
        return new Rect(left(), top(), WIDTH, form.height());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int l = left(), t = top(), h = form.height() + 26;
        g.fill(l - 10, t - 22, l + WIDTH + 10, t + h, 0xC0101010);
        g.renderOutline(l - 10, t - 22, WIDTH + 20, h + 22, 0xFF3A3A3A);
    }

    @Override
    protected void draw(GuiGraphics g) {
        int l = left(), t = top();
        g.drawString(font, title, l, t - 14, GOLD);
        form.render(g, this, formRect());
        int y = t + form.height() + 4;
        g.fill(l, y, l + WIDTH, y + 1, 0xFF3A3A3A);
        String now;
        if (view.heat()) {
            now = t("giving", num(view.nowA()) + " W", num(view.nowB()) + " °C");
        } else {
            String flow = num(flowShown(Math.abs(view.nowA()))) + " " + flowUnit(), pa = num(paShown(view.nowB())) + " " + paUnit();
            // Short of its flow by more than a whisker, it's its pressure that's holding it back.
            boolean full = Math.abs(view.nowA()) >= 0.98 * view.rate() - 1e-6;
            now = t(view.source() ? "giving" : "taking", flow, pa) + " · " + t(full ? "flow_limited" : "pressure_limited");
        }
        g.drawString(font, now, l, y + 6, WHITE);
        edit.renderOpen(g, mouseX(), mouseY());
    }

    @Override
    protected boolean pressed(double x, double y, int button) {
        if (edit.editing() && edit.click(font, x, y, "", Component.empty(), 0, v -> {
        })) return true;
        return form.click(this, formRect(), x, y, button);
    }
}
