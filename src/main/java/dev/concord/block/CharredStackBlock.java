package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * What a log in a charcoal clamp becomes when the burn's done: broken, it gives a charcoal if it
 * yields (Charring.yields spreads a charge's charcoal over its logs). A collier opens it; so can you.
 */
public class CharredStackBlock extends Block {
    public static final MapCodec<CharredStackBlock> CODEC = simpleCodec(CharredStackBlock::new);
    public static final BooleanProperty YIELDS = BooleanProperty.create("yields");

    public CharredStackBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(YIELDS, true));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(YIELDS);
    }
}
