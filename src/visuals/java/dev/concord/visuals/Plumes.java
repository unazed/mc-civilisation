package dev.concord.visuals;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.concord.client.ClientPlumes;
import dev.concord.network.PlumesPayload;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;

import java.io.IOException;
import java.util.List;

/**
 * Smoke from chimneys. Each vent the server sends (what comes out, how hot, how much of it is smoke)
 * gets a box over it, and a shader marches rays through the box, through a column of drifting noise
 * that widens and thins as it rises: thick dark smoke from a choked fire, thin pale wisps from a
 * clean one, a warm glow at the mouth of a hot one, nothing from a cold chimney. It's drawn as its
 * own geometry after the particles, never into the terrain, so Sodium leaves it alone; with an Iris
 * shaderpack on (which replaces the whole pipeline) it falls back to smoke particles.
 */
final class Plumes {
    private Plumes() {
    }

    private static ShaderInstance shader, blit;
    /** The plumes are drawn into this, smaller than the screen, then stretched over the scene. */
    private static TextureTarget target;

    static void registerShaders(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(ConcordVisuals.MODID, "plume"), DefaultVertexFormat.POSITION), s -> shader = s);
            e.registerShader(new ShaderInstance(e.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(ConcordVisuals.MODID, "plume_blit"), DefaultVertexFormat.POSITION), s -> blit = s);
        } catch (IOException ex) {
            // Plumes are a nicety: without their shaders they're simply not drawn (particles stand in).
            shader = blit = null;
            com.mojang.logging.LogUtils.getLogger().error("concord_visuals: couldn't load the plume shaders, using particles", ex);
        }
    }

    /** How a vent's numbers look: the column's width and height (blocks), mouth radius, thickness (0 to 1), rise, glow. */
    record Look(float width, float height, float mouth, float thick, float rise, float glow) {
        static Look of(PlumesPayload.Plume p) {
            float flow = Math.max(0, p.flow()); // g/s
            // Flue gas is mostly air: a few percent of smoke already reads as thick.
            float thick = Mth.clamp((float) Math.sqrt(Math.max(0, p.smoke()) / 0.15f), 0.08f, 1f);
            return new Look(Mth.clamp(1.4f + flow / 8f, 1.4f, 4.5f), Mth.clamp(3f + flow / 1.5f, 3f, 16f),
                    Math.max(0.12f, p.bore() * 0.6f), thick, 0.35f + flow / 25f, Mth.clamp((p.celsius() - 80f) / 450f, 0f, 1f));
        }
    }

    // ---- the volumetric plume ----

    /**
     * What's drawn for a vent, eased toward its latest reading each frame (readings come once a
     * second; snapping to them made the column jump), and how far its smoke has risen so far.
     */
    private static final class Shown {
        float width, height, mouth, thick, rise, glow, scroll;
        boolean fresh = true;

        void ease(Look to, float dt) {
            float k = fresh ? 1 : 1 - (float) Math.exp(-dt / 1.5f);
            fresh = false;
            width += (to.width() - width) * k;
            height += (to.height() - height) * k;
            mouth += (to.mouth() - mouth) * k;
            thick += (to.thick() - thick) * k;
            rise += (to.rise() - rise) * k;
            glow += (to.glow() - glow) * k;
            scroll = (scroll + rise * dt) % 4096f;
        }
    }

    private static final java.util.Map<BlockPos, Shown> SHOWN = new java.util.HashMap<>();
    private static long lastFrame;

    static void render(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || shader == null || blit == null || !VisualsConfig.PLUMES.get() || particlesInstead()) return;
        List<PlumesPayload.Plume> plumes = ClientPlumes.now();
        ClientLevel level = Minecraft.getInstance().level;
        if (plumes.isEmpty() || level == null) return;
        Vec3 cam = e.getCamera().getPosition();
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        float time = ((level.getGameTime() % 72000L) + partial) / 20f;
        float skyDark = level.getSkyDarken(partial);
        long now = System.nanoTime();
        float dt = lastFrame == 0 ? 0 : Math.min(0.25f, (now - lastFrame) / 1e9f);
        lastFrame = now;
        java.util.Set<BlockPos> live = new java.util.HashSet<>();

        // Which are near enough, farthest first (each is laid over those behind it).
        List<PlumesPayload.Plume> near = new java.util.ArrayList<>();
        for (PlumesPayload.Plume p : plumes) {
            if (p.side() == Direction.DOWN.ordinal()) continue; // breathing down into a room: no column to see
            if (cam.distanceToSqr(p.at().getX() + 0.5, p.at().getY() + 0.5, p.at().getZ() + 0.5) > 160 * 160) continue;
            near.add(p);
        }
        for (PlumesPayload.Plume p : plumes) live.add(p.at());
        SHOWN.keySet().retainAll(live);
        if (near.isEmpty()) return;
        near.sort(java.util.Comparator.comparingDouble((PlumesPayload.Plume p) ->
                -cam.distanceToSqr(p.at().getX() + 0.5, p.at().getY() + 0.5, p.at().getZ() + 0.5)));

        // Into a target a fraction of the screen's size: smoke is soft, and a quarter of the pixels
        // is a quarter of the cost. It has no depth of its own; the shader stops at the scene's.
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = mc.getMainRenderTarget();
        float scale = VisualsConfig.SCALE.get().floatValue();
        int w = Math.max(1, Math.round(main.width * scale)), h = Math.max(1, Math.round(main.height * scale));
        if (target == null) {
            target = new TextureTarget(w, h, false, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        } else if (target.width != w || target.height != h) {
            target.resize(w, h, Minecraft.ON_OSX);
            target.setFilterMode(GL11.GL_LINEAR);
        }
        target.setClearColor(0, 0, 0, 0);
        target.clear(Minecraft.ON_OSX);
        target.bindWrite(true);

        shader.setSampler("DepthSampler", main.getDepthTextureId());
        RenderSystem.setShader(() -> shader);
        // A core shader sets no blending of its own (only post effects do): set it here. Colours are
        // premultiplied by alpha, so plumes and then the scene can be laid on one over another.
        RenderSystem.enableBlend();
        RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                GlStateManager.SourceFactor.ONE, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.enableCull();
        for (PlumesPayload.Plume p : near) {
            BlockPos at = p.at();
            Shown look = SHOWN.computeIfAbsent(at, k -> new Shown());
            look.ease(Look.of(p), dt);
            double sx = at.getX() + 0.5, sy = at.getY() + (p.side() == Direction.UP.ordinal() ? 0 : 0.5), sz = at.getZ() + 0.5;
            float x = (float) (sx - cam.x), y = (float) (sy - cam.y), z = (float) (sz - cam.z);
            float half = look.width / 2, top = look.height;
            // Lit as the air a few blocks up is: by the sky, and only a little by lamps (a lit
            // firebox floods its own chimney's mouth with light, which made the smoke glow at night).
            BlockPos up = at.above(3);
            int sky = level.getBrightness(LightLayer.SKY, up), block = level.getBrightness(LightLayer.BLOCK, up);
            float light = Mth.clamp(Math.max(sky / 15f * skyDark, block / 15f * 0.35f), 0.06f, 1f);

            shader.safeGetUniform("Source").set(x, y, z);
            shader.safeGetUniform("Size").set(look.width, top, look.mouth);
            shader.safeGetUniform("Params").set(look.thick, look.scroll, look.glow, time + (at.hashCode() & 255));
            shader.safeGetUniform("Light").set(light);
            shader.safeGetUniform("Steps").set((float) VisualsConfig.STEPS.get());

            // From inside the box its far faces are drawn (wound the other way round, so culling keeps them).
            boolean inside = Math.abs(x) < half && Math.abs(z) < half && y < 0 && y + top > 0;
            BufferBuilder b = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
            box(b, x - half, y, z - half, x + half, y + top, z + half, inside);
            MeshData mesh = b.build();
            if (mesh != null) draw(shader, mesh, main.getDepthTextureId());
        }

        // Back onto what the level was drawing into (under Fabulous, the particles' own layer).
        RenderTarget back = e.getLevelRenderer().getParticlesTarget();
        (back != null ? back : main).bindWrite(true);
        blit.setSampler("PlumeSampler", target.getColorTextureId());
        RenderSystem.setShader(() -> blit);
        BufferBuilder q = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        q.addVertex(-1, -1, 0);
        q.addVertex(1, -1, 0);
        q.addVertex(1, 1, 0);
        q.addVertex(-1, 1, 0);
        RenderSystem.disableCull();
        draw(blit, q.buildOrThrow(), target.getColorTextureId());
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.depthMask(true);
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableBlend();
    }

    /**
     * Draws mesh with s, its one sampler (unit 0) bound to texture by hand. GlStateManager skips a
     * bind it believes is already in place, and another renderer (Sodium) can leave the real binding
     * or active unit different from what it believes: the plume then read some other texture as the
     * scene's depth, and smoke showed through walls. So the unit and the binding are forced.
     */
    private static void draw(ShaderInstance s, MeshData mesh, int texture) {
        s.setDefaultUniforms(VertexFormat.Mode.QUADS, RenderSystem.getModelViewMatrix(), RenderSystem.getProjectionMatrix(),
                Minecraft.getInstance().getWindow());
        s.apply();
        int was = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE1); // whichever the cache believed, the next is a real call
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(0);
        GlStateManager._bindTexture(texture);
        BufferUploader.draw(mesh);
        GlStateManager._activeTexture(was);
        s.clear();
    }

    /** A box's six faces, counter-clockwise seen from outside (from inside, if flipped). */
    private static void box(BufferBuilder b, float x0, float y0, float z0, float x1, float y1, float z1, boolean flip) {
        float[][] faces = {
                {x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0}, // up
                {x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1}, // down
                {x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1}, // east
                {x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0}, // west
                {x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1}, // south
                {x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0}, // north
        };
        for (float[] f : faces) {
            for (int i = 0; i < 4; i++) {
                int v = flip ? 3 - i : i;
                b.addVertex(f[v * 3], f[v * 3 + 1], f[v * 3 + 2]);
            }
        }
    }

    // ---- the particle fallback ----

    static void tick(ClientTickEvent.Post e) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = mc.level;
        if (level == null || mc.isPaused() || !VisualsConfig.PLUMES.get() || !particlesInstead()) return;
        var random = level.getRandom();
        for (PlumesPayload.Plume p : ClientPlumes.now()) {
            Look look = Look.of(p);
            // About as many puffs as the smoke is thick and the draught strong.
            float chance = look.thick() * Mth.clamp(p.flow() / 10f, 0.15f, 1.5f) * 0.6f;
            while (chance > 0) {
                if (random.nextFloat() < chance) {
                    BlockPos at = p.at();
                    level.addAlwaysVisibleParticle(ParticleTypes.CAMPFIRE_COSY_SMOKE, true,
                            at.getX() + 0.5 + (random.nextFloat() - 0.5) * 0.3, at.getY() + 0.1, at.getZ() + 0.5 + (random.nextFloat() - 0.5) * 0.3,
                            0, 0.03 + look.rise() * 0.05, 0);
                }
                chance -= 1;
            }
        }
    }

    private static long irisCheckedAt;
    private static boolean irisOn;

    /** Particles instead of the volumetric plume: asked for, or a shaderpack's in use. */
    private static boolean particlesInstead() {
        if (VisualsConfig.PARTICLES.get() || shader == null || blit == null) return true;
        long now = System.currentTimeMillis();
        if (now - irisCheckedAt > 1000) {
            irisCheckedAt = now;
            irisOn = shaderpackInUse();
        }
        return irisOn;
    }

    /** Iris's own API, asked by reflection so it isn't needed to build or run. */
    private static boolean shaderpackInUse() {
        try {
            Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            Object iris = api.getMethod("getInstance").invoke(null);
            return (Boolean) api.getMethod("isShaderPackInUse").invoke(iris);
        } catch (ReflectiveOperationException | LinkageError | ClassCastException ex) {
            return false;
        }
    }
}
