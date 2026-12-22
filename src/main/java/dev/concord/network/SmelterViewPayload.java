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
 * Server to client: open (or refresh) a shaft furnace's screen. state is the last part of a lang key
 * (Smelters.state); the chart is its last three hours (inside and walls °C, air g/s).
 */
public record SmelterViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, FarmViewPayload.Sharing sharing,
                                 List<HeatReadingPayload.Series> chart, List<StaffView.Member> fuels) implements CustomPacketPayload {

    /** Where the smelt is: its state, how far it's got (0–1), the heat inside and in its walls (°C). */
    public record Smelt(String state, float progress, float insideC, float wallsC) {
        public static final StreamCodec<ByteBuf, Smelt> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Smelt::state,
                ByteBufCodecs.FLOAT, Smelt::progress,
                ByteBufCodecs.FLOAT, Smelt::insideC,
                ByteBufCodecs.FLOAT, Smelt::wallsC,
                Smelt::new);
    }

    /** Its ore (as charged, or as lit) and what its shaft holds, its fuel, the ingots (by item id, those there are any of) and slag to expect, and where it's open. */
    public record Charge(int ore, int holds, int fuel, java.util.Map<String, Integer> ingots, int slag, List<BlockPos> leaks) {
        public static final StreamCodec<ByteBuf, Charge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Charge::ore,
                ByteBufCodecs.VAR_INT, Charge::holds,
                ByteBufCodecs.VAR_INT, Charge::fuel,
                ByteBufCodecs.map(java.util.LinkedHashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.VAR_INT), Charge::ingots,
                ByteBufCodecs.VAR_INT, Charge::slag,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Charge::leaks,
                Charge::new);
    }

    /** Its tuyeres, the blower at them ("none", "hand", "shaft"), whether its flue draws, the air (g/s) and the draught (Pa; NaN: none). */
    public record Air(int tuyeres, String blower, boolean flued, float grams, float draught) {
        public static final StreamCodec<ByteBuf, Air> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Air::tuyeres,
                ByteBufCodecs.STRING_UTF8, Air::blower,
                ByteBufCodecs.BOOL, Air::flued,
                ByteBufCodecs.FLOAT, Air::grams,
                ByteBufCodecs.FLOAT, Air::draught,
                Air::new);
    }

    /** What's set: fuel to an ore, and whether it's kept going. */
    public record Set(float fuel, boolean keepGoing) {
        public static final StreamCodec<ByteBuf, Set> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Set::fuel,
                ByteBufCodecs.BOOL, Set::keepGoing,
                Set::new);
    }

    public record Body(Smelt smelt, Charge charge, Air air, Set set, StaffView.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                Smelt.STREAM_CODEC, Body::smelt,
                Charge.STREAM_CODEC, Body::charge,
                Air.STREAM_CODEC, Body::air,
                Set.STREAM_CODEC, Body::set,
                StaffView.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<SmelterViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "smelter_view"));

    public static final StreamCodec<ByteBuf, SmelterViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SmelterViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, SmelterViewPayload::place,
            Body.STREAM_CODEC, SmelterViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, SmelterViewPayload::sharing,
            HeatReadingPayload.Series.STREAM_CODEC.apply(ByteBufCodecs.list()), SmelterViewPayload::chart,
            StaffView.Member.STREAM_CODEC.apply(ByteBufCodecs.list()), SmelterViewPayload::fuels,
            SmelterViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
