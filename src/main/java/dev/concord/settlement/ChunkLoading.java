package dev.concord.settlement;

import dev.concord.Concord;
import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.world.chunk.RegisterTicketControllersEvent;
import net.neoforged.neoforge.common.world.chunk.TicketController;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

/**
 * Keeps settlements' claimed chunks loaded, so they keep eating, working and growing while
 * nobody is nearby. Tickets are owned by the Town Hall's position. Saved tickets are all dropped
 * when a world loads and rebuilt from the settlements, so a settlement that's gone (or a config
 * change) never leaves chunks stuck loaded.
 */
public final class ChunkLoading {
    private static final TicketController CONTROLLER = new TicketController(
            ResourceLocation.fromNamespaceAndPath(Concord.MODID, "claims"),
            (level, tickets) -> tickets.getBlockTickets().keySet().forEach(tickets::removeAllTickets));

    private ChunkLoading() {
    }

    public static void registerModBus(IEventBus modBus) {
        modBus.addListener(RegisterTicketControllersEvent.class, e -> e.register(CONTROLLER));
    }

    public static void registerGameBus(IEventBus bus) {
        bus.addListener(ServerStartedEvent.class, e -> loadAll(e.getServer()));
    }

    private static void loadAll(MinecraftServer server) {
        if (!ConcordConfig.CHUNKLOAD_CLAIMS.get()) return;
        int chunks = 0;
        for (Settlement s : ConcordData.get(server).allSettlements()) {
            chunks += set(server, s, true);
        }
        DebugLog.log(server, "chunks", "Keeping " + chunks + " claimed chunk(s) loaded");
    }

    /** Starts keeping a new settlement's claims loaded. */
    public static void claim(MinecraftServer server, Settlement s) {
        if (ConcordConfig.CHUNKLOAD_CLAIMS.get()) set(server, s, true);
    }

    /** Stops keeping a settlement's claims loaded (it was disbanded). Safe to call even if loading is off. */
    public static void release(MinecraftServer server, Settlement s) {
        set(server, s, false);
    }

    private static int set(MinecraftServer server, Settlement s, boolean add) {
        ServerLevel level = Villagers.levelOf(server, s.dimension());
        if (level == null) return 0;
        boolean ticking = ConcordConfig.CHUNKLOAD_TICKING.get();
        for (long c : s.chunks()) {
            ChunkPos cp = new ChunkPos(c);
            if (add) {
                CONTROLLER.forceChunk(level, s.townHall(), cp.x, cp.z, true, ticking);
            } else {
                // Remove both kinds, in case the ticking setting changed since they were added.
                CONTROLLER.forceChunk(level, s.townHall(), cp.x, cp.z, false, true);
                CONTROLLER.forceChunk(level, s.townHall(), cp.x, cp.z, false, false);
            }
        }
        return s.chunkCount();
    }
}
