package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.settlement.Smelters;
import dev.concord.sim.Smelting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A shaft furnace's tuyere: a brick with a clay nozzle through it and a tap hole under that, set at
 * the foot of the shaft's wall. It faces out (its back to the shaft: one the other way round is only
 * wall); set facing the one placing it, and the wrench turns it. The furnace's air comes in by it, a
 * blower set against its face blows through it, and the furnace is tapped at it: used with an empty
 * hand once a smelt's done, it gives the copper and the slag.
 */
public class TuyereBlock extends Block implements Wrenchable, Carded {
    public static final MapCodec<TuyereBlock> CODEC = simpleCodec(TuyereBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public TuyereBlock(Properties properties) {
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
        if (level instanceof ServerLevel sl) Smelters.touched(sl, pos);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    /** The blower set against a tuyere's face, blowing into it, or null. */
    public static BlowerBlockEntity blower(Level level, BlockPos tuyere) {
        BlockState st = level.getBlockState(tuyere);
        if (!(st.getBlock() instanceof TuyereBlock)) return null;
        Direction out = st.getValue(FACING);
        BlockPos at = tuyere.relative(out);
        BlockState b = level.getBlockState(at);
        if (!(b.getBlock() instanceof BlowerBlock) || b.getValue(BlowerBlock.FACING) != out.getOpposite()) return null;
        return level.getBlockEntity(at) instanceof BlowerBlockEntity e ? e : null;
    }

    /** The furnace whose shaft a tuyere's back is to: the top over the cell behind it, or null. */
    public static ShaftFurnaceBlockEntity furnace(Level level, BlockPos tuyere) {
        BlockState st = level.getBlockState(tuyere);
        if (!(st.getBlock() instanceof TuyereBlock)) return null;
        BlockPos cell = tuyere.relative(st.getValue(FACING).getOpposite());
        for (int up = 1; up <= Smelting.HIGHEST; up++) {
            BlockPos at = cell.above(up);
            if (!level.isLoaded(at)) return null;
            if (level.getBlockEntity(at) instanceof ShaftFurnaceBlockEntity f) return f;
            if (!level.getBlockState(at).isAir()) return null;
        }
        return null;
    }

    /** An empty hand taps the furnace once its smelt's done. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        String why = Smelters.tapByHand(sl, pos, player);
        if (why != null) player.displayClientMessage(Component.translatable("concord.furnace.tap." + why), true);
        return InteractionResult.CONSUME;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "furnace_foot").does(Card.Button.USE, "tap").does(Card.Button.WRENCH, "faces");
    }
}
