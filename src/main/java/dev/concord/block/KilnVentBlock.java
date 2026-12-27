package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * A charcoal kiln's air vent: a brick with a hole through it and a shutter, set low in the kiln's
 * wall. It faces out (its back to the chamber: a vent the other way round is only wall); set facing
 * the one placing it, and the wrench turns it. How far its shutter's open is the kiln's burner's
 * business (all of a kiln's vents together: KilnBlockEntity).
 */
public class KilnVentBlock extends Block implements Wrenchable, Carded {
    public static final MapCodec<KilnVentBlock> CODEC = simpleCodec(KilnVentBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public KilnVentBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == Direction.Axis.Y || state.getValue(FACING) == side) return true;
        level.setBlock(pos, state.setValue(FACING, side), 3);
        if (level instanceof net.minecraft.server.level.ServerLevel sl) dev.concord.settlement.Kilns.touched(sl, pos);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "kiln_foot").does(Card.Button.WRENCH, "faces");
    }
}
