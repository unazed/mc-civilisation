package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

import java.util.List;

/**
 * An offtake (the owner's design, 2026-12-10): set in a coke oven's roof or walls, its opening
 * facing out of the chamber, it makes the oven a by-product oven. Sealed, the oven's raw gas leaves
 * through it into a pipe on its opening, pushed by its own making; what that can't take flares off
 * its bleeder. Placed facing whoever set it (out of a wall, up from a roof); the wrench turns it.
 */
public class OfftakeBlock extends Block implements EntityBlock, Wrenchable {
    public static final MapCodec<OfftakeBlock> CODEC = simpleCodec(OfftakeBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.FACING;

    public OfftakeBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getNearestLookingDirection().getOpposite());
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        level.setBlock(pos, state.setValue(FACING, side), 3);
        changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.offtake.set", Component.translatable("concord.side." + side.getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new OfftakeBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) changed(level, pos);
    }

    private static void changed(Level level, BlockPos pos) {
        dev.concord.liquid.Liquids.changed(level, pos);
        dev.concord.settlement.Beehives.touched(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(dev.concord.steam.BoilerShellBlock.tip("offtake"));
    }
}
