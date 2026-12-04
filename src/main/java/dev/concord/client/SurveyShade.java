package dev.concord.client;

import com.mojang.blaze3d.platform.NativeImage;
import dev.concord.Concord;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;

/** A survey view's shading: a square texture stretched over the map, see-through where its pixels are. */
final class SurveyShade {
    /** Fills in a pixel (ABGR, as NativeImage keeps them) for each sample. */
    interface Pixels {
        int at(int x, int z);
    }

    private final ResourceLocation id;
    private DynamicTexture texture;
    private int size;

    SurveyShade(String name) {
        id = ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claim_map_" + name);
    }

    /** Paints it afresh, size samples across. */
    void paint(int across, Pixels pixels) {
        Minecraft mc = Minecraft.getInstance();
        if (texture == null || size != across) {
            if (texture != null) mc.getTextureManager().release(id);
            texture = new DynamicTexture(new NativeImage(across, across, true));
            size = across;
            mc.getTextureManager().register(id, texture);
        }
        NativeImage img = texture.getPixels();
        if (img == null) return;
        for (int z = 0; z < across; z++) {
            for (int x = 0; x < across; x++) img.setPixelRGBA(x, z, pixels.at(x, z));
        }
        texture.upload();
    }

    /** Over the map square, blended so the terrain shows through. */
    void draw(GuiGraphics g, Survey.Area a) {
        if (texture == null) return;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        com.mojang.blaze3d.systems.RenderSystem.defaultBlendFunc();
        g.blit(id, a.x(), a.y(), a.size(), a.size(), 0, 0, size, size, size, size);
        com.mojang.blaze3d.systems.RenderSystem.disableBlend();
    }

    void close() {
        if (texture == null) return;
        Minecraft.getInstance().getTextureManager().release(id);
        texture = null;
    }

    /** An ABGR pixel from a colour (RGB) and how solid it is (0 to 255). */
    static int abgr(int rgb, int alpha) {
        return alpha << 24 | (rgb & 0xFF) << 16 | (rgb & 0xFF00) | (rgb >> 16) & 0xFF;
    }
}
