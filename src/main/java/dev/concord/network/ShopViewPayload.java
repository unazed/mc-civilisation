package dev.concord.network;

import dev.concord.Concord;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.List;

/** Server to client: open a market's screen: what's wrong with it (Markets.problem, "no_goods", "shut"; "": nothing), its goods and prices, its trade and its shopkeepers. */
public record ShopViewPayload(BlockPos pos, FarmViewPayload.Place place, Goods goods, Sales sales, StaffView.Staff staff) implements CustomPacketPayload {
    /** On the shelves, how many to keep there, and in the stockpiles. */
    public record Shelf(int on, int keep, long stock) {
        public static final StreamCodec<ByteBuf, Shelf> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Shelf::on,
                ByteBufCodecs.VAR_INT, Shelf::keep,
                ByteBufCodecs.VAR_LONG, Shelf::stock,
                Shelf::new);
    }

    /** So many coins for so many, and how that was worked out: the hours of work in one, how scarce it is here, and how many a day are wanted. */
    public record Price(int coins, int units, double hours, double scarcity, double wanted) {
        public static final StreamCodec<ByteBuf, Price> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, Price::coins,
                ByteBufCodecs.VAR_INT, Price::units,
                ByteBufCodecs.DOUBLE, Price::hours,
                ByteBufCodecs.DOUBLE, Price::scarcity,
                ByteBufCodecs.DOUBLE, Price::wanted,
                Price::new);
    }

    /** One of its goods; sold and gone without today. */
    public record Row(String item, Shelf shelf, Price price, int sold, int missed) {
        public static final StreamCodec<ByteBuf, Row> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Row::item,
                Shelf.STREAM_CODEC, Row::shelf,
                Price.STREAM_CODEC, Row::price,
                ByteBufCodecs.VAR_INT, Row::sold,
                ByteBufCodecs.VAR_INT, Row::missed,
                Row::new);
    }

    /** options: what more could be sold (in stock, and something villagers buy); worth: the hours a coin counts for. */
    public record Goods(String problem, List<Row> rows, List<String> options, double worth) {
        public static final StreamCodec<ByteBuf, Goods> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.STRING_UTF8, Goods::problem,
                Row.STREAM_CODEC.apply(ByteBufCodecs.list()), Goods::rows,
                ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Goods::options,
                ByteBufCodecs.DOUBLE, Goods::worth,
                Goods::new);
    }

    /** Coins taken on each day up to `day`, oldest first, and today's: coins, customers, and those who went without something. */
    public record Sales(List<Integer> days, long day, int coins, int customers, int without) {
        public static final Sales NONE = new Sales(List.of(), -1, 0, 0, 0);
        public static final StreamCodec<ByteBuf, Sales> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT.apply(ByteBufCodecs.list()), Sales::days,
                ByteBufCodecs.VAR_LONG, Sales::day,
                ByteBufCodecs.VAR_INT, Sales::coins,
                ByteBufCodecs.VAR_INT, Sales::customers,
                ByteBufCodecs.VAR_INT, Sales::without,
                Sales::new);
    }

    public static final Type<ShopViewPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Concord.MODID, "shop_view"));

    public static final StreamCodec<ByteBuf, ShopViewPayload> STREAM_CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, ShopViewPayload::pos,
            FarmViewPayload.Place.STREAM_CODEC, ShopViewPayload::place,
            Goods.STREAM_CODEC, ShopViewPayload::goods,
            Sales.STREAM_CODEC, ShopViewPayload::sales,
            StaffView.Staff.STREAM_CODEC, ShopViewPayload::staff,
            ShopViewPayload::new);

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
