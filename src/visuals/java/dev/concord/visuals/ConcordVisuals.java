package dev.concord.visuals;

import dev.concord.network.VisualsHelloPayload;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Concord Visuals: an optional client-only addon that draws what Concord's simulations work out.
 * Joining a world it tells the server it's here, and only then does the server send it what it
 * draws (Concord's own client asks for nothing). First: smoke from chimneys ({@link Plumes}).
 */
@Mod(value = ConcordVisuals.MODID, dist = Dist.CLIENT)
public final class ConcordVisuals {
    public static final String MODID = "concord_visuals";

    public ConcordVisuals(IEventBus modBus, ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT, VisualsConfig.SPEC);
        modBus.addListener(Plumes::registerShaders);
        modBus.addListener(Sky::registerShaders);
        modBus.addListener(Sky::registerEffects);
        NeoForge.EVENT_BUS.addListener(Sky::render);
        NeoForge.EVENT_BUS.addListener(Sky::fog);
        NeoForge.EVENT_BUS.addListener(Sky::commands);
        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn.class,
                e -> PacketDistributor.sendToServer(new VisualsHelloPayload()));
        NeoForge.EVENT_BUS.addListener(Plumes::render);
        NeoForge.EVENT_BUS.addListener(Plumes::tick);
    }
}
