package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import java.util.List;

/**
 * A pitch bay: beside a tar still's pot, it takes the pitch drawn hot at the end of a run, where it
 * cools and sets. Set pitch is broken out by hand (use it), by its stillman, or by a hopper under it.
 */
public class PitchBayBlock extends Block implements EntityBlock {
    public static final MapCodec<PitchBayBlock> CODEC = simpleCodec(PitchBayBlock::new);

    public PitchBayBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PitchBayBlockEntity(pos, state);
    }

    /** Use: what's set comes out into your hands. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level.getBlockEntity(pos) instanceof PitchBayBlockEntity bay)) return InteractionResult.PASS;
        ItemStack out = bay.breakOut(64);
        if (out.isEmpty()) {
            player.displayClientMessage(bay.hot() > 0.01 ? Component.translatable("concord.pitch_bay.setting", String.format(java.util.Locale.ROOT, "%.0f", bay.hot()),
                    String.format(java.util.Locale.ROOT, "%.0f", bay.kelvin() - 273.15)) : Component.translatable("concord.pitch_bay.empty"), true);
            return InteractionResult.CONSUME;
        }
        if (!player.addItem(out)) player.drop(out, false);
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.settlement.TarStills.touched(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        if (!newState.is(this) && level.getBlockEntity(pos) instanceof PitchBayBlockEntity bay) {
            // A stack at a time: a bay holds more than one.
            for (ItemStack out = bay.breakOut(64); !out.isEmpty(); out = bay.breakOut(64)) Block.popResource(level, pos, out);
        }
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.settlement.TarStills.touched(level, pos);
    }

    @Override
    public void appendHoverText(ItemStack stack, Item.TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(dev.concord.steam.BoilerShellBlock.tip("pitch_bay"));
    }
}
