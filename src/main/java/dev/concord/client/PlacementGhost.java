package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import dev.concord.power.Cogs;
import dev.concord.power.KineticBlock;
import dev.concord.power.ShaftBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Holding a shaft or cogwheel: a see-through ghost of it where it would go, on the axis it would
 * take; red where it can't go (it would overlap a large cogwheel).
 */
public final class PlacementGhost {
    private PlacementGhost() {
    }

    static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, Minecraft mc) {
        if (mc.player == null || mc.level == null || !(mc.hitResult instanceof BlockHitResult hit)
                || hit.getType() != HitResult.Type.BLOCK) return;
        InteractionHand hand = InteractionHand.MAIN_HAND;
        ItemStack stack = mc.player.getMainHandItem();
        if (!(stack.getItem() instanceof BlockItem bi) || !(bi.getBlock() instanceof ShaftBlock block)) return;
        BlockPlaceContext ctx = new BlockPlaceContext(mc.player, hand, stack, hit);
        if (!ctx.canPlace()) return;
        BlockPos pos = ctx.getClickedPos();
        var state = block.defaultBlockState().setValue(ShaftBlock.AXIS, Cogs.axisFor(ctx));
        boolean bad = Cogs.blocked(mc.level, pos, block, state);
        ModelResourceLocation at = switch (block.gear()) {
            case SMALL -> KineticRenderer.COGWHEEL;
            case LARGE -> KineticRenderer.LARGE_COGWHEEL;
            default -> KineticRenderer.SHAFT;
        };
        Direction.Axis axis = block.axis(state);
        pose.pushPose();
        pose.translate(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
        if (axis == Direction.Axis.X) pose.mulPose(Axis.ZP.rotation((float) (-Math.PI / 2)));
        else if (axis == Direction.Axis.Z) pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2)));
        pose.translate(-0.5, -0.5, -0.5);
        // The model renderer only tints quads marked for it, so the red goes on as the vertices pass.
        VertexConsumer v = new Faded(buffers.getBuffer(RenderType.translucent()), 0.45f, bad ? 0.25f : 1f);
        mc.getBlockRenderer().getModelRenderer().renderModel(pose.last(), v, state,
                mc.getModelManager().getModel(at), 1f, 1f, 1f,
                LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, ModelData.EMPTY, RenderType.translucent());
        pose.popPose();
        buffers.endBatch(RenderType.translucent());
    }

    /** Passes vertices on with their alpha scaled, and green and blue by gb (below 1: red). */
    private record Faded(VertexConsumer to, float alpha, float gb) implements VertexConsumer {
        @Override
        public VertexConsumer addVertex(float x, float y, float z) {
            to.addVertex(x, y, z);
            return this;
        }

        @Override
        public VertexConsumer setColor(int r, int g, int b, int a) {
            to.setColor(r, Math.round(g * gb), Math.round(b * gb), Math.round(a * alpha));
            return this;
        }

        @Override
        public VertexConsumer setUv(float u, float v) {
            to.setUv(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv1(int u, int v) {
            to.setUv1(u, v);
            return this;
        }

        @Override
        public VertexConsumer setUv2(int u, int v) {
            to.setUv2(u, v);
            return this;
        }

        @Override
        public VertexConsumer setNormal(float x, float y, float z) {
            to.setNormal(x, y, z);
            return this;
        }
    }
}
