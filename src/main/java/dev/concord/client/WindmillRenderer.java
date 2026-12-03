package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.concord.Concord;
import dev.concord.power.WindmillBlock;
import dev.concord.power.WindmillBlockEntity;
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
 * A windmill's sails: four stocks from the hub with a sail at every arm block, turning together.
 * Drawn in the hub's frame (Y along the axle, like the water wheel), each arm along +X before its turn.
 */
public class WindmillRenderer implements BlockEntityRenderer<WindmillBlockEntity> {
    public static final ModelResourceLocation SAIL = ModelResourceLocation.standalone(
            ResourceLocation.fromNamespaceAndPath(Concord.MODID, "block/windmill_sail"));

    public WindmillRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(WindmillBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!state.hasProperty(WindmillBlock.FACING) || !be.assembled()) return;
        Direction.Axis axis = state.getValue(WindmillBlock.FACING).getAxis();
        var mc = Minecraft.getInstance();
        var renderer = mc.getBlockRenderer().getModelRenderer();
        var buffer = buffers.getBuffer(RenderType.cutout());
        BakedModel sail = mc.getModelManager().getModel(SAIL), stock = mc.getModelManager().getModel(WheelRenderer.SPOKE);
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        if (be.fantail()) {
            // The cap turned to its yaw: the axle along the front, the sails' turn read off the upright shaft's.
            pose.mulPose(Axis.YP.rotation((float) (Math.PI - be.yaw())));
            pose.translate(0, 0, 1); // out on the windshaft, a block in front of the cap
            pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2)));
            pose.mulPose(Axis.YP.rotation((float) -be.angle(partialTick)));
        } else {
            if (axis == Direction.Axis.X) pose.mulPose(Axis.ZP.rotation((float) (-Math.PI / 2)));
            else if (axis == Direction.Axis.Z) pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2)));
            pose.mulPose(Axis.YP.rotation((float) be.angle(partialTick)));
        }
        int l = be.length();
        for (int arm = 0; arm < 4; arm++) {
            pose.pushPose();
            pose.mulPose(Axis.YP.rotation((float) (arm * Math.PI / 2)));
            pose.pushPose();
            pose.scale(l + 0.5f, 1, 1);
            draw(renderer, pose, buffer, state, stock, light, overlay);
            pose.popPose();
            for (int k = 1; k <= l; k++) {
                pose.pushPose();
                pose.translate(k, 0, 0);
                draw(renderer, pose, buffer, state, sail, light, overlay);
                pose.popPose();
            }
            pose.popPose();
        }
        pose.popPose();
    }

    private static void draw(net.minecraft.client.renderer.block.ModelBlockRenderer renderer, PoseStack pose,
                             com.mojang.blaze3d.vertex.VertexConsumer buffer, BlockState state, BakedModel model, int light, int overlay) {
        pose.pushPose();
        pose.translate(-0.5, -0.5, -0.5);
        renderer.renderModel(pose.last(), buffer, state, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, RenderType.cutout());
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(WindmillBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(be.length() + 2);
    }

    @Override
    public boolean shouldRenderOffScreen(WindmillBlockEntity be) {
        return true;
    }
}
