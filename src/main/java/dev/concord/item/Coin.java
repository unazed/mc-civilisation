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
 * What a coin carries: the settlement that struck it, and as they were then, its name ("" for none) and face
 * (sim/coin/CoinFace) and the names of its settlement and colony (written on it, so they can be read wherever it
 * ends up). A new design, or a new name for the town, is a new issue: it doesn't stack with the old.
 */
public record Coin(UUID settlement, String name, String face, String town, String colony) {
    public Coin {
        face = CoinFace.clean(face);
    }

    /** With no town named on it: to look at, not to spend. */
    public Coin(UUID settlement, String name, String face) {
        this(settlement, name, face, "", "");
    }

    public static final Codec<Coin> CODEC = RecordCodecBuilder.create(i -> i.group(
            UUIDUtil.CODEC.fieldOf("settlement").forGetter(Coin::settlement),
            Codec.STRING.optionalFieldOf("name", "").forGetter(Coin::name),
            Codec.STRING.optionalFieldOf("face", CoinFace.BLANK).forGetter(Coin::face),
            Codec.STRING.optionalFieldOf("town", "").forGetter(Coin::town),
            Codec.STRING.optionalFieldOf("colony", "").forGetter(Coin::colony)).apply(i, Coin::new));

    public static final StreamCodec<ByteBuf, Coin> STREAM_CODEC = StreamCodec.composite(
            UUIDUtil.STREAM_CODEC, Coin::settlement,
            ByteBufCodecs.STRING_UTF8, Coin::name,
            ByteBufCodecs.STRING_UTF8, Coin::face,
            ByteBufCodecs.STRING_UTF8, Coin::town,
            ByteBufCodecs.STRING_UTF8, Coin::colony,
            Coin::new);
}
