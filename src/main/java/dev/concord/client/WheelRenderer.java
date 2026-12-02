package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.concord.Concord;
import dev.concord.power.WheelBlockEntity;
import dev.concord.power.WaterWheelBlock;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * A water wheel: its hub and, once assembled, a paddle at every ring cell with a spoke out to it,
 * all turning together. Drawn in the hub's frame (Y along the axle, like the shaft rotor), each
 * paddle's board lying along its spoke so it meets the water square on.
 */
public class WheelRenderer implements BlockEntityRenderer<WheelBlockEntity> {
    public static final ModelResourceLocation HUB = model("wheel_hub"), PADDLE = model("wheel_paddle"), SPOKE = model("wheel_spoke");

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "block/" + name));
    }

    public WheelRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(WheelBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(WaterWheelBlock.AXIS)) return;
        Direction.Axis axis = state.getValue(WaterWheelBlock.AXIS);
        var mc = Minecraft.getInstance();
        var renderer = mc.getBlockRenderer().getModelRenderer();
        var buffer = buffers.getBuffer(RenderType.cutout());
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        if (axis == Direction.Axis.X) pose.mulPose(Axis.ZP.rotation((float) (-Math.PI / 2)));
        else if (axis == Direction.Axis.Z) pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2)));
        pose.mulPose(Axis.YP.rotation((float) be.angle(partialTick)));
        draw(renderer, pose, buffer, state, mc.getModelManager().getModel(HUB), light, overlay);
        BakedModel paddle = mc.getModelManager().getModel(PADDLE), spoke = mc.getModelManager().getModel(SPOKE);
        for (int[] d : be.paddles()) {
            // The ring cell (a, c) in the plane, as it lies in this frame (see Cogs.offset and the turn onto the axis).
            double mx, mz;
            switch (axis) {
                case X -> {
                    mx = -d[0];
                    mz = d[1];
                }
                case Z -> {
                    mx = d[0];
                    mz = -d[1];
                }
                default -> {
                    mx = d[0];
                    mz = d[1];
                }
            }
            double r = Math.sqrt(mx * mx + mz * mz);
            float phi = (float) Math.atan2(-mz, mx);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation(phi));
            pose.pushPose();
            pose.translate(r, 0, 0);
            draw(renderer, pose, buffer, state, paddle, light, overlay);
            pose.popPose();
            pose.scale((float) r, 1, 1);
            draw(renderer, pose, buffer, state, spoke, light, overlay);
            pose.popPose();
        }
        pose.popPose();
    }

    /** A model built round its block's middle, drawn round the pose's origin. */
    private static void draw(net.minecraft.client.renderer.block.ModelBlockRenderer renderer, PoseStack pose,
                             com.mojang.blaze3d.vertex.VertexConsumer buffer, BlockState state, BakedModel model, int light, int overlay) {
        pose.pushPose();
        pose.translate(-0.5, -0.5, -0.5);
        renderer.renderModel(pose.last(), buffer, state, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, RenderType.cutout());
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(WheelBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(be.radius() + 1);
    }

    @Override
    public boolean shouldRenderOffScreen(WheelBlockEntity be) {
        return true;
    }
}
