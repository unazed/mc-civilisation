package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;

/** A windmill sail: built in four arms round a windmill hub, then taken into the mill when it's assembled. */
public class SailBlock extends Block implements Carded {
    public static final MapCodec<SailBlock> CODEC = simpleCodec(SailBlock::new);

    public SailBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.num(Card.Fact.MASS, WindmillBlockEntity.SAIL_MASS);
    }
}
