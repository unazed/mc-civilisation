package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;
import java.util.UUID;

/** Server to client: a villager for the debug tool's edit screen (opening: open it; else only refresh an open one). */
public record VillagerDebugPayload(Header header, Values values, Extra extra) implements CustomPacketPayload {
    public static final Type<VillagerDebugPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "villager_debug"));

    public record Header(UUID id, String name, String settlement, double loyalty, double productivity, boolean opening) {
        public static final StreamCodec<ByteBuf, Header> STREAM_CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Header::id,
                ByteBufCodecs.STRING_UTF8, Header::name,
                ByteBufCodecs.STRING_UTF8, Header::settlement,
                ByteBufCodecs.DOUBLE, Header::loyalty,
                ByteBufCodecs.DOUBLE, Header::productivity,
                ByteBufCodecs.BOOL, Header::opening,
                Header::new);
    }

    /** Food (0..1, the average of remembered meals), fatigue, strained days, hours today, farmer and scholar days. */
    public record Values(double food, double fatigue, int strain, double hoursToday, double farmerDays, double scholarDays) {
        public static final StreamCodec<ByteBuf, Values> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Values::food,
                ByteBufCodecs.DOUBLE, Values::fatigue,
                ByteBufCodecs.VAR_INT, Values::strain,
                ByteBufCodecs.DOUBLE, Values::hoursToday,
                ByteBufCodecs.DOUBLE, Values::farmerDays,
                ByteBufCodecs.DOUBLE, Values::scholarDays,
                Values::new);
    }

    /** Tenure in days, timetable ("" standard), the colony's timetables (empty without Timekeeping), pinned, has a job to pin to. */
    public record Extra(double tenureDays, String timetable, List<String> timetables, boolean timekeeping, boolean pinned, boolean canPin) {
        public static final StreamCodec<ByteBuf, Extra> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Extra::tenureDays,
                ByteBufCodecs.STRING_UTF8, Extra::timetable,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Extra::timetables,
                ByteBufCodecs.BOOL, Extra::timekeeping,
                ByteBufCodecs.BOOL, Extra::pinned,
                ByteBufCodecs.BOOL, Extra::canPin,
                Extra::new);
    }

    public static final StreamCodec<ByteBuf, VillagerDebugPayload> STREAM_CODEC = StreamCodec.composite(
            Header.STREAM_CODEC, VillagerDebugPayload::header,
            Values.STREAM_CODEC, VillagerDebugPayload::values,
            Extra.STREAM_CODEC, VillagerDebugPayload::extra,
            VillagerDebugPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
