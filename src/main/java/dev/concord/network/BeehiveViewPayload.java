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
 * Server to client: open (or refresh) a beehive coke oven's screen. state is the last part of a lang
 * key (Beehives.state); the chart is its last three hours (inside and walls °C, air g/s).
 */
public record BeehiveViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, FarmViewPayload.Sharing sharing,
                                 List<HeatReadingPayload.Series> chart) implements CustomPacketPayload {

    /** Where the burn is: its state, how far it's got (0–1), the heat inside and in its walls (°C), and whether it's kept going. */
    public record Burn(String state, float progress, float insideC, float wallsC, boolean keepGoing, boolean low) {
        public static final StreamCodec<ByteBuf, Burn> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Burn::state,
                ByteBufCodecs.FLOAT, Burn::progress,
                ByteBufCodecs.FLOAT, Burn::insideC,
                ByteBufCodecs.FLOAT, Burn::wallsC,
                ByteBufCodecs.BOOL, Burn::keepGoing,
                ByteBufCodecs.BOOL, Burn::low,
                Burn::new);
    }

    /** Its beds and the coal in them (as laid, or as lit), the coke to expect, and where it's open. */
    public record Charge(int beds, int coal, int expect, List<BlockPos> leaks) {
        public static final StreamCodec<ByteBuf, Charge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Charge::beds,
                ByteBufCodecs.VAR_INT, Charge::coal,
                ByteBufCodecs.VAR_INT, Charge::expect,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Charge::leaks,
                Charge::new);
    }

    /** Its doors, their gap (0–1), whether one's opened right up, whether its flue draws, the air (g/s) and the draught (Pa; NaN: none). */
    public record Air(int doors, float gap, boolean opened, boolean flued, float grams, float draught) {
        public static final StreamCodec<ByteBuf, Air> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Air::doors,
                ByteBufCodecs.FLOAT, Air::gap,
                ByteBufCodecs.BOOL, Air::opened,
                ByteBufCodecs.BOOL, Air::flued,
                ByteBufCodecs.FLOAT, Air::grams,
                ByteBufCodecs.FLOAT, Air::draught,
                Air::new);
    }

    /** Quench water: whether a pipe joins a door, what its doors hold (L), what quenching it now would take (L), and whether it's quenched. */
    public record Quench(boolean piped, float litres, float needs, boolean done) {
        public static final StreamCodec<ByteBuf, Quench> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Quench::piped,
                ByteBufCodecs.FLOAT, Quench::litres,
                ByteBufCodecs.FLOAT, Quench::needs,
                ByteBufCodecs.BOOL, Quench::done,
                Quench::new);
    }

    /** A by-product oven's heating walls: how many, the gas they burn (g/s) and the heat they give its walls (kW). */
    public record Heating(int heaters, float burntGs, float kW) {
        public static final StreamCodec<ByteBuf, Heating> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Heating::heaters,
                ByteBufCodecs.FLOAT, Heating::burntGs,
                ByteBufCodecs.FLOAT, Heating::kW,
                Heating::new);
    }

    /** What a by-product oven's charge gives besides its coke (kg): gas, tar, liquor. */
    public record Yield(float gas, float tar, float liquor) {
        public static final StreamCodec<ByteBuf, Yield> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.FLOAT, Yield::gas,
                ByteBufCodecs.FLOAT, Yield::tar,
                ByteBufCodecs.FLOAT, Yield::liquor,
                Yield::new);
    }

    /** Its offtake side (an offtake in its roof makes it a by-product oven): raw gas made and let out (g/s; the rest flares), its heating walls, and its yield. */
    public record Gas(boolean byProduct, float rawGs, float outGs, Heating heating, Yield yield) {
        public static final Gas NONE = new Gas(false, 0, 0, new Heating(0, 0, 0), new Yield(0, 0, 0));
        public static final StreamCodec<ByteBuf, Gas> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.BOOL, Gas::byProduct,
                ByteBufCodecs.FLOAT, Gas::rawGs,
                ByteBufCodecs.FLOAT, Gas::outGs,
                Heating.STREAM_CODEC, Gas::heating,
                Yield.STREAM_CODEC, Gas::yield,
                Gas::new);
    }

    public record Body(Burn burn, Charge charge, Air air, Quench quench, Gas gas, StaffView.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                Burn.STREAM_CODEC, Body::burn,
                Charge.STREAM_CODEC, Body::charge,
                Air.STREAM_CODEC, Body::air,
                Quench.STREAM_CODEC, Body::quench,
                Gas.STREAM_CODEC, Body::gas,
                StaffView.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<BeehiveViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "beehive_view"));

    public static final StreamCodec<ByteBuf, BeehiveViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, BeehiveViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, BeehiveViewPayload::place,
            Body.STREAM_CODEC, BeehiveViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, BeehiveViewPayload::sharing,
            HeatReadingPayload.Series.STREAM_CODEC.apply(ByteBufCodecs.list()), BeehiveViewPayload::chart,
            BeehiveViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
