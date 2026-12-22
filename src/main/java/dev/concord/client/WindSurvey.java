package dev.concord.client;

import dev.concord.network.WindMapPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** The wind: white where it's calmest to black where it's windiest, with streaks the way it blows. */
final class WindSurvey implements Survey {
    private static final int STREAK = 0xFF5AA9E6;
    private static final String[] POINTS = {"n", "ne", "e", "se", "s", "sw", "w", "nw"};
    private final SurveyShade shade = new SurveyShade("wind");
    private WindMapPayload built;

    @Override
    public String id() {
        return "wind";
    }

    @Override
    public void request(int radius) {
        PacketDistributor.sendToServer(new dev.concord.network.WindMapRequestPayload(ClientState.mapCentre(), radius));
    }

    private static WindMapPayload forArea(Area a) {
        WindMapPayload w = ClientState.wind;
        return w != null && w.centre() == a.centre() && w.radius() == a.radius() ? w : null;
    }

    private static Component compass(double from) {
        return Component.translatable("concord.compass." + POINTS[dev.concord.sim.wind.Wind.point(from)]);
    }

    @Override
    public void draw(GuiGraphics g, Area a) {
        WindMapPayload w = forArea(a);
        if (w == null) return;
        if (built != w) {
            shade.paint(w.size(), (x, z) -> {
                int v = 255 - (int) Math.round(w.shade(x, z) * 255);
                return 0xE0000000 | v << 16 | v << 8 | v;
            });
            built = w;
        }
        shade.draw(g, a);
        streaks(g, a, w);
    }

    /** Streaks the way it blows, longer where it's windier, about a dozen across. */
    private static void streaks(GuiGraphics g, Area a, WindMapPayload w) {
        int size = w.size();
        int every = Math.max(1, Math.round(size / 12f));
        double px = a.size() / (double) size;
        for (int sz = every / 2; sz < size; sz += every) {
            for (int sx = every / 2; sx < size; sx += every) {
                double[] t = dev.concord.sim.wind.Wind.toward(w.from(sx, sz));
                double len = every * px * (0.35 + 0.3 * w.shade(sx, sz));
                double cx = a.x() + (sx + 0.5) * px, cy = a.y() + (sz + 0.5) * px;
                double ax = cx - t[0] * len / 2, ay = cy - t[1] * len / 2;
                int steps = (int) Math.ceil(len);
                for (int i = 0; i <= steps; i++) {
                    double f = i / (double) Math.max(1, steps);
                    int x = (int) Math.round(ax + t[0] * len * f), y = (int) Math.round(ay + t[1] * len * f);
                    g.fill(x, y, x + 1, y + 1, STREAK);
                }
                // The head: two short barbs back from the downwind end.
                double hx = ax + t[0] * len, hy = ay + t[1] * len;
                for (int side = -1; side <= 1; side += 2) {
                    double bx = -t[0] * 0.8 + side * -t[1] * 0.6, by = -t[1] * 0.8 + side * t[0] * 0.6;
                    for (int i = 1; i <= 3; i++) {
                        int x = (int) Math.round(hx + bx * i), y = (int) Math.round(hy + by * i);
                        g.fill(x, y, x + 1, y + 1, STREAK);
                    }
                }
            }
        }
    }

    /** The shades' scale and today's prevailing direction. */
    @Override
    public int panel(GuiGraphics g, Font font, int x, int y, int w) {
        y += 4;
        for (int i = 0; i < w; i++) {
            int v = 255 - Math.round(i * 255f / (w - 1));
            g.fill(x + i, y, x + i + 1, y + 6, 0xFF000000 | v << 16 | v << 8 | v);
        }
        g.renderOutline(x - 1, y - 1, w + 2, 8, 0xFF606060);
        WindMapPayload wind = ClientState.wind;
        if (wind == null) return 12;
        String lo = String.format(java.util.Locale.ROOT, "%.1f", wind.scale().lo()), hi = String.format(java.util.Locale.ROOT, "%.1f m/s", wind.scale().hi());
        g.drawString(font, lo, x, y + 9, 0xFF909090);
        g.drawString(font, hi, x + w - font.width(hi), y + 9, 0xFF909090);
        g.drawString(font, Component.translatable("concord.screen.map.wind_from", compass(wind.scale().from())), x, y + 20, 0xFF909090);
        return 34;
    }

    @Override
    public void hover(Area a, int cx, int cz, double mouseX, double mouseY, List<Component> lines) {
        WindMapPayload w = forArea(a);
        if (w == null) return;
        double sp = a.size() / (double) w.size();
        int sx = Mth.clamp((int) ((mouseX - a.x()) / sp), 0, w.size() - 1), sz = Mth.clamp((int) ((mouseY - a.y()) / sp), 0, w.size() - 1);
        lines.add(Component.translatable("concord.screen.map.wind_here",
                String.format(java.util.Locale.ROOT, "%.1f", w.speed(sx, sz)), compass(w.from(sx, sz))).withColor(0xFF000000 | STREAK));
    }

    @Override
    public void close() {
        shade.close();
        built = null;
    }
}
