package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.Accessories;
import dev.concord.settlement.Granary;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.Optional;

/**
 * A Stockpile accessory: inside a Stockpile's working space or lining it. Right-click to set
 * each food's portion and see food demand, cover and value. Needs the Granary tech.
 */
public class GranaryBlock extends Block {
    public static final MapCodec<GranaryBlock> CODEC = simpleCodec(GranaryBlock::new);

    public GranaryBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer player) {
            Optional<Settlement> s = Accessories.stockpileOf(sl, ConcordData.get(sl.getServer()), pos);
            player.sendSystemMessage(s.isPresent()
                    ? Component.translatable("concord.granary.placed", s.get().name())
                    : Component.translatable("concord.granary.outside"));
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) Granary.open(sp, sl, pos);
        return InteractionResult.CONSUME;
    }
}
