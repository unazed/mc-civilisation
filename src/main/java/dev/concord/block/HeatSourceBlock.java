package dev.concord.block;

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

/** The creative heat source (no recipe): a set power, or a thermostat's set temperature (HeatSourceBlockEntity). Use it for its screen. */
public class HeatSourceBlock extends Block implements EntityBlock, Carded {
    public static final MapCodec<HeatSourceBlock> CODEC = simpleCodec(HeatSourceBlock::new);

    public HeatSourceBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new HeatSourceBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) TestSources.sendView(sp, sl, pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
