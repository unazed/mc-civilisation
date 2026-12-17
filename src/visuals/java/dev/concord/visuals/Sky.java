package dev.concord.visuals;

import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.material.FogType;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterDimensionSpecialEffectsEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.ViewportEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;

/**
 * The overworld's sky and clouds, drawn by the addon in place of vanilla's: one quad over the screen at the far
 * end of the view, after the land's been drawn, so only the pixels still empty are worked out
 * ({@code shaders/core/sky.*}). What it looks like is {@link SkyLook}; the numbers here are the ones settled on
 * in the sketch. Off ({@code sky} in the settings) or with a shaderpack on, vanilla draws its own.
 */
final class Sky {
    private Sky() {
    }

    // The clouds' shape, in the sketch's own lengths: a cloud block is CELL wide and half as tall, their base BASE up.
    private static final int SEED = 57;
    private static final float SIZE = 1.25f, PUFF = 570, BASE = 960, CELL = 48, LUMPS = 1.05f;
    /**
     * Blocks to one of the sketch's lengths. Everything in the shader is in the sketch's, the eye's place
     * divided by this: so the sky looks from the ground as it was drawn, and the clouds are 16 blocks to a cell
     * with their base at 320, over the build limit and near enough to climb to and to slide by as you travel.
     */
    private static final float SCALE = 1 / 3f;
    /** How far the world's light under the sky takes the sky's colour. */
    private static final float TINT = 0.7f;
    // How edges, tones and the sky's bands dither into each other.
    private static final float SOFT = 1, BLEND = 0.75f, BANDS = 2, SKY_DITHER = 1, SKY_DOT = 1, STREAK = 0.5f;
    /** Blocks a tick the clouds drift (east). */
    private static final double DRIFT = 0.3;
    /** Under rain, this much cloud. */
    private static final float RAIN_CLOUD = 0.56f;

    private static ShaderInstance shader, mapShader;
    private static final Map<String, Integer> PLACES = new HashMap<>();
    /** Where cloud is, a texel to a cell (sky_map): drawn once, and again when the eye has gone far from its middle. */
    private static TextureTarget map;
    private static int mapX, mapZ;
    private static boolean mapStale = true;
    private static final int MAP = 1024, MAP_FAR = 200;
    /** The sky was asked for this frame (and nothing hides it): drawn once the land has been. */
    private static boolean wanted, overWanted;
    /** Added to the count of half days the dice go by (the /sky command): for looking through other days' skies. */
    private static long skip;
    /** What the sky's colours do to light from the sky (each of red, green, blue times this), as last worked out. */
    private static float[] tint = {1, 1, 1};

    static void registerShaders(RegisterShadersEvent e) {
        try {
            e.registerShader(new ShaderInstance(e.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(ConcordVisuals.MODID, "sky"), DefaultVertexFormat.POSITION), s -> {
                shader = s;
                PLACES.clear();
            });
            e.registerShader(new ShaderInstance(e.getResourceProvider(),
                    ResourceLocation.fromNamespaceAndPath(ConcordVisuals.MODID, "sky_map"), DefaultVertexFormat.POSITION), s -> {
                mapShader = s;
                mapStale = true;
            });
        } catch (IOException ex) {
            shader = mapShader = null;   // then vanilla draws its own sky
        }
    }

    static void registerEffects(RegisterDimensionSpecialEffectsEvent e) {
        e.register(BuiltinDimensionTypes.OVERWORLD_EFFECTS, new DimensionSpecialEffects.OverworldEffects() {
            @Override
            public boolean renderSky(ClientLevel level, int ticks, float partialTick, Matrix4f modelViewMatrix, Camera camera,
                                     Matrix4f projectionMatrix, boolean isFoggy, Runnable setupFog) {
                if (!on() || isFoggy || hidden(camera)) return false;
                wanted = true;
                return true;
            }

            @Override
            public boolean renderClouds(ClientLevel level, int ticks, float partialTick, com.mojang.blaze3d.vertex.PoseStack poseStack,
                                        double camX, double camY, double camZ, Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
                return on();
            }

            /** The land takes a little of the sky's colour: the more a place is lit by the sky and the less by a lamp. */
            @Override
            public void adjustLightmapColors(ClientLevel level, float partialTicks, float skyDarken, float blockLightRedFlicker,
                                             float skyLight, int pixelX, int pixelY, Vector3f colors) {
                if (!on()) return;
                float w = TINT * pixelY / 15f * (1 - 0.7f * pixelX / 15f);
                colors.mul(1 + (tint[0] - 1) * w, 1 + (tint[1] - 1) * w, 1 + (tint[2] - 1) * w);
            }
        });
    }

