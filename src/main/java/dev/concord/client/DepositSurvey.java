package dev.concord.client;

import dev.concord.network.DepositMapPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.function.Consumer;

/** Ore deposits: one family at a time, its colour more solid the richer the chunk. */
final class DepositSurvey implements Survey {
    /** The key's abundance steps. */
    private static final double[] KEY = {0.85, 0.6, 0.35, 0.15};
    private final SurveyShade shade = new SurveyShade("deposits");
    private DepositMapPayload built;

    @Override
    public String id() {
        return "deposits";
    }

    @Override
    public void request(int radius) {
        PacketDistributor.sendToServer(new dev.concord.network.DepositMapRequestPayload(ClientState.depositFamily, ClientState.mapCentre(), radius));
    }

    private static DepositMapPayload forArea(Area a) {
        DepositMapPayload d = ClientState.deposits;
        return d != null && d.centre() == a.centre() && d.radius() == a.radius() ? d : null;
    }

    /** The family's colour (RGB): spread round the colour wheel by its index. */
    private static int colour(int index) {
        float hue = (index * 0.618034f) % 1f;
        return java.awt.Color.HSBtoRGB(hue, 0.85f, 0.95f) & 0xFFFFFF;
    }

    /** Clear when there's none, more solid the richer. */
    private static int pixel(int rgb, double a) {
        return a < 0.02 ? 0 : SurveyShade.abgr(rgb, (int) (70 + 175 * a));
    }

    private static String familyKey(DepositMapPayload d) {
        if (d.families().isEmpty()) return "concord.screen.map.no_families";
        return "concord.family." + d.families().get(d.family()).replace(':', '.');
    }

    @Override
    public void draw(GuiGraphics g, Area a) {
        DepositMapPayload d = forArea(a);
        if (d == null) return;
        if (built != d) {
            int rgb = colour(d.family());
            shade.paint(a.n(), (x, z) -> pixel(rgb, d.at(x, z)));
            built = d;
        }
        shade.draw(g, a);
    }

    private void family(int step) {
        int count = ClientState.deposits == null ? 1 : Math.max(1, ClientState.deposits.families().size());
        ClientState.depositFamily = Math.floorMod(ClientState.depositFamily + step, count);
        request(ClientState.mapRadius);
    }

    @Override
    public void widgets(Consumer<AbstractWidget> add, Runnable rebuild, int x, int y, int w) {
        add.accept(dev.concord.client.ui.FlatButton.of(Component.literal("◂"), b -> family(-1)).bounds(x, y, 16, 16).build());
        add.accept(dev.concord.client.ui.FlatButton.of(Component.literal("▸"), b -> family(1)).bounds(x + w - 16, y, 16, 16).build());
    }

    @Override
    public int panel(GuiGraphics g, Font font, int x, int y, int w) {
        DepositMapPayload d = ClientState.deposits;
        String name = d == null ? "…" : Component.translatable(familyKey(d)).getString();
        g.drawCenteredString(font, font.plainSubstrByWidth(name, w - 40), x + w / 2, y + 4, 0xFFFFFFFF);
        int rgb = d == null ? 0xFFFFFF : colour(d.family());
        int kx = x, ky = y + 22, each = w / KEY.length;
        for (double k : KEY) {
            g.fill(kx, ky, kx + 8, ky + 8, 0xFF1C1C1C);
            g.fill(kx, ky, kx + 8, ky + 8, (int) (70 + 175 * k) << 24 | rgb);
            g.drawString(font, Math.round(k * 100) + "%", kx + 10, ky, 0xFF909090);
            kx += each;
        }
        return 32;
    }

    @Override
    public void hover(Area a, int cx, int cz, double mouseX, double mouseY, List<Component> lines) {
        DepositMapPayload d = forArea(a);
        if (d == null) return;
        var level = Minecraft.getInstance().level;
        ChunkPos chunk = a.chunk(cx, cz);
        Component band;
        if (level != null && level.getChunkSource().hasChunk(chunk.x, chunk.z)) {
            int ground = level.getHeight(Heightmap.Types.WORLD_SURFACE, chunk.x * 16 + 8, chunk.z * 16 + 8);
            band = Component.translatable("concord.screen.map.deposit_y", ground - d.band().max(), ground - d.band().min());
        } else {
            band = Component.translatable("concord.screen.map.deposit_depth", d.band().min(), d.band().max());
        }
        lines.add(Component.literal(Component.translatable(familyKey(d)).getString() + " " + Math.round(d.at(cx, cz) * 100) + "% · ").append(band)
                .withColor(0xFF000000 | colour(d.family())));
    }

    @Override
    public void close() {
        shade.close();
        built = null;
    }
}
