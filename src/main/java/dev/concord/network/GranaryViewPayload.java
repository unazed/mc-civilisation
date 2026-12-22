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
 * Server to client: the Granary screen. The settlement's food in servings against the meals a day
 * its villagers need, then a row per food: stock, portion, demand, cover and value.
 */
public record GranaryViewPayload(BlockPos pos, Header header, List<Row> rows) implements CustomPacketPayload {

    /** Servings the settlement has and meals needed a day, whether the Town Hall serves meals, and whether a market sells food. */
    public record Header(String settlement, double servings, double perDay, boolean hall, boolean market) {
        public static final StreamCodec<ByteBuf, Header> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Header::settlement,
                ByteBufCodecs.DOUBLE, Header::servings,
                ByteBufCodecs.DOUBLE, Header::perDay,
                ByteBufCodecs.BOOL, Header::hall,
                ByteBufCodecs.BOOL, Header::market,
                Header::new);

        public double days() {
            return perDay <= 0 ? Double.POSITIVE_INFINITY : servings / perDay;
        }
    }

    /** Items per serving (as set, or the standard), the standard, what a serving is in standard meals, and whether it's been set. */
    public record Portion(double items, double standard, double meals, boolean set) {
        public static final StreamCodec<ByteBuf, Portion> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE, Portion::items,
                ByteBufCodecs.DOUBLE, Portion::standard,
                ByteBufCodecs.DOUBLE, Portion::meals,
                ByteBufCodecs.BOOL, Portion::set,
                Portion::new);
    }

    /**
     * Demand a day by kind (meals, wages, other uses), days of cover (negative: no demand), labour
     * per unit in hours, scarcity, and whether villagers' work is behind the labour figure.
     */
    public record Market(List<Double> demand, double cover, double labour, double scarcity, boolean worked) {
        public static final StreamCodec<ByteBuf, Market> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.DOUBLE.apply(ByteBufCodecs.list()), Market::demand,
                ByteBufCodecs.DOUBLE, Market::cover,
                ByteBufCodecs.DOUBLE, Market::labour,
                ByteBufCodecs.DOUBLE, Market::scarcity,
                ByteBufCodecs.BOOL, Market::worked,
                Market::new);

        public double perDay() {
            double t = 0;
            for (double d : demand) t += d;
            return t;
        }

        public double value() {
            return labour * scarcity;
        }
    }

    /** One food: its item id, how many are stored, its portion and its market. */
    /** hall: how many of stock are in stockpiles the Town Hall takes meals from. */
    public record Row(String item, long stock, long hall, Portion portion, Market market) {
        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::item,
                ByteBufCodecs.VAR_LONG, Row::stock,
                ByteBufCodecs.VAR_LONG, Row::hall,
                Portion.STREAM_CODEC, Row::portion,
                Market.STREAM_CODEC, Row::market,
                Row::new);
    }

    public static final Type<GranaryViewPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "granary_view"));

    public static final StreamCodec<ByteBuf, GranaryViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, GranaryViewPayload::pos,
            Header.STREAM_CODEC, GranaryViewPayload::header,
            Row.STREAM_CODEC.apply(ByteBufCodecs.list()), GranaryViewPayload::rows,
            GranaryViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
