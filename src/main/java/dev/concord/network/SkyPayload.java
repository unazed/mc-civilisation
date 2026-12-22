package dev.concord.network;

import dev.concord.Concord;
import dev.concord.heat.Flues;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ServerLevelData;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * Server to a player whose client has the visuals addon, every few seconds: how long until rain starts
 * (ticks; -1 while it rains). A client's only told of rain once it's falling: with this the addon's sky
 * can cloud over beforehand.
 */
public record SkyPayload(int untilRain) implements CustomPacketPayload {
    public static final Type<SkyPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "sky"));
    public static final StreamCodec<ByteBuf, SkyPayload> STREAM_CODEC = StreamCodec.composite(ByteBufCodecs.VAR_INT, SkyPayload::untilRain, SkyPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    /** The overworld's weather to come, to each player there whose client asked (TickSchedule's forecast step). */
    public static void send(ServerLevel level) {
        if (level.dimension() != Level.OVERWORLD) return;
        ServerLevelData weather = level.getServer().getWorldData().overworldData();
        // Clear weather that's been set runs out first, and rain follows the tick after.
        int until = weather.isRaining() ? -1 : weather.getClearWeatherTime() + weather.getRainTime();
        for (ServerPlayer p : level.players()) if (Flues.wantsVisuals(p)) PacketDistributor.sendToPlayer(p, new SkyPayload(until));
    }
}
