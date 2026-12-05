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
 * Server to client: a heat body's readings (the thermometer's popup, a firebox's chart). nums: its
 * °C now, heat in (W), heat lost to its room (W), the room's °C, and the least °C its work needs (NaN:
 * none). series: its recent history, each line with its own times (game hours). open: show the
 * thermometer's popup (a refresh doesn't). kind: {@link #HEAT}, or {@link #GAS} (the pressure gauge's:
 * nums are Pa, g/s, °C and smoke %).
 */
public record HeatReadingPayload(BlockPos pos, String name, int kind, List<Float> nums, List<Series> series, boolean open) implements CustomPacketPayload {
    /** One line: its lang key, colour, unit ("°C", "kg/h"), and points. */
    public record Series(String key, int colour, String unit, List<Float> times, List<Float> values) {
        public static final StreamCodec<ByteBuf, Series> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Series::key,
                ByteBufCodecs.INT, Series::colour,
                ByteBufCodecs.STRING_UTF8, Series::unit,
                ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), Series::times,
                ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), Series::values,
                Series::new);
    }

    /** The thermometer's, the pressure gauge's on gas (Pa, g/s, °C, smoke %), on liquid (kPa, L/s, % of rating), a tank's screen (m³ held, m³ it holds, depth m, kPa at its foot, in L/s, out L/s, its first carried share %). */
    public static final int HEAT = 0, GAS = 1, LIQUID = 2, TANK = 3;
    /** A well head's screen: m down to the water, m drawn down, refilling L/s now, refilling L/s at most, drawing L/s, m down its shaft is open, 1 if the shaft stops short of the water. */
    public static final int WELL = 4;
    /**
     * A boiler's screen (name: its problems, '|' between): kg of water, kg it keeps over its crown, kg
     * it'd hold full, kPa, °C, its safety valve's setting kPa (0: none), kW in, kg/h of steam out, kg/h
     * fed, kg/h vented, shell blocks, 1 if a fusible plug's fitted, 1 if it's whole.
     */
    public static final int BOILER = 5;
    /**
     * An engine's screen (name: its problems, '|' between): rpm, its governor's rpm (0: none), kW,
     * mean torque N·m, kPa at its inlets, kg/h of steam, cutoff (−2: mixed), kg/kWh, cylinders, 1 if
     * it has a flywheel, 1 if it's whole; then per cylinder: 1 if large, N·m, kg/h, cutoff.
     */
    public static final int ENGINE = 6;
    /**
     * A condenser's screen (name: its problems, '|' between): vacuum kPa, kg/h of steam in, kg/h
     * condensed, kg/h vented, the hotwell's °C, the cooling water's °C in and out, its kg/s, the water
     * held (kg) and what it holds before its tubes drown (kg), shells, 1 if it's whole.
     */
    public static final int CONDENSER = 7;

    public float num(int i) {
        return i < nums.size() ? nums.get(i) : Float.NaN;
    }

    public static final Type<HeatReadingPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "heat_reading"));

    public static final StreamCodec<ByteBuf, HeatReadingPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, HeatReadingPayload::pos,
            ByteBufCodecs.STRING_UTF8, HeatReadingPayload::name,
            ByteBufCodecs.VAR_INT, HeatReadingPayload::kind,
            ByteBufCodecs.FLOAT.apply(ByteBufCodecs.list()), HeatReadingPayload::nums,
            Series.STREAM_CODEC.apply(ByteBufCodecs.list()), HeatReadingPayload::series,
            ByteBufCodecs.BOOL, HeatReadingPayload::open,
            HeatReadingPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
