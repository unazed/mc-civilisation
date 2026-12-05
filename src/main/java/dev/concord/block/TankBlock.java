package dev.concord.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A tank (slice 4): a cubic metre of open-topped tank. Stacked, tanks are one taller tank, so the
 * depth gives pressure at its foot (about 9.8 kPa a metre of water); pipes join it on any face. It
 * holds one fluid at a time; a pipe of another fluid doesn't join it. Overfull, it spills over the top.
 * Breaking one loses what it held.
 */
public class TankBlock extends Block implements EntityBlock, Wrenchable {
    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<net.minecraft.network.chat.Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        java.util.List<net.minecraft.network.chat.Component> out = new java.util.ArrayList<>();
        out.add(ConduitBlock.tip("tank", TankBlockEntity.VOLUME * 1000));
        out.add(ConduitBlock.tip("tank_column"));
        for (var c : out) tooltip.add(c.copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    public static final MapCodec<TankBlock> CODEC = simpleCodec(TankBlock::new);

    public TankBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new TankBlockEntity(pos, state);
    }

    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                               Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    /**
     * The wrench: sets its column to run over when full, or back to shutting its inlets (its float
     * valve). Kept by the column's lowest tank.
     */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, net.minecraft.core.Direction side, Player player) {
        BlockPos floor = pos;
        while (level.getBlockEntity(floor.below()) instanceof TankBlockEntity) floor = floor.below();
        if (!(level.getBlockEntity(floor) instanceof TankBlockEntity tank)) return false;
        tank.overflows(!tank.overflows());
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable(tank.overflows() ? "concord.tank.overflow.on" : "concord.tank.overflow.off"), true);
        return true;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level instanceof net.minecraft.server.level.ServerLevel sl && player instanceof net.minecraft.server.level.ServerPlayer sp) {
            dev.concord.liquid.LiquidReadouts.sendTank(sp, sl, pos, true);
        }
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
}
