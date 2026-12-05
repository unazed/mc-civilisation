package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An intake (slice 4): a strainer set in a river, lake or the sea, under water. It feeds the pipes
 * joined to it at the pressure of the water over it (9.8 kPa a block of depth), as much as they take:
 * the source of water. In the sea (an ocean or beach biome) the water is salty, 3.5%.
 */
public class IntakeBlock extends Block implements EntityBlock, net.minecraft.world.level.block.SimpleWaterloggedBlock {
    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        java.util.List<net.minecraft.network.chat.Component> out = new java.util.ArrayList<>();
        out.add(ConduitBlock.tip("intake"));
        out.add(ConduitBlock.tip("intake_salt"));
        for (var c : out) tooltip.add(c.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static final MapCodec<IntakeBlock> CODEC = simpleCodec(IntakeBlock::new);

    public IntakeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, false));
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED);
    }

    /** Set under water it holds the water, seen through its bars. */
    @Override
    public BlockState getStateForPlacement(net.minecraft.world.item.context.BlockPlaceContext context) {
        boolean wet = context.getLevel().getFluidState(context.getClickedPos()).getType() == net.minecraft.world.level.material.Fluids.WATER;
        return defaultBlockState().setValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED, wet);
    }

    @Override
    protected net.minecraft.world.level.material.FluidState getFluidState(BlockState state) {
        return state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)
                ? net.minecraft.world.level.material.Fluids.WATER.getSource(false) : super.getFluidState(state);
    }

    @Override
    protected BlockState updateShape(BlockState state, net.minecraft.core.Direction side, BlockState other, net.minecraft.world.level.LevelAccessor level,
                                     BlockPos pos, BlockPos otherPos) {
        if (state.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED)) {
            level.scheduleTick(pos, net.minecraft.world.level.material.Fluids.WATER, net.minecraft.world.level.material.Fluids.WATER.getTickDelay(level));
        }
        return super.updateShape(state, side, other, level, pos, otherPos);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new IntakeBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

}
