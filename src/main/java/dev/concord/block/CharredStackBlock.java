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

    /** One in a kiln gives its share of the kiln's charcoal (Kilns.brokenByHand); its loot is nothing. */
    @Override
    public BlockState playerWillDestroy(net.minecraft.world.level.Level level, net.minecraft.core.BlockPos pos, BlockState state,
                                        net.minecraft.world.entity.player.Player player) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl && !player.isCreative()) dev.concord.settlement.Kilns.brokenByHand(sl, pos);
        return super.playerWillDestroy(level, pos, state, player);
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(YIELDS);
    }
}
