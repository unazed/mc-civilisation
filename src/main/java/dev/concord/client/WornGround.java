package dev.concord.client;

import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;

import java.util.HashMap;
import java.util.Map;

/**
 * The Roads More Travelled's worn grass, let through to connected textures. It puts its models in a
 * wrapper of its own (for its mipmapFix, off unless it's asked for), which Continuity can't see into:
 * the grass came out in the pack's plain picture, not the tiles the grass beside it has. The models
 * are noted before it does and put back after. Concord's models (tools/textures/worn.py) don't use
 * the pictures that fix is for.
 */
final class WornGround {
    private WornGround() {
    }

    private static final Map<ModelResourceLocation, BakedModel> BEFORE = new HashMap<>();

    static void register(IEventBus modBus) {
        modBus.addListener(EventPriority.HIGHEST, ModelEvent.ModifyBakingResult.class, e -> {
            BEFORE.clear();
            e.getModels().forEach((at, model) -> {
                if (at.id().getNamespace().equals("trmt") && at.id().getPath().equals("eroded_grass_block")) BEFORE.put(at, model);
            });
        });
        modBus.addListener(EventPriority.LOWEST, ModelEvent.ModifyBakingResult.class, e -> {
            e.getModels().putAll(BEFORE);
            BEFORE.clear();
        });
    }
}
