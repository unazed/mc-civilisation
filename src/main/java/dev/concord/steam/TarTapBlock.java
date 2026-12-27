package dev.concord.steam;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A tar tap (the owner's design, 2026-12-10): under a hotwell of a condenser cooling coal gas, the
 * tar that settles out of the liquor sinks into it, and it lets it out into the pipes on its other
 * faces as they draw (a pump, or a tank below).
 */
public class TarTapBlock extends Block implements EntityBlock, Carded {
    public static final MapCodec<TarTapBlock> CODEC = simpleCodec(TarTapBlock::new);

    public TarTapBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TarTapBlockEntity(pos, state);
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

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "under_hotwell");
    }
}
