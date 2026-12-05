package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A flyball governor (steam slice 5), on any cylinder of an engine: it throttles the steam so the
 * engine's push falls to nothing at its speed. The wrench, sneaking, sets that speed: use faster,
 * hit slower (SPEEDS).
 */
public class GovernorBlock extends Block implements dev.concord.block.Wrenchable {
    public static final int[] SPEEDS = {60, 90, 120, 150, 180, 240};
    public static final IntegerProperty SPEED = IntegerProperty.create("speed", 0, SPEEDS.length - 1);
    public static final MapCodec<GovernorBlock> CODEC = simpleCodec(GovernorBlock::new);
    private static final VoxelShape SHAPE = box(3, 0, 3, 13, 14, 13);

    public GovernorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SPEED, 2));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SPEED);
    }

    /** Its speed (rpm). */
    public static double rpm(BlockState state) {
        return SPEEDS[state.getValue(SPEED)];
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int now = Math.max(0, Math.min(SPEEDS.length - 1, state.getValue(SPEED) + by));
        if (now != state.getValue(SPEED)) level.setBlock(pos, state.setValue(SPEED, now), 3);
        player.displayClientMessage(Component.translatable("concord.engine.governor_set", SPEEDS[now]), true);
        return true;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) Engines.changed(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) Engines.changed(level);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(BoilerShellBlock.tip("governor", SPEEDS[0], SPEEDS[SPEEDS.length - 1]));
    }
}
