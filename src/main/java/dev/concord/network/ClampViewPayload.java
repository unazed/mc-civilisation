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
 * Server to client: open a charcoal clamp's screen. state is the last part of a lang key
 * (Clamps.state); the burn's days are game days.
 */
public record ClampViewPayload(BlockPos pos, FarmViewPayload.Place place, Body body, FarmViewPayload.Sharing sharing) implements CustomPacketPayload {

    /** Days burnt (and cooled) so far, the burn's length and the cooling's, the share of it watched, and the charcoal to expect. */
    public record Burn(double days, double length, double cool, double tended, int expect) {
        public static final StreamCodec<ByteBuf, Burn> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Burn::days,
                ByteBufCodecs.DOUBLE, Burn::length,
                ByteBufCodecs.DOUBLE, Burn::cool,
                ByteBufCodecs.DOUBLE, Burn::tended,
                ByteBufCodecs.VAR_INT, Burn::expect,
                Burn::new);
    }

    /** Logs in the charge (as stacked, or as lit while it burns), the charge's cells as last lit, those empty, those charred, and where it's open. */
    public record Charge(int logs, int cells, int missing, int charred, List<BlockPos> leaks) {
        public static final StreamCodec<ByteBuf, Charge> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Charge::logs,
                ByteBufCodecs.VAR_INT, Charge::cells,
                ByteBufCodecs.VAR_INT, Charge::missing,
                ByteBufCodecs.VAR_INT, Charge::charred,
                BlockPos.STREAM_CODEC.apply(ByteBufCodecs.list()), Charge::leaks,
                Charge::new);
    }

    public record Body(String state, Burn burn, Charge charge, StaffView.Staff staff) {
        public static final StreamCodec<ByteBuf, Body> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Body::state,
                Burn.STREAM_CODEC, Body::burn,
                Charge.STREAM_CODEC, Body::charge,
                StaffView.Staff.STREAM_CODEC, Body::staff,
                Body::new);
    }

    public String settlement() {
        return place.settlement();
    }

    public String name() {
        return place.name();
    }

    public static final Type<ClampViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "clamp_view"));

    public static final StreamCodec<ByteBuf, ClampViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ClampViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, ClampViewPayload::place,
            Body.STREAM_CODEC, ClampViewPayload::body,
            FarmViewPayload.Sharing.STREAM_CODEC, ClampViewPayload::sharing,
            ClampViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
