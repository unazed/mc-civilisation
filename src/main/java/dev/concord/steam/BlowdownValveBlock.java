package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * A boiler's blowdown valve: plate with a cock in it, set low in the shell. Open, and under the
 * drum's water, it lets that out (BoilerPorts): into a water pipe against it, or over the ground
 * with none, and what the water carries goes with it. Steam leaves salt and silt behind in the drum,
 * so a boiler fed anything but clean water scales up until it's blown down (Boiler.scale). A boiler
 * needn't have one. The wrench opens and shuts it.
 */
public class BlowdownValveBlock extends BoilerShellBlock implements EntityBlock, dev.concord.block.Wrenchable {
    public static final MapCodec<BlowdownValveBlock> CODEC = simpleCodec(BlowdownValveBlock::new);
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    /** The most water it lets out (kg/s): a cock, not a sluice. */
    public static final double MOST = 0.5;

    public BlowdownValveBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(OPEN, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(OPEN);
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        boolean open = !state.getValue(OPEN);
        level.setBlock(pos, state.setValue(OPEN, open), 3);
        player.displayClientMessage(Component.translatable(open ? "concord.blowdown.open" : "concord.blowdown.shut"), true);
        return true;
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(tip("blowdown"));
        tooltip.add(tip("blowdown_use"));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlowdownValveBlockEntity(pos, state);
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
