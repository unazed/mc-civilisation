package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.concord.ConcordRegistry;
import dev.concord.block.Wrenchable;
import dev.concord.item.WrenchGrid;
import dev.concord.sim.Grid3;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The wrench's grid, while it's held and pointed at a block it works on: the face looked at cut in
 * nine (item/WrenchGrid), the cell pointed at lit, an X on the cells of the side the block faces
 * (all four corners when that's the side behind), and a green square on each cell whose side is
 * open. It lies on the surface that was hit, so on a thin block (a pipe) it sits on the pipe and the
 * cells stay under the crosshair. Drawn with the level, so the world hides it like the block's outline.
 */
public final class WrenchView {
    private WrenchView() {
    }

    /** How far off the surface the squares sit, and the lines over them (blocks). */
    private static final float LIFT = 0.003f, DOT_LIFT = 0.006f, LINE_LIFT = 0.009f;
    /** Half the side of an open side's square, and how far in from its cell an X stops. */
    private static final float DOT = 0.055f, INSET = 0.05f;

    private static boolean holding(Minecraft mc) {
        return mc.player != null && (mc.player.getMainHandItem().is(ConcordRegistry.WRENCH.get())
                || mc.player.getOffhandItem().is(ConcordRegistry.WRENCH.get()));
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (mc.level == null || !holding(mc) || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return;
        BlockPos pos = hit.getBlockPos();
        BlockState state = mc.level.getBlockState(pos);
        Wrenchable block = state.getBlock() instanceof Wrenchable w ? w : null;
        if (block == null && !dev.concord.block.Turning.turnable(state)) return;
        Direction dir = hit.getDirection();
        int face = dir.get3DDataValue();
        Vec3 at = hit.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        int under = WrenchGrid.cell(dir, at);
        // The plane that was hit, which on a block smaller than its space isn't the space's own face.
        float out = dir.getAxisDirection().getStep();
        float plane = (float) dir.getAxis().choose(at.x, at.y, at.z);
        Direction marked = block != null && block.marked(state) != null ? block.marked(state) : dev.concord.block.Turning.marked(state);

        pose.pushPose();
        pose.translate(pos.getX(), pos.getY(), pos.getZ());

        VertexConsumer fill = buffers.getBuffer(ConcordRenderTypes.FILL);
        float depth = plane + out * LIFT;
        for (int cell = 0; cell < 9; cell++) {
            float c0 = (float) Grid3.edge(cell % 3), c1 = (float) Grid3.edge(cell % 3 + 1);
            float r0 = (float) Grid3.edge(cell / 3), r1 = (float) Grid3.edge(cell / 3 + 1);
            if (cell == under) quad(pose, fill, face, c0, r0, c1, r1, depth, 1f, 1f, 1f, 0.25f);
            if (block != null && Boolean.TRUE.equals(block.open(state, WrenchGrid.side(dir, cell)))) {
                float c = (c0 + c1) / 2, r = (r0 + r1) / 2;
                // Over the lit cell, not in its plane: two fills at one depth fight.
                quad(pose, fill, face, c - DOT, r - DOT, c + DOT, r + DOT, plane + out * DOT_LIFT, 0.3f, 0.9f, 0.35f, 0.9f);
            }
        }
        buffers.endBatch(ConcordRenderTypes.FILL);

        VertexConsumer thin = buffers.getBuffer(ConcordRenderTypes.THIN);
        depth = plane + out * LINE_LIFT;
        for (int i = 0; i <= 3; i++) {
            float e = (float) Grid3.edge(i);
            line(pose, thin, face, e, 0, e, 1, depth, 1f, 1f, 1f, 0.8f);
            line(pose, thin, face, 0, e, 1, e, depth, 1f, 1f, 1f, 0.8f);
        }
        buffers.endBatch(ConcordRenderTypes.THIN);

        if (marked != null) {
            VertexConsumer thick = buffers.getBuffer(ConcordRenderTypes.THICK);
            for (int cell : WrenchGrid.cells(dir, marked)) {
                float c0 = (float) Grid3.edge(cell % 3) + INSET, c1 = (float) Grid3.edge(cell % 3 + 1) - INSET;
                float r0 = (float) Grid3.edge(cell / 3) + INSET, r1 = (float) Grid3.edge(cell / 3 + 1) - INSET;
                line(pose, thick, face, c0, r0, c1, r1, depth, 1f, 0.85f, 0.2f, 1f);
                line(pose, thick, face, c0, r1, c1, r0, depth, 1f, 0.85f, 0.2f, 1f);
            }
            buffers.endBatch(ConcordRenderTypes.THICK);
        }
        pose.popPose();
    }

    /** A line on the face's plane, from one (column, row) to another. */
    private static void line(PoseStack pose, VertexConsumer v, int face, float c0, float r0, float c1, float r1, float depth,
                             float r, float g, float b, float a) {
        double[] p = Grid3.point(face, c0, r0, depth), q = Grid3.point(face, c1, r1, depth);
        WorldOverlay.line(pose, v, (float) p[0], (float) p[1], (float) p[2], (float) q[0], (float) q[1], (float) q[2], r, g, b, a);
    }

    /** A filled rectangle on the face's plane. */
    private static void quad(PoseStack pose, VertexConsumer v, int face, float c0, float r0, float c1, float r1, float depth,
                             float r, float g, float b, float a) {
        float[][] corners = {{c0, r0}, {c1, r0}, {c1, r1}, {c0, r1}};
        for (float[] corner : corners) {
            double[] p = Grid3.point(face, corner[0], corner[1], depth);
            v.addVertex(pose.last(), (float) p[0], (float) p[1], (float) p[2]).setColor(r, g, b, a);
        }
    }
}