    /**
     * /sky says what this sunrise or sunset rolled; /sky next, /sky back and /sky roll (a number) show another's
     * (on this client only, until it's closed); /sky reset goes back to the day's own.
     */
    static void commands(RegisterClientCommandsEvent e) {
        e.getDispatcher().register(Commands.literal("sky")
                .executes(c -> say(c.getSource(), 0, false))
                .then(Commands.literal("next").executes(c -> say(c.getSource(), skip + 1, true)))
                .then(Commands.literal("back").executes(c -> say(c.getSource(), skip - 1, true)))
                .then(Commands.literal("reset").executes(c -> say(c.getSource(), 0, true)))
                .then(Commands.literal("roll").then(Commands.argument("number", IntegerArgumentType.integer())
                        .executes(c -> say(c.getSource(), IntegerArgumentType.getInteger(c, "number"), true)))));
    }

    private static int say(CommandSourceStack source, long to, boolean set) {
        if (set) skip = to;
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) return 0;
        // The one that's showing: the nearer of the sunrise or sunset before and the one after.
        long nth = Math.round(level.getDayTime() / 12000.0) + skip;
        String which = Math.floorMod(nth - skip, 2) == 0 ? "sunrise" : "sunset";
        source.sendSuccess(() -> Component.literal("Sky " + skip + " (" + which + "): " + SkyLook.describe(SkyLook.roll(nth))), false);
        return 1;
    }

    private static boolean on() {
        return shader != null && mapShader != null && VisualsConfig.SKY.get() && !Plumes.shaderpack();
    }

    /** What vanilla draws no sky through. */
    private static boolean hidden(Camera camera) {
        FogType fluid = camera.getFluidInCamera();
        return fluid == FogType.POWDER_SNOW || fluid == FogType.LAVA
                || camera.getEntity() instanceof LivingEntity l && (l.hasEffect(MobEffects.BLINDNESS) || l.hasEffect(MobEffects.DARKNESS));
    }

    /** The sky as it is this moment. */
    private record Now(SkyLook.Colours colours, Vector3f sun, float sunEl, float amount, float high, float rain) {
    }

    private static Now now(ClientLevel level, float partial) {
        // Sunrise is at 0 and sunset at 12 000: each has its own dice. Haze, cloud and streaks ease from one's to
        // the next's through the day or night between; the colours change over at noon and midnight, when
        // they don't show.
        double halves = (level.getDayTime() + partial) / 12000.0;
        long nth = (long) Math.floor(halves) + skip;
        float f = (float) (halves - nth), ease = Mth.clamp((f - 0.25f) / 0.5f, 0, 1);
        ease = ease * ease * (3 - 2 * ease);
        SkyLook.Roll a = SkyLook.roll(nth), b = SkyLook.roll(nth + 1);
        float rain = level.getRainLevel(partial);
        // The sun goes round from east (+x) over the top to west.
        float angle = level.getSunAngle(partial);
        Vector3f sun = new Vector3f(-Mth.sin(angle), Mth.cos(angle), 0);
        float sunEl = (float) Math.toDegrees(Math.asin(Mth.clamp(sun.y, -1, 1)));
        SkyLook.Colours colours = SkyLook.colours(sunEl, Mth.lerp(ease, a.haze(), b.haze()), f < 0.5f ? a : b, rain);
        return new Now(colours, sun, sunEl, Mth.lerp(rain, Mth.lerp(ease, a.amount(), b.amount()), RAIN_CLOUD),
                Mth.lerp(ease, a.high(), b.high()), rain);
    }

    /**
     * Twice a frame. After the cutout blocks, the sky itself, where nothing's been drawn. After the translucent
     * ones, the sky again over the land by how far into the fog each pixel is: the fog's one colour for the whole
     * screen, and the sky's horizon isn't (pale toward the sun, dark away), so far land faded to the fog's colour
     * stood out flat against the sky behind it.
     */
    static void render(RenderLevelStageEvent e) {
        boolean over = e.getStage() == RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS;
        if (over ? !overWanted : e.getStage() != RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS || !wanted) return;
        if (over) overWanted = false;
        else {
            wanted = false;
            overWanted = true;
        }
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || shader == null || mapShader == null) return;
        float partial = e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Now now = now(level, partial);
        var eye = e.getCamera().getPosition();
        float drift = (float) ((level.getGameTime() + partial) * DRIFT / SCALE % 1048576.0);
        chart(Mth.floor((eye.x / SCALE + drift) / CELL), Mth.floor(eye.z / SCALE / CELL));

        float fogStart = RenderSystem.getShaderFogStart(), fogEnd = RenderSystem.getShaderFogEnd();
        if (over) {
            RenderSystem.disableDepthTest();
            RenderSystem.enableBlend();
            RenderSystem.blendFuncSeparate(GlStateManager.SourceFactor.SRC_ALPHA, GlStateManager.DestFactor.ONE_MINUS_SRC_ALPHA,
                    GlStateManager.SourceFactor.ZERO, GlStateManager.DestFactor.ONE);
        } else {
            RenderSystem.enableDepthTest();
            RenderSystem.depthFunc(GL11.GL_LEQUAL);
            RenderSystem.disableBlend();
        }
        RenderSystem.depthMask(false);
        RenderSystem.disableCull();
        BufferBuilder q = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        q.addVertex(-1, -1, 0);
        q.addVertex(1, -1, 0);
        q.addVertex(1, 1, 0);
        q.addVertex(-1, 1, 0);
        shader.setDefaultUniforms(VertexFormat.Mode.QUADS, e.getModelViewMatrix(), e.getProjectionMatrix(), Minecraft.getInstance().getWindow());
        var main = Minecraft.getInstance().getMainRenderTarget();
        shader.setSampler("MapSampler", map.getColorTextureId());
        shader.setSampler("DepthSampler", main.getDepthTextureId());
        shader.apply();
        // The binding's forced: the cache can believe one that isn't real (see Plumes.draw).
        int unit = GlStateManager._getActiveTexture();
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._activeTexture(GL13.GL_TEXTURE0);
        GlStateManager._bindTexture(0);
        GlStateManager._bindTexture(map.getColorTextureId());
        GlStateManager._activeTexture(GL13.GL_TEXTURE2);
        GlStateManager._activeTexture(GL13.GL_TEXTURE1);
        GlStateManager._bindTexture(0);
        GlStateManager._bindTexture(main.getDepthTextureId());
        set("uOver", over ? 1 : 0);
        set("uScreen", main.width, main.height);
        set("uFog", fogStart, fogEnd);
        // The shader's own numbers go straight to it: its ramps are lists, which a core shader's json can't name.
        set("uEye", (float) eye.x / SCALE, (float) eye.y / SCALE, (float) eye.z / SCALE);
        set("uSun", now.sun.x, now.sun.y, now.sun.z);
        set("uSunEl", (float) Math.toRadians(now.sunEl));
        int seed = place("uSeed"), steps = place("uSteps");
        if (seed >= 0) GL20.glUniform1i(seed, SEED);
        if (steps >= 0) GL20.glUniform1i(steps, VisualsConfig.SKY_REACH.get());
        set("uAmount", now.amount);
        set("uSize", SIZE);
        set("uPuff", PUFF);
        set("uBase", BASE);
        set("uCell", CELL);
        set("uDrift", drift);
        set("uDither", 1);
        set("uHigh", now.high * (1 - now.rain));
        set("uLumps", LUMPS);
        set("uSoft", SOFT);
        set("uBlend", BLEND);
        set("uBands", BANDS);
        set("uStreak", STREAK);
        set("uSkyDither", SKY_DITHER);
        set("uSkyDot", SKY_DOT);
        set("uPixel", VisualsConfig.SKY_PIXEL.get());
        set("uStars", Mth.clamp((-6 - now.sunEl) / 6f, 0, 1) * (1 - now.rain));
        set("uSunShow", now.rain < 0.5f ? 1 : 0);
        float angle = level.getSunAngle(partial);
        set("uTurn", Mth.cos(angle), Mth.sin(angle));
        ramp("SKY", now.colours.sky());
        ramp("CLOUD", now.colours.cloud());
        ramp("FAR", now.colours.far());
        ramp("HIGHC", now.colours.high());
        ramp("uSunCol", now.colours.sun());
        set("uMoonCol", 0.86f * (1 - 0.5f * now.rain), 0.89f * (1 - 0.5f * now.rain), 0.94f * (1 - 0.5f * now.rain));
        set("uStarCol", 0.80f, 0.84f, 0.95f);
        BufferUploader.draw(q.buildOrThrow());
        GlStateManager._activeTexture(unit);
        shader.clear();
        RenderSystem.depthMask(true);
        RenderSystem.enableCull();
        RenderSystem.enableDepthTest();
        RenderSystem.defaultBlendFunc();
        if (over) RenderSystem.disableBlend();
    }

    /** Draws the map of where cloud is, if there's none yet or the eye (this cell, drift counted) has gone far from its middle. */
    private static void chart(int cellX, int cellZ) {
        if (map != null && !mapStale && Math.abs(cellX - mapX) < MAP_FAR && Math.abs(cellZ - mapZ) < MAP_FAR) return;
        if (map == null) {
            map = new TextureTarget(MAP, MAP, false, Minecraft.ON_OSX);
            map.setFilterMode(GL11.GL_NEAREST);
        }
        mapStale = false;
        mapX = cellX;
        mapZ = cellZ;
        map.bindWrite(true);
        RenderSystem.disableDepthTest();
        RenderSystem.depthMask(false);
        RenderSystem.disableBlend();
        RenderSystem.disableCull();
        RenderSystem.colorMask(true, true, true, true);
        BufferBuilder q = Tesselator.getInstance().begin(VertexFormat.Mode.QUADS, DefaultVertexFormat.POSITION);
        q.addVertex(-1, -1, 0);
        q.addVertex(1, -1, 0);
        q.addVertex(1, 1, 0);
        q.addVertex(-1, 1, 0);
        mapShader.apply();
        int id = mapShader.getId();
        GL20.glUniform1i(GlStateManager._glGetUniformLocation(id, "uSeed"), SEED);
        GL20.glUniform2i(GlStateManager._glGetUniformLocation(id, "uCentre"), cellX, cellZ);
        GL20.glUniform1f(GlStateManager._glGetUniformLocation(id, "uSize"), SIZE);
        GL20.glUniform1f(GlStateManager._glGetUniformLocation(id, "uCell"), CELL);
        BufferUploader.draw(q.buildOrThrow());
        mapShader.clear();
        Minecraft.getInstance().getMainRenderTarget().bindWrite(true);
    }

    /** Far land fades into the sky's own colour at the horizon, the way the eye's turned. */
    static void fog(ViewportEvent.ComputeFogColor e) {
        ClientLevel level = Minecraft.getInstance().level;
        Camera camera = e.getCamera();
        if (level == null || !on() || !level.dimensionType().effectsLocation().equals(BuiltinDimensionTypes.OVERWORLD_EFFECTS)) return;
        Now now = now(level, (float) e.getPartialTick());
        tint = SkyLook.light(now.colours);
        if (camera.getFluidInCamera() != FogType.NONE || hidden(camera)) return;
        Vector3f look = camera.getLookVector();
        float flat = (float) Math.sqrt(look.x * look.x + look.z * look.z);
        float toward = flat < 1e-4f ? 0 : (look.x * now.sun.x + look.z * now.sun.z) / flat * (float) Math.cos(Math.toRadians(now.sunEl));
        float[] c = SkyLook.horizon(now.colours, toward, now.sunEl);
        e.setRed(c[0]);
        e.setGreen(c[1]);
        e.setBlue(c[2]);
    }

    private static int place(String name) {
        return PLACES.computeIfAbsent(name, n -> GlStateManager._glGetUniformLocation(shader.getId(), n));
    }

    private static void set(String name, float... v) {
        int at = place(name);
        if (at < 0) return;
        switch (v.length) {
            case 1 -> GL20.glUniform1f(at, v[0]);
            case 2 -> GL20.glUniform2f(at, v[0], v[1]);
            default -> GL20.glUniform3f(at, v[0], v[1], v[2]);
        }
    }

    private static void ramp(String name, float[] colours) {
        int at = place(name);
        if (at >= 0) GL20.glUniform3fv(at, colours);
    }
}
