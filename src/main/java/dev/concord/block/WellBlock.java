package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A well head (liquids slice 4b): set over a shaft dug straight down to the water under its chunk.
 * Pipes run down the shaft and up through the head (a pump on top draws through it); those standing
 * in the water draw from the chunk's aquifer, which falls
 * as it's drawn and refills by itself. Right-click for its screen.
 */
public class WellBlock extends Block implements EntityBlock, Carded {
    public static final MapCodec<WellBlock> CODEC = simpleCodec(WellBlock::new);

    public WellBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WellBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl && player instanceof net.minecraft.server.level.ServerPlayer sp) dev.concord.liquid.WellDraws.sendWell(sp, sl, pos, true);
        return InteractionResult.sidedSuccess(level.isClientSide);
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
        card.words(Card.Fact.NEEDS, "dug_shaft").does(Card.Button.USE, "screen");
    }
}
