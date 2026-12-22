package dev.concord.client;

import com.mojang.math.Axis;
import dev.concord.network.WaterMapPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Locale;

/**
 * Ground water, by two measures that can each be ticked: how far down it is (pale shallow to dark
 * deep) and how fast it refills (amber slow to blue quick). Both ticked, a chunk shows both at once:
 * pale blue is shallow and quick, dark amber deep and slow.
 */
final class WaterSurvey implements Survey {
    private static final int ROW = 11, BOX = 7, KEY_CELL = 9, KEY_STEPS = 4;
    private final SurveyShade shade = new SurveyShade("water");
    private WaterMapPayload built;
    private boolean builtDepth, builtRefill;

    @Override
    public String id() {
        return "water";
    }

    @Override
    public void request(int radius) {
        PacketDistributor.sendToServer(new dev.concord.network.WaterMapRequestPayload(ClientState.mapCentre(), radius));
    }

    private static WaterMapPayload forArea(Area a) {
        WaterMapPayload w = ClientState.water;
        return w != null && w.centre() == a.centre() && w.radius() == a.radius() ? w : null;
    }

    /**
     * A chunk's colour (RGB) from its depth and refilling, each 0 to 1 and each counted only if its
     * measure is ticked: depth is how dark, refilling the hue from amber to blue.
     */
    static int colour(double depth, double refill, boolean byDepth, boolean byRefill) {
        double hue = byRefill ? 35 + 170 * refill : 205, light = byDepth ? 0.78 - 0.48 * depth : 0.55, sat = 0.55;
        double c = (1 - Math.abs(2 * light - 1)) * sat, h = hue / 60, x = c * (1 - Math.abs(h % 2 - 1)), m = light - c / 2;
        double r = h < 1 ? c : h < 2 ? x : h < 4 ? 0 : h < 5 ? x : c;
        double gr = h < 1 ? x : h < 3 ? c : h < 4 ? x : 0;
        double b = h < 2 ? 0 : h < 3 ? x : h < 5 ? c : x;
        return (int) Math.round((r + m) * 255) << 16 | (int) Math.round((gr + m) * 255) << 8 | (int) Math.round((b + m) * 255);
    }

    @Override
    public void draw(GuiGraphics g, Area a) {
        WaterMapPayload w = forArea(a);
        if (w == null) return;
        boolean byDepth = ClientState.waterDepth, byRefill = ClientState.waterRefill;
        if (built != w || builtDepth != byDepth || builtRefill != byRefill) {
            shade.paint(a.n(), (x, z) -> SurveyShade.abgr(colour(w.depthShare(x, z), w.refillShare(x, z), byDepth, byRefill), 0xE0));
            built = w;
            builtDepth = byDepth;
            builtRefill = byRefill;
        }
        shade.draw(g, a);
    }

    private static String number(double v, int places) {
        return String.format(Locale.ROOT, "%." + places + "f", v);
    }

    private static void measure(GuiGraphics g, Font font, int x, int y, int w, boolean on, String key, Component range) {
        g.renderOutline(x, y, BOX + 2, BOX + 2, 0xFF909090);
        if (on) g.fill(x + 2, y + 2, x + BOX, y + BOX, 0xFFFFAA00);
        g.drawString(font, Component.translatable("concord.screen.map.water." + key), x + BOX + 6, y + 1, on ? 0xFFFFFFFF : 0xFF909090);
        if (range != null) g.drawString(font, range, x + w - font.width(range), y + 1, 0xFF909090);
    }

    /** Its two measures, each with a tick and its range over the map; then the key for what's ticked. */
    @Override
    public int panel(GuiGraphics g, Font font, int x, int y, int w) {
        WaterMapPayload water = ClientState.water;
        boolean byDepth = ClientState.waterDepth, byRefill = ClientState.waterRefill;
        y += 2;
        measure(g, font, x, y, w, byDepth, "depth", water == null ? null : Component.translatable("concord.screen.map.water.depth_range",
                number(water.scale().depthLo(), 0), number(water.scale().depthHi(), 0)));
        measure(g, font, x, y + ROW, w, byRefill, "refill", water == null ? null : Component.translatable("concord.screen.map.water.refill_range",
                number(water.scale().refillLo(), 2), number(water.scale().refillHi(), 2)));
        int ky = y + 2 * ROW + 6;
        if (byDepth && byRefill) {
            // A square: deeper to the right, quicker upwards.
            int kx = x + 12, side = KEY_CELL * KEY_STEPS;
            for (int row = 0; row < KEY_STEPS; row++) {
                for (int col = 0; col < KEY_STEPS; col++) {
                    int rgb = colour(col / (KEY_STEPS - 1.0), 1 - row / (KEY_STEPS - 1.0), true, true);
                    g.fill(kx + col * KEY_CELL, ky + row * KEY_CELL, kx + (col + 1) * KEY_CELL, ky + (row + 1) * KEY_CELL, 0xFF000000 | rgb);
                }
            }
            g.renderOutline(kx - 1, ky - 1, side + 2, side + 2, 0xFF606060);
            Component quicker = Component.translatable("concord.screen.map.water.quicker");
            g.pose().pushPose();
            g.pose().translate(x, ky + side / 2f + font.width(quicker) / 2f, 0);
            g.pose().mulPose(Axis.ZP.rotationDegrees(-90));
            g.drawString(font, quicker, 0, 0, 0xFF909090);
            g.pose().popPose();
            g.drawString(font, Component.translatable("concord.screen.map.water.deeper"), kx, ky + side + 3, 0xFF909090);
            return 2 * ROW + 8 + side + 14;
        }
        // One measure: a bar from its least to its most.
        for (int i = 0; i < w; i++) {
            double t = i / (double) (w - 1);
            g.fill(x + i, ky, x + i + 1, ky + 6, 0xFF000000 | colour(t, t, byDepth, byRefill));
        }
        g.renderOutline(x - 1, ky - 1, w + 2, 8, 0xFF606060);
        return 2 * ROW + 8 + 10;
    }

    /** Ticks a measure on or off; one always stays on. */
    @Override
    public boolean click(Font font, int x, int y, int w, double mouseX, double mouseY) {
        if (mouseX < x || mouseX >= x + w || mouseY < y + 2 || mouseY >= y + 2 + 2 * ROW) return false;
        boolean first = mouseY < y + 2 + ROW;
        if (first && (!ClientState.waterDepth || ClientState.waterRefill)) ClientState.waterDepth = !ClientState.waterDepth;
        if (!first && (!ClientState.waterRefill || ClientState.waterDepth)) ClientState.waterRefill = !ClientState.waterRefill;
        return true;
    }

    @Override
    public void hover(Area a, int cx, int cz, double mouseX, double mouseY, List<Component> lines) {
        WaterMapPayload w = forArea(a);
        if (w == null) return;
        double drawn = w.drawn(cx, cz);
        int blue = 0xFF7FB4FF;
        lines.add(Component.translatable("concord.screen.map.water.here", number(w.depth(cx, cz) + drawn, 0)).withColor(blue));
        lines.add(Component.translatable("concord.screen.map.water.refills", number(w.refill(cx, cz), 2)).withColor(blue));
        if (drawn >= 0.05) lines.add(Component.translatable("concord.screen.map.water.drawn", number(drawn, 1)).withColor(0xFF909090));
    }

    @Override
    public void close() {
        shade.close();
        built = null;
    }
}
