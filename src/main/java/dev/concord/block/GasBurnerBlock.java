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
import net.minecraft.world.level.block.state.StateDefinition;

import java.util.List;

/**
 * A gas burner (the owner's call, 2026-12-10): a firebox for coal gas. It burns what's piped to it
 * with the air its flue draws (a pilot: it lights whenever gas reaches it) and heats what touches it,
 * as a firebox does; nobody stokes it. Under a tar still it burns only while the still has a run to
 * do. Not part of an oven: a heating wall is that. Its flue and gas pipes join it on any face.
 */
public class GasBurnerBlock extends Block implements EntityBlock {
    public static final MapCodec<GasBurnerBlock> CODEC = simpleCodec(GasBurnerBlock::new);

    public GasBurnerBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(HeatingWallBlock.LIT, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(HeatingWallBlock.LIT);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GasBurnerBlockEntity(pos, state);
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
        dev.concord.heat.Flues.changed(level, pos);
        dev.concord.settlement.TarStills.touched(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(dev.concord.steam.BoilerShellBlock.tip("gas_burner"));
    }
}
