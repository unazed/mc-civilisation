package dev.concord.client.ui;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A slim panel hung beside a screen's own (right of it, or left where the right won't fit), as tall
 * as it, so the screen stays centred: a column for each fluid the machine holds, its name over a
 * gauge filled in the fluid's colour and the amount under it. A column can mark a threshold (a
 * batch's worth): the gauge's outline goes red below it. Hovering a column gives its tooltip.
 */
public final class FluidTray {
    private FluidTray() {
    }

    /**
     * One fluid: its name and colour, what's held and the most it holds (L, or any unit given an
     * amount), a threshold to mark (0 for none), lines to add to its tooltip, and what to write under
     * the gauge instead of litres (null: litres; a steam drum's gauge reads kPa against its valve).
     */
    public record Entry(Component name, int colour, double held, double capacity, double tick, List<Component> tip, String amount) {
        public Entry(Component name, int colour, double held, double capacity, double tick, List<Component> tip) {
            this(name, colour, held, capacity, tick, tip, null);
        }

        public boolean short_() {
            return tick > 0 && held < tick - 1e-9;
        }
    }

    private static final int GAP = 2, PAD = 6, COLUMN = 30, SPACE = 4, GAUGE_W = 14, TOP = 18, FOOT = 18;
    private static final int LABEL = 0x404040, EMPTY = 0xFF8B8B8B, FRAME = 0xFF373737, LIGHT = 0xFFFFFFFF, SHORT = 0xFFB02020,
            TICK = 0xFF202020, PANEL = 0xFFC6C6C6, SHADOW = 0xFF555555;

    /** A tray tooltip's lines with the fluid's formula first (sim/Formulas: with what it's carrying, "H₂O + NaCl"), where it has one. */
    public static List<Component> formula(String fluid, List<String> carrying, List<Component> tip) {
        String f = dev.concord.sim.Formulas.mixed(fluid, carrying);
        if (f == null) return tip;
        List<Component> out = new ArrayList<>();
        out.add(Component.literal(f).withStyle(net.minecraft.ChatFormatting.YELLOW));
        out.addAll(tip);
        return out;
    }

    /** A tray tooltip's line for how warm a fluid is: every tray says it (a parcel has a temperature wherever it is). */
    public static Component temperature(double celsius) {
        return Rows.row("temperature", String.format(java.util.Locale.ROOT, "%.0f", celsius));
    }

    /** A tray tooltip's line for something a fluid carries, by its id. */
    public static Component carrying(String what, double percent) {
        return Rows.named(Rows.label(Component.translatable("concord.carried." + what)), Rows.value("percent", String.format(java.util.Locale.ROOT, "%.1f", percent)));
    }

    /** A fluid's colour by its id. */
    public static int colour(String fluid) {
        return switch (fluid) {
            case "water" -> 0xFF3F76E4;
            case "brine" -> 0xFF8FA9B8;
            case "tailings", "silt" -> 0xFF8A7A5C;
            case "ammonia" -> 0xFF9FD8E8;
            case "volatiles" -> 0xFFC8D89A;
            case "wood_gas" -> 0xFFD8C890;
            case "smoke" -> 0xFF4A4A4A;
            case "steam" -> 0xFFD8D8D8;
            case "tar" -> 0xFF2A2420;
            case "light_oil" -> 0xFFE8D890;
            case "carbolic_oil" -> 0xFFC8A060;
            case "creosote" -> 0xFF8A5A2A;
            case "anthracene_oil" -> 0xFF5A4A2A;
            case "coal_gas" -> 0xFFB0E07F;
            default -> 0xFFA0A0A0;
        };
    }

    /** The tray's width for so many columns. */
    public static int width(int columns) {
        return 2 * PAD + columns * COLUMN + Math.max(0, columns - 1) * SPACE;
    }

    /** Where the tray goes beside a panel (left, top, w, h) on a screen this wide: right of it, else left. */
    public static Rect place(int screenWidth, int left, int top, int w, int h, int columns) {
        int tw = width(columns);
        int x = left + w + GAP;
        if (x + tw > screenWidth) x = left - GAP - tw;
        return new Rect(x, top, tw, h);
    }

