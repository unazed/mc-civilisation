package dev.concord.item;

import dev.concord.block.Wrenchable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;

/**
 * The wrench: used on a block it works on (block/Wrenchable), it sets the side its grid picks
 * (WrenchGrid: a connection opened or shut, or the block turned to face it); sneaking, use and hit
 * step the block up and down (a valve, a damper). Held, the grid is drawn on
 * the face looked at (client/WrenchView).
 */
public class WrenchItem extends Item {
    public WrenchItem(Properties properties) {
        super(properties);
    }

    /**
     * Before the block's own use, so a block with a screen is turned rather than opened, and sneaking
     * or not. Where the block has nothing to do for that side, the use goes on to the block as usual.
     */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Level level = context.getLevel();
        BlockPos pos = context.getClickedPos();
        BlockState state = level.getBlockState(pos);
        Player player = context.getPlayer();
        Wrenchable block = state.getBlock() instanceof Wrenchable w ? w : null;
        if (player == null || block == null && !dev.concord.block.Turning.turnable(state)) return InteractionResult.PASS;
        // The client can't tell what the server will do: it swings, and the server decides.
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (dev.concord.settlement.ClaimProtection.denied(player, level, pos)) return InteractionResult.FAIL;
        Direction side = WrenchGrid.side(pos, context.getClickedFace(), context.getClickLocation());
        // A block with nothing of its own to set for that side is turned to face it, if it faces a way.
        boolean done = player.isShiftKeyDown() ? block != null && block.step(level, pos, state, 1, player)
                : block != null && block.turn(level, pos, state, side, player) || dev.concord.block.Turning.face(level, pos, state, side, player);
        if (!done) return InteractionResult.PASS;
        level.playSound(null, pos, SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 1.6f);
        return InteractionResult.sidedSuccess(false);
    }

    /**
     * A hit while sneaking steps the block down (a valve or a damper shut a quarter) and doesn't break it.
     * Held down in creative the hit comes again every few ticks, so a short cooldown makes it one step a click.
     */
    public static void onLeftClick(net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        Player player = event.getEntity();
        ItemStack stack = event.getItemStack();
        if (!(stack.getItem() instanceof WrenchItem) || !player.isShiftKeyDown()) return;
        Level level = event.getLevel();
        BlockState state = level.getBlockState(event.getPos());
        if (!(state.getBlock() instanceof Wrenchable block)) return;
        event.setCanceled(true);
        if (level.isClientSide || event.getAction() != net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.LeftClickBlock.Action.START
                || player.getCooldowns().isOnCooldown(stack.getItem())) return;
        if (dev.concord.settlement.ClaimProtection.denied(player, level, event.getPos())) return;
        if (block.step(level, event.getPos(), state, -1, player)) {
            player.getCooldowns().addCooldown(stack.getItem(), 6);
            level.playSound(null, event.getPos(), SoundEvents.LEVER_CLICK, SoundSource.BLOCKS, 0.4f, 1.3f);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("concord.wrench.tip").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
