package dev.concord.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.concord.Concord;
import dev.concord.power.KineticBlock;
import dev.concord.power.KineticBlockEntity;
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
 * Draws a shaft or cogwheel turning: its rotor model (drawn along Y) turned onto its axis, then
 * round it by the part's angle. Neighbouring small cogwheels are offset half a tooth so they mesh.
 */
public class KineticRenderer implements BlockEntityRenderer<KineticBlockEntity> {
    public static final ModelResourceLocation SHAFT = rotor("shaft_rotor"), COGWHEEL = rotor("cogwheel_rotor"),
            LARGE_COGWHEEL = rotor("large_cogwheel_rotor"), ROPE_PULLEY = rotor("rope_pulley_rotor"),
            JOINERY_SHAFT = rotor("joinery_shaft_rotor"), JOINERY_COGWHEEL = rotor("joinery_cogwheel_rotor"),
            JOINERY_LARGE_COGWHEEL = rotor("joinery_large_cogwheel_rotor"), JOINERY_ROPE_PULLEY = rotor("joinery_rope_pulley_rotor"),
            FLYWHEEL = rotor("flywheel_rotor"), LARGE_ROPE_PULLEY = rotor("large_rope_pulley_rotor"),
            JOINERY_LARGE_ROPE_PULLEY = rotor("joinery_large_rope_pulley_rotor");

    private static ModelResourceLocation rotor(String name) {
        return ModelResourceLocation.standalone(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "block/" + name));
    }

    public KineticRenderer(BlockEntityRendererProvider.Context context) {
    }

    @Override
    public void render(KineticBlockEntity be, float partialTick, PoseStack pose, MultiBufferSource buffers, int light, int overlay) {
        BlockState state = be.getBlockState();
        if (!(state.getBlock() instanceof KineticBlock k) || !k.turns()) return;
        Direction.Axis axis = k.axis(state);
        if (axis == null) return;
        boolean j = k.tier() == KineticBlock.Tier.JOINERY;
        ModelResourceLocation at = k instanceof dev.concord.power.FlywheelBlock ? FLYWHEEL
                : k instanceof dev.concord.power.LargePulleyBlock ? (j ? JOINERY_LARGE_ROPE_PULLEY : LARGE_ROPE_PULLEY)
                : k instanceof dev.concord.power.PulleyBlock ? (j ? JOINERY_ROPE_PULLEY : ROPE_PULLEY) : switch (k.gear()) {
            case SMALL -> j ? JOINERY_COGWHEEL : COGWHEEL;
            case LARGE -> j ? JOINERY_LARGE_COGWHEEL : LARGE_COGWHEEL;
            default -> j ? JOINERY_SHAFT : SHAFT;
        };
        BakedModel model = Minecraft.getInstance().getModelManager().getModel(at);
        double angle = be.angle(partialTick);
        var p = be.getBlockPos();
        if (k.gear() == KineticBlock.Gear.SMALL && ((p.getX() + p.getY() + p.getZ()) & 1) == 1) angle += Math.PI / 8;
        pose.pushPose();
        pose.translate(0.5, 0.5, 0.5);
        if (axis == Direction.Axis.X) pose.mulPose(Axis.ZP.rotation((float) (-Math.PI / 2)));
        else if (axis == Direction.Axis.Z) pose.mulPose(Axis.XP.rotation((float) (Math.PI / 2)));
        pose.mulPose(Axis.YP.rotation((float) angle));
        pose.translate(-0.5, -0.5, -0.5);
        Minecraft.getInstance().getBlockRenderer().getModelRenderer().renderModel(pose.last(), buffers.getBuffer(RenderType.cutout()),
                state, model, 1f, 1f, 1f, light, overlay, ModelData.EMPTY, RenderType.cutout());
        pose.popPose();
    }

    @Override
    public AABB getRenderBoundingBox(KineticBlockEntity be) {
        return new AABB(be.getBlockPos()).inflate(1);
    }
}
