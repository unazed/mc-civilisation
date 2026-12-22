package dev.concord.item;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.concord.sim.coin.CoinFace;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

import java.util.UUID;

/**
 * What a coin carries: the settlement that struck it, and its name ("" for none) and face as they were then
 * (sim/coin/CoinFace). A new design is a new issue: it doesn't stack with the old.
 */
public record Coin(UUID settlement, String name, String face) {
    public Coin {
        face = CoinFace.clean(face);
    }

    public static final Codec<Coin> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Coin::settlement),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Coin::name),
            Codec.STRING.optionalFieldOf("face", CoinFace.BLANK).forGetter(Coin::face)).apply(i, Coin::new));

    public static final StreamCodec<ByteBuf, Coin> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Coin::settlement,
            ByteBufCodecs.STRING_UTF8, Coin::name,
            ByteBufCodecs.STRING_UTF8, Coin::face,
            Coin::new);
}
