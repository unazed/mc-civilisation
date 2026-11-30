package dev.concord.client;

import dev.concord.entity.ConcordVillager;
import net.minecraft.client.model.VillagerModel;
import net.minecraft.client.model.geom.ModelLayers;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.MobRenderer;
import net.minecraft.resources.ResourceLocation;

/** Settlement villagers borrow the vanilla villager model and texture for now. */
public class ConcordVillagerRenderer extends MobRenderer<ConcordVillager, VillagerModel<ConcordVillager>> {
    private static final ResourceLocation TEXTURE =
            ResourceLocation.withDefaultNamespace("textures/entity/villager/villager.png");

    public ConcordVillagerRenderer(EntityRendererProvider.Context context) {
        super(context, new VillagerModel<>(context.bakeLayer(ModelLayers.VILLAGER)), 0.5f);
    }

    @Override
    public ResourceLocation getTextureLocation(ConcordVillager entity) {
        return TEXTURE;
    }
}
