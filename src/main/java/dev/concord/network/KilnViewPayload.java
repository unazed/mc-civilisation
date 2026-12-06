package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/**
 * Server to client: open (or refresh) a charcoal kiln's screen. state and smoke are the last parts
 * of lang keys (Kilns.state, Kilns.smoke); the chart is its last three hours (inside °C, vents %).
 */
public record KilnViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, FarmViewPayload.Sharing sharing,
                              List<HeatReadingPayload.Series> chart) implements CustomPacketPayload {

    /** Where the burn is: its state, its smoke, how far it's got (0–1), the heat inside (°C) and the heat its burner holds (°C). */
    public record Burn(String state, String smoke, float progress, float insideC, int burnAtC) {
        public static final StreamCodec<ByteBuf, Burn> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Burn::state,
                ByteBufCodecs.STRING_UTF8, Burn::smoke,
                ByteBufCodecs.FLOAT, Burn::progress,
                ByteBufCodecs.FLOAT, Burn::insideC,
                ByteBufCodecs.VAR_INT, Burn::burnAtC,
                Burn::new);
    }

    /** Logs in the charge (as stacked, or as lit), the share of their water left, the charcoal to expect, and where it's open. */
    public record Charge(int logs, float water, int expect, List<BlockPos> leaks) {
        public static final StreamCodec<ByteBuf, Charge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Charge::logs,
                ByteBufCodecs.FLOAT, Charge::water,
                ByteBufCodecs.VAR_INT, Charge::expect,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Charge::leaks,
                Charge::new);
    }

    /** Its vents (how many, open 0–1), whether a flue joins it, the air it gets (g/s) and the draught (Pa; NaN: no flue). */
    public record Air(int vents, float open, boolean flued, float grams, float draught) {
        public static final StreamCodec<ByteBuf, Air> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Air::vents,
                ByteBufCodecs.FLOAT, Air::open,
                ByteBufCodecs.BOOL, Air::flued,
                ByteBufCodecs.FLOAT, Air::grams,
                ByteBufCodecs.FLOAT, Air::draught,
                Air::new);
    }

    public record Body(Burn burn, Charge charge, Air air, StaffView.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                Burn.STREAM_CODEC, Body::burn,
                Charge.STREAM_CODEC, Body::charge,
                Air.STREAM_CODEC, Body::air,
                StaffView.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<KilnViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "kiln_view"));

    public static final StreamCodec<ByteBuf, KilnViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, KilnViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, KilnViewPayload::place,
            Body.STREAM_CODEC, KilnViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, KilnViewPayload::sharing,
            HeatReadingPayload.Series.STREAM_CODEC.apply(ByteBufCodecs.list()), KilnViewPayload::chart,
            KilnViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
