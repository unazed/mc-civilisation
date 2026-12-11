package dev.concord.client;

import com.mojang.blaze3d.platform.Lighting;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.concord.structure.Example;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * A structure's example drawn in the round in a box of a screen (JEI's page and the full view): its
 * blocks through the block renderer, turned and scaled as vanilla draws an entity in the inventory
 * (z flipped, half round about z); and the block under the mouse. A block that draws itself in the
 * world (a shaft, a pulley, a hub: `ENTITYBLOCK_ANIMATED`) is drawn as its model, standing still.
 */
public final class StructureView {
    private StructureView() {
    }

    /** How one example's being looked at: kept while the game runs, the same on the page and in the full view. */
    public static final class View {
        public float yaw = 215, pitch = 28, zoom = 1;
        /** The top layer shown (-1: all of it). */
        public int layer = -1;
        /** How far the mouse has been dragged since it was pressed (px): a drag let go over a block is no click on it. */
        public double dragged;

        public void turn(double dragX, double dragY) {
            dragged += Math.abs(dragX) + Math.abs(dragY);
            yaw = (float) ((yaw + dragX * 1.5) % 360);
            pitch = (float) Math.max(-90, Math.min(90, pitch + dragY * 1.5));
        }

        public void zoom(double notches) {
            zoom = (float) Math.max(0.5, Math.min(4, zoom * Math.pow(1.12, notches)));
        }

        /** The layers shown of so many, stepped (by ±1) or all (0). */
        public void step(int layers, int by) {
            int now = layer < 0 ? layers : layer + 1, to = by == 0 ? layers : Math.max(1, Math.min(layers, now + by));
            layer = to >= layers ? -1 : to - 1;
        }

        public String layers(int layers) {
            return (layer < 0 ? layers : layer + 1) + " / " + layers;
        }
    }

    private static final Map<Example, View> VIEWS = new IdentityHashMap<>();

    public static View of(Example e) {
        return VIEWS.computeIfAbsent(e, k -> new View());
    }

    /** From an example's blocks to a box of the screen (y down, towards the eye last). */
    private static Matrix4f matrix(Example e, View v, int x, int y, int w, int h) {
        int[] r = e.reach();
        int top = v.layer < 0 ? r[1] : v.layer + 1;
        float span = (float) Math.sqrt(r[0] * r[0] + r[1] * r[1] + r[2] * r[2]);
        float s = Math.min(w, h) / Math.max(1.5f, span) * 0.95f * v.zoom;
        return new Matrix4f().translate(x + w / 2f, y + h / 2f, 300)
                .scale(s, s, -s)
                .rotate(Axis.ZP.rotationDegrees(180))
                .rotate(Axis.XP.rotationDegrees(-v.pitch))
                .rotate(Axis.YP.rotationDegrees(v.yaw))
                .translate(-r[0] / 2f, -top / 2f, -r[2] / 2f);
    }

    private static boolean shown(View v, BlockPos p, BlockState s) {
        return !s.isAir() && (v.layer < 0 || p.getY() <= v.layer);
    }

    public static void draw(GuiGraphics g, Example e, View v, int x, int y, int w, int h) {
        PoseStack pose = g.pose();
        // Cut to its box, where the page stands on the screen.
        Matrix4f page = pose.last().pose();
        int px = Math.round(page.m30()), py = Math.round(page.m31());
        g.enableScissor(px + x, py + y, px + x + w, py + y + h);
        pose.pushPose();
        pose.mulPose(matrix(e, v, x, y, w, h));
        Lighting.setupFor3DItems();
        var blocks = Minecraft.getInstance().getBlockRenderer();
        for (Map.Entry<BlockPos, BlockState> b : e.blocks().entrySet()) {
            BlockPos p = b.getKey();
            BlockState state = b.getValue();
            if (!shown(v, p, state)) continue;
            pose.pushPose();
            pose.translate(p.getX(), p.getY(), p.getZ());
            if (state.getRenderShape() == RenderShape.ENTITYBLOCK_ANIMATED) {
                blocks.getModelRenderer().renderModel(pose.last(), g.bufferSource().getBuffer(ItemBlockRenderTypes.getRenderType(state, false)),
                        state, blocks.getBlockModel(state), 1f, 1f, 1f, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            } else {
                blocks.renderSingleBlock(state, pose, g.bufferSource(), LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
            }
            pose.popPose();
        }
        g.flush();
        pose.popPose();
        g.disableScissor();
        // Its depth forgotten: zoomed in, its near blocks stand nearer the eye than a tooltip is drawn, and hid it.
        com.mojang.blaze3d.systems.RenderSystem.clear(org.lwjgl.opengl.GL11.GL_DEPTH_BUFFER_BIT, Minecraft.ON_OSX);
    }

    /** The block under the mouse: of those whose middle it's near, the one nearest the eye. */
    public static BlockPos pick(Example e, View v, int x, int y, int w, int h, double mouseX, double mouseY) {
        if (mouseX < x || mouseX >= x + w || mouseY < y || mouseY >= y + h) return null;
        Matrix4f m = matrix(e, v, x, y, w, h);
        float reach = m.getScale(new Vector3f()).x * 0.5f;
        BlockPos best = null;
        float nearest = Float.NEGATIVE_INFINITY;
        Vector3f at = new Vector3f();
        for (Map.Entry<BlockPos, BlockState> b : e.blocks().entrySet()) {
            BlockPos p = b.getKey();
            if (!shown(v, p, b.getValue())) continue;
            m.transformPosition(p.getX() + 0.5f, p.getY() + 0.5f, p.getZ() + 0.5f, at);
            if (Math.abs(at.x - mouseX) > reach || Math.abs(at.y - mouseY) > reach || at.z <= nearest) continue;
            nearest = at.z;
            best = p;
        }
        return best;
    }
}
