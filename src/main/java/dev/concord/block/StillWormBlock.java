package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * A tar still's worm tub: a coil in a tub of water, set beside the still's pot. Cooling water runs
 * through it, in on one face (underneath as it's set down) and out of the opposite one, warmer by the
 * heat the vapour gave up: into a pipe there, or over the ground with none. In the liquid networks it's
 * joined as a pump is (LiquidGraphs.ports; StillPorts lets through what its still asks for). The
 * wrench turns the inlet to the side picked (picked again, in and out swap).
 */
public class StillWormBlock extends Block implements EntityBlock, Wrenchable {
    public static final MapCodec<StillWormBlock> CODEC = simpleCodec(StillWormBlock::new);
    public static final net.minecraft.world.level.block.state.properties.DirectionProperty INLET =
            net.minecraft.world.level.block.state.properties.DirectionProperty.create("inlet");
    /** Its coil's tub, as one bore (m). */
    public static final double BORE = 0.05;

    public StillWormBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(INLET, net.minecraft.core.Direction.DOWN));
    }

    @Override
    protected void createBlockStateDefinition(net.minecraft.world.level.block.state.StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(INLET);
    }

    public static net.minecraft.core.Direction inlet(BlockState state) {
        return state.getValue(INLET);
    }

    public static net.minecraft.core.Direction outlet(BlockState state) {
        return state.getValue(INLET).getOpposite();
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, net.minecraft.core.Direction side, net.minecraft.world.entity.player.Player player) {
        net.minecraft.core.Direction now = side == state.getValue(INLET) ? side.getOpposite() : side;
        level.setBlock(pos, state.setValue(INLET, now), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.condenser.inlet_set", Component.translatable("concord.side." + now.getName()),
                Component.translatable("concord.side." + now.getOpposite().getName())), true);
        return true;
    }

    @Override
    public net.minecraft.core.Direction marked(BlockState state) {
        return state.getValue(INLET);
    }

    @Override
    public Boolean open(BlockState state, net.minecraft.core.Direction side) {
        return side.getAxis() == state.getValue(INLET).getAxis();
    }

    @Override
    protected BlockState rotate(BlockState state, net.minecraft.world.level.block.Rotation rotation) {
        return state.setValue(INLET, rotation.rotate(state.getValue(INLET)));
    }

    @Override
    protected BlockState mirror(BlockState state, net.minecraft.world.level.block.Mirror mirror) {
        return state.setValue(INLET, mirror.mirror(state.getValue(INLET)));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new StillWormBlockEntity(pos, state);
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
        dev.concord.settlement.TarStills.touched(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(dev.concord.steam.BoilerShellBlock.tip("still_worm"));
    }
}