    /** Draws the tray in r; the hovered column's tooltip, or null. */
    public static List<Component> render(GuiGraphics g, Font font, Rect r, List<Entry> entries, int mx, int my) {
        panel(g, r);
        List<Component> tip = null;
        for (int i = 0; i < entries.size(); i++) {
            Entry e = entries.get(i);
            int cx = r.x() + PAD + i * (COLUMN + SPACE);
            String name = font.plainSubstrByWidth(e.name().getString(), COLUMN + SPACE);
            g.drawString(font, name, cx + (COLUMN - font.width(name)) / 2, r.y() + 6, LABEL, false);
            int gx = cx + (COLUMN - GAUGE_W) / 2, gy = r.y() + TOP, gh = Math.max(8, r.h() - TOP - FOOT);
            // An inset like a slot's; red round it when short of the mark.
            g.fill(gx - 1, gy - 1, gx + GAUGE_W + 1, gy + gh + 1, e.short_() ? SHORT : LIGHT);
            g.fill(gx - 1, gy - 1, gx + GAUGE_W, gy + gh, e.short_() ? SHORT : FRAME);
            g.fill(gx, gy, gx + GAUGE_W, gy + gh, EMPTY);
            double share = e.capacity() <= 0 ? 0 : Math.clamp(e.held() / e.capacity(), 0, 1);
            int full = (int) Math.ceil(share * gh);
            if (full > 0) g.fill(gx, gy + gh - full, gx + GAUGE_W, gy + gh, e.colour());
            if (e.tick() > 0 && e.capacity() > 0) {
                int ty = gy + gh - (int) Math.round(Math.min(1, e.tick() / e.capacity()) * gh);
                g.fill(gx - 3, ty, gx + GAUGE_W + 3, ty + 1, TICK);
            }
            String amount = e.amount() != null ? e.amount() : litres(e.held());
            amount(g, font, amount, cx + COLUMN / 2f, r.bottom() - FOOT + 6);
            if (mx >= cx && mx < cx + COLUMN && my >= r.y() && my < r.bottom()) {
                tip = new ArrayList<>();
                tip.add(e.name());
                if (e.amount() == null) tip.add(Rows.row("held", litres(e.held()), litres(e.capacity())));
                tip.addAll(e.tip());
            }
        }
        return tip;
    }

    /** The amount under a gauge, centred at x: shrunk to fit its column where it's wider (16,333 L; 1282 kPa). */
    private static void amount(GuiGraphics g, Font font, String text, float x, int y) {
        int w = font.width(text), room = COLUMN + SPACE - 2;
        if (w <= room) {
            g.drawString(font, text, Math.round(x - w / 2f), y, LABEL, false);
            return;
        }
        float k = room / (float) w;
        g.pose().pushPose();
        g.pose().translate(x - room / 2f, y + (1 - k) * font.lineHeight / 2f, 0);
        g.pose().scale(k, k, 1);
        g.drawString(font, text, 0, 0, LABEL, false);
        g.pose().popPose();
    }

    /** An amount in litres: a decimal place under ten. */
    public static String litres(double l) {
        return String.format(Locale.ROOT, l < 10 ? "%.1f L" : "%,.0f L", l);
    }

    private static void panel(GuiGraphics g, Rect r) {
        int x = r.x(), y = r.y(), w = r.w(), h = r.h();
        g.fill(x + 1, y, x + w - 1, y + 1, 0xFF000000);
        g.fill(x + 1, y + h - 1, x + w - 1, y + h, 0xFF000000);
        g.fill(x, y + 1, x + 1, y + h - 1, 0xFF000000);
        g.fill(x + w - 1, y + 1, x + w, y + h - 1, 0xFF000000);
        g.fill(x + 1, y + 1, x + w - 1, y + h - 1, PANEL);
        g.fill(x + 1, y + 1, x + w - 3, y + 3, LIGHT);
        g.fill(x + 1, y + 1, x + 3, y + h - 3, LIGHT);
        g.fill(x + 3, y + h - 3, x + w - 1, y + h - 1, SHADOW);
        g.fill(x + w - 3, y + 3, x + w - 1, y + h - 1, SHADOW);
        g.fill(x + 3, y + 3, x + 4, y + 4, LIGHT);
        g.fill(x + w - 4, y + h - 4, x + w - 3, y + h - 3, SHADOW);
    }
}
