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
 * Server to client: a creative source's, sink's or heat source's settings and what it's doing now.
 * kind: 0 to 3 a feed (FeedBlock.Kind's order: liquid source, liquid sink, gas source, gas sink), 4
 * the heat source. A feed: its fluid (and the fluids it could give), mode unused, rate the most it
 * moves (kg/s), pascals the most it pushes (over the outside's), celsius; now its flow (kg/s) and pressure (Pa over the
 * outside's) where it joins; carried, a source's: each thing its fluid can carry and how much (a share of its mass). The heat source: mode true for a thermostat, rate its power (W), celsius
 * its set temperature; now what it gives (W) and its temperature (°C).
 */
public record SourceViewPayload(BlockPos pos, int kind, String fluid, List<String> fluids, boolean mode, double rate,
                                double pascals, double celsius, float nowA, float nowB, List<Carried> carried) implements CustomPacketPayload {
    public record Carried(String name, float share) {
        static final StreamCodec<ByteBuf, Carried> CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Carried::name, ByteBufCodecs.FLOAT, Carried::share, Carried::new);
    }

    public static final Type<SourceViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "source_view"));

    public static final int HEAT = 4;

    private record Head(String fluid, List<String> fluids, boolean mode) {
    }

    private record Set(double rate, double pascals, double celsius) {
    }

    private record Now(float a, float b) {
    }

    private static final StreamCodec<ByteBuf, Head> HEAD = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Head::fluid, ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Head::fluids,
            ByteBufCodecs.BOOL, Head::mode, Head::new);
    private static final StreamCodec<ByteBuf, Set> SET = StreamCodec.composite(
            ByteBufCodecs.DOUBLE, Set::rate, ByteBufCodecs.DOUBLE, Set::pascals, ByteBufCodecs.DOUBLE, Set::celsius, Set::new);
    private static final StreamCodec<ByteBuf, Now> NOW = StreamCodec.composite(
            ByteBufCodecs.FLOAT, Now::a, ByteBufCodecs.FLOAT, Now::b, Now::new);

    public static final StreamCodec<ByteBuf, SourceViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SourceViewPayload::pos,
            ByteBufCodecs.VAR_INT, SourceViewPayload::kind,
            HEAD, p -> new Head(p.fluid(), p.fluids(), p.mode()),
            SET, p -> new Set(p.rate(), p.pascals(), p.celsius()),
            NOW, p -> new Now(p.nowA(), p.nowB()),
            Carried.CODEC.apply(ByteBufCodecs.list()), SourceViewPayload::carried,
            (pos, kind, head, set, now, carried) -> new SourceViewPayload(pos, kind, head.fluid(), head.fluids(), head.mode(),
                    set.rate(), set.pascals(), set.celsius(), now.a(), now.b(), carried));

    public boolean heat() {
        return kind == HEAT;
    }

    public boolean liquid() {
        return kind == 0 || kind == 1;
    }

    public boolean source() {
        return kind == 0 || kind == 2;
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
