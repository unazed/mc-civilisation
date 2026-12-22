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
 * A tar still's screen (settlement/TarStills.view): where it is, its state, its numbers, its problems
 * (worst first; "no_receiver:creosote" names the cut), and its staff, chart what heats it and what it may burn.
 *
 * Numbers: 0 runs itself (1/0), 1 charge kg, 2 come over kg, 3 pot °C, 4 head °C (NaN: no vapour),
 * 5 the run's progress (0–1), 6 heat in kW, 7 condensed kg/s, 8 vapour lost kg/s, 9 spilt kg/s,
 * 10 cooling water kg/s, 11 its °C in, 12 its °C out, 13 the receiver its run-off's turned to,
 * 14 the cut its head's in, 15–18 the cuts °C, 19–22 held in each cut's receivers kg, 23–26 receivers
 * for each cut, 27 hot pitch in its bays kg, 28 set pitch pieces, 29 bays, 30 worms, 31 charging (1/0).
 */
public record StillViewPayload(BlockPos pos, FarmViewPayload.Place place, String state, List<Float> nums, List<String> problems, Rest rest)
        implements CustomPacketPayload {

    public record Rest(StaffView.Staff staff, List<HeatReadingPayload.Series> chart, String heats, List<StaffView.Member> fuels) {
        public static final StreamCodec<ByteBuf, Rest> STREAM_CODEC = StreamCodec.composite(
                StaffView.Staff.STREAM_CODEC, Rest::staff,
                HeatReadingPayload.Series.STREAM_CODEC.apply(ByteBufCodecs.list()), Rest::chart,
                ByteBufCodecs.STRING_UTF8, Rest::heats,
                StaffView.Member.STREAM_CODEC.apply(ByteBufCodecs.list()), Rest::fuels,
                Rest::new);
    }

    public float num(int i) {
        return i < nums.size() ? nums.get(i) : Float.NaN;
    }

    public static final Type<StillViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "still_view"));

    public static final StreamCodec<ByteBuf, StillViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, StillViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, StillViewPayload::place,
            ByteBufCodecs.STRING_UTF8, StillViewPayload::state,
            ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), StillViewPayload::nums,
            ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), StillViewPayload::problems,
            Rest.STREAM_CODEC, StillViewPayload::rest,
            StillViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
