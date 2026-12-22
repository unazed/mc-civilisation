package dev.concord.client;

import dev.concord.network.HumidityMapPayload;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;

/** How humid the land is, amber where it's arid to blue where it's humid: what soil holds by itself, and how far water reaches through it. */
final class HumiditySurvey implements Survey {
    private final SurveyShade shade = new SurveyShade("humidity");
    private HumidityMapPayload built;

    @Override
    public String id() {
        return "humidity";
    }

    @Override
    public void request(int radius) {
        PacketDistributor.sendToServer(new dev.concord.network.HumidityMapRequestPayload(ClientState.mapCentre(), radius));
    }

    private static HumidityMapPayload forArea(Area a) {
        HumidityMapPayload h = ClientState.humidity;
        return h != null && h.centre() == a.centre() && h.radius() == a.radius() ? h : null;
    }

    @Override
    public void draw(GuiGraphics g, Area a) {
        HumidityMapPayload h = forArea(a);
        if (h == null) return;
        if (built != h) {
            shade.paint(a.n(), (x, z) -> SurveyShade.abgr(WaterSurvey.colour(0, h.at(x, z), false, true), 0xE0));
            built = h;
        }
        shade.draw(g, a);
    }

    /** A bar from arid to humid. */
    @Override
    public int panel(GuiGraphics g, Font font, int x, int y, int w) {
        y += 4;
        for (int i = 0; i < w; i++) g.fill(x + i, y, x + i + 1, y + 6, 0xFF000000 | WaterSurvey.colour(0, i / (double) (w - 1), false, true));
        g.renderOutline(x - 1, y - 1, w + 2, 8, 0xFF606060);
        Component humid = Component.translatable("concord.screen.map.humidity.humid");
        g.drawString(font, Component.translatable("concord.screen.map.humidity.arid"), x, y + 9, 0xFF909090);
        g.drawString(font, humid, x + w - font.width(humid), y + 9, 0xFF909090);
        return 24;
    }

    @Override
    public void hover(Area a, int cx, int cz, double mouseX, double mouseY, List<Component> lines) {
        HumidityMapPayload h = forArea(a);
        if (h == null) return;
        double at = h.at(cx, cz);
        lines.add(Component.translatable("concord.screen.map.humidity.here", Math.round(at * 100)).withColor(0xFF7FB4FF));
        lines.add(Component.translatable("concord.screen.map.humidity.reach", dev.concord.sim.soil.Soil.reach(at)).withColor(0xFF7FB4FF));
    }

    @Override
    public void close() {
        shade.close();
        built = null;
    }
}
