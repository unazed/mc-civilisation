package dev.concord.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.renderer.RenderStateShard;
import net.minecraft.client.renderer.RenderType;

import java.util.OptionalDouble;

/**
 * Line render types with fixed widths, plus ones that show through blocks. Those are drawn after
 * the level (WorldOverlay), straight onto the screen: the level's own lines go to the item entity
 * layer, which Fabulous graphics sorts behind anything nearer that isn't terrain.
 */
public final class ConcordRenderTypes {
    private ConcordRenderTypes() {
    }

    /**
     * Turns the depth test off for the draw. The vanilla "no depth test" shard only skips turning it
     * on, which does nothing in the world pass where it's already on, so lines were still hidden.
     * It rides in the layering slot because that's the shard type that takes custom setup code.
     */
    // Declared before the render types below, which use it while the class initialises.
    private static final RenderStateShard.LayeringStateShard NO_DEPTH = new RenderStateShard.LayeringStateShard(
            "concord_no_depth", RenderSystem::disableDepthTest, RenderSystem::enableDepthTest);

    /** The structural room: a thin guide. */
    public static final RenderType THIN = lines("concord_lines_thin", 1.5, true);
    /** The working space and the box being targeted. */
    public static final RenderType THICK = lines("concord_lines_thick", 4.0, true);
    /** A faint copy of the working space, drawn through walls. */
    public static final RenderType XRAY = lines("concord_lines_xray", 1.5, false);
    /** Thick lines drawn on top of everything: highlights that must never be hidden by blocks. */
    public static final RenderType XRAY_THICK = lines("concord_lines_xray_thick", 4.0, false);
    /** The stress view's links: wide, through the parts they join. */
    public static final RenderType XRAY_WIDE = lines("concord_lines_xray_wide", 7.0, false);

    /**
     * Flat colour the world can hide (the wrench's grid). It goes where the level's lines go and
     * writes depth as they do, so it sorts with them and sits on a block drawn by its block entity.
     */
    public static final RenderType FILL = RenderType.create("concord_fill", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 256, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setLayeringState(RenderStateShard.VIEW_OFFSET_Z_LAYERING)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setOutputState(RenderStateShard.ITEM_ENTITY_TARGET)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    /** A claim border's glow: flat colour the world hides, that hides nothing itself (rain and clouds are drawn after it). */
    public static final RenderType GLOW = RenderType.create("concord_glow", DefaultVertexFormat.POSITION_COLOR,
            VertexFormat.Mode.QUADS, 1536, RenderType.CompositeState.builder()
                    .setShaderState(RenderStateShard.POSITION_COLOR_SHADER)
                    .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                    .setWriteMaskState(RenderStateShard.COLOR_WRITE)
                    .setCullState(RenderStateShard.NO_CULL)
                    .createCompositeState(false));

    private static RenderType lines(String name, double width, boolean depthTest) {
        return RenderType.create(name, DefaultVertexFormat.POSITION_COLOR_NORMAL, VertexFormat.Mode.LINES, 1536,
                RenderType.CompositeState.builder()
                        .setShaderState(RenderStateShard.RENDERTYPE_LINES_SHADER)
                        .setLineState(new RenderStateShard.LineStateShard(OptionalDouble.of(width)))
                        .setLayeringState(depthTest ? RenderStateShard.VIEW_OFFSET_Z_LAYERING : NO_DEPTH)
                        .setTransparencyState(RenderStateShard.TRANSLUCENT_TRANSPARENCY)
                        .setOutputState(depthTest ? RenderStateShard.ITEM_ENTITY_TARGET : RenderStateShard.MAIN_TARGET)
                        .setWriteMaskState(depthTest ? RenderStateShard.COLOR_DEPTH_WRITE : RenderStateShard.COLOR_WRITE)
                        .setDepthTestState(depthTest ? RenderStateShard.LEQUAL_DEPTH_TEST : RenderStateShard.NO_DEPTH_TEST)
                        .setCullState(RenderStateShard.NO_CULL)
                        .createCompositeState(false));
    }
}
