package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;


/**
 * A gasholder's tank (the owner's ask, 2026-12-11): the blocks set against each other are one holder
 * (liquid/Gasholders), holding coal gas at a steady pressure, taking it from the pipes on any face
 * while the main's over that and giving it back while it's under. A gauge strip down its side shows
 * how full the holder is, in quarters.
 */
public class GasholderBlock extends Block implements EntityBlock, Carded {
    public static final MapCodec<GasholderBlock> CODEC = simpleCodec(GasholderBlock::new);
    public static final IntegerProperty LEVEL = IntegerProperty.create("level", 0, 4);

    public GasholderBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LEVEL, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LEVEL);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new GasholderBlockEntity(pos, state);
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
        dev.concord.liquid.Gasholders.touched(level);
        dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof ServerLevel sl) {
            var g = dev.concord.liquid.Gasholders.of(sl, pos);
            if (g != null) {
                player.displayClientMessage(Component.translatable("concord.gasholder.status", String.format(java.util.Locale.ROOT, "%.1f", g.kg()), String.format(java.util.Locale.ROOT, "%.1f", g.holds()),
                        Math.round(g.in() * 1000), Math.round(g.out() * 1000)), true);
            }
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.HOLDS, "kg_block", dev.concord.liquid.Gasholders.KG).num(Card.Fact.PRESSURE, dev.concord.liquid.Gasholders.PRESSURE / 1000).does(Card.Button.USE, "status");
    }
}
