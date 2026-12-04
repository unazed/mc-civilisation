package dev.concord.visuals;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.concord.client.ClientPlumes;
import dev.concord.network.PlumesPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL30;

import java.util.ArrayList;
import java.util.List;

/**
 * Heat shimmer: over a hot body (a firebox's shell, an oven, by how hot its outside is) and a hot
 * chimney mouth, the scene behind is bent by a rising column of warm air. The scene drawn so far is
 * copied, and each column draws that copy back over itself, nudged by noise rising with the air.
 * Full size (a shimmer is fine detail), and cheap: a handful of samples a pixel.
 */
final class Haze {
    private Haze() {
    }

    static ShaderInstance shader;
    /** The scene as drawn so far, copied each frame there's something to shimmer. */
    private static TextureTarget copy;
    private static final double RANGE = 64;

    /** A column: its foot (world), width and height (blocks), and strength (0 to 1). */
    private record Column(double x, double y, double z, float width, float height, float strength) {
    }

    static void render(RenderLevelStageEvent e, ClientLevel level, List<PlumesPayload.Plume> plumes) {
        Vec3 cam = e.getCamera().getPosition();
        List<Column> columns = new ArrayList<>();
        for (PlumesPayload.Haze h : ClientPlumes.hazes()) {
            // A firebox's brick shell at 100 °C barely stirs the air; at 300 °C and up, plainly.
            float s = Mth.clamp((h.celsius() - 60) / 260f, 0, 1);
            if (s > 0) columns.add(new Column(h.at().getX() + 0.5, h.at().getY() + 1, h.at().getZ() + 0.5, 1.3f, 1.4f + 1.6f * s, s));
        }
        for (PlumesPayload.Plume p : plumes) {
            // The gas out of a chimney is far hotter than any shell: it shimmers over the mouth.
            float s = Mth.clamp((p.celsius() - 80) / 350f, 0, 1);
            if (s <= 0 || p.side() == net.minecraft.core.Direction.DOWN.ordinal()) continue;
            double y = p.at().getY() + (p.side() == net.minecraft.core.Direction.UP.ordinal() ? 0 : 0.5);
            columns.add(new Column(p.at().getX() + 0.5, y, p.at().getZ() + 0.5, Math.max(0.6f, p.bore() * 3), 1.5f + 1.5f * s, s));
        }
        columns.removeIf(c -> cam.distanceToSqr(c.x, c.y, c.z) > RANGE * RANGE);
        if (columns.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        if (copy == null) {
            copy = new TextureTarget(main.width, main.height, false, Minecraft.ON_OSX);
            copy.setFilterMode(GL11.GL_LINEAR);
        } else if (copy.width != main.width || copy.height != main.height) {
            copy.resize(main.width, main.height, Minecraft.ON_OSX);
            copy.setFilterMode(GL11.GL_LINEAR);
        }
        GlStateManager._glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, main.frameBufferId);
        GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, copy.frameBufferId);
        GlStateManager._glBlitFrameBuffer(0, 0, main.width, main.height, 0, 0, copy.width, copy.height, GL11.GL_COLOR_BUFFER_BIT, GL11.GL_NEAREST);

        // Onto what the level was drawing into (under Fabulous, the particles' own layer).
        RenderTarget back = e.getLevelRenderer().getParticlesTarget();
        (back != null ? back : main).bindWrite(true);
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = ((level.getGameTime() % 72000L) + partial) / 20f;
        RenderSystem.setShader(() -> shader);
        shader.setSampler("SceneSampler", copy.getColorTextureId());
        shader.setSampler("DepthSampler", main.getDepthTextureId());
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableCull(); // all faces: the shader keeps the one each ray leaves by
        for (Column c : columns) {
            float x = (float) (c.x - cam.x), y = (float) (c.y - cam.y), z = (float) (c.z - cam.z), half = c.width / 2;
            shader.safeGetUniform("Source").set(x, y, z);
            shader.safeGetUniform("Size").set(c.width, c.height, c.strength);
            shader.safeGetUniform("Time").set(time);
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            Plumes.box(b, x - half, y, z - half, x + half, y + c.height, z + half, false);
            MeshData mesh = b.build();
            if (mesh != null) Plumes.draw(shader, mesh, copy.getColorTextureId(), main.getDepthTextureId());
        }
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }
}
