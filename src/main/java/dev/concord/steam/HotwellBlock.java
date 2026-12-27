package dev.concord.steam;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A condenser's hotwell (steam slice 6): under a shell, the condensed water collects in it, warm and
 * under the shell's vacuum. Water pipes open toward it take it out, but only a pump can draw against
 * a vacuum, and one set below it, as its water's near boiling at that pressure (Pumping.suction).
 */
public class HotwellBlock extends Block implements EntityBlock, Carded {
    public static final MapCodec<HotwellBlock> CODEC = simpleCodec(HotwellBlock::new);

    public HotwellBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) CondenserView.send(sp, sl, pos, true);
        return InteractionResult.CONSUME;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HotwellBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Condensers.changed(level);
        }
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) {
            dev.concord.liquid.Liquids.changed(level, pos);
            Condensers.changed(level);
        }
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "under_condenser").words(Card.Fact.HOLDS, "kg", dev.concord.sim.flows.Condenser.HOTWELL).does(Card.Button.USE, "screen");
    }
}
