package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;

/** A wheel paddle: built in a ring round a water wheel hub, then taken into the wheel when it's assembled. */
public class PaddleBlock extends Block implements Carded {
    public static final MapCodec<PaddleBlock> CODEC = simpleCodec(PaddleBlock::new);

    public PaddleBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.num(Card.Fact.MASS, WheelBlockEntity.PADDLE_MASS);
    }
}
