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
 * An offtake (the owner's design, 2026-12-10): set in a coke oven's roof, it makes the oven a
 * by-product oven. Sealed, the oven's raw gas leaves through it into the pipes on its other faces,
 * pushed by its own making; what they can't take flares off its bleeder.
 */
public class OfftakeBlock extends Block implements EntityBlock {
    public static final MapCodec<OfftakeBlock> CODEC = simpleCodec(OfftakeBlock::new);

    public OfftakeBlock(Properties properties) {
        super(properties);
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
