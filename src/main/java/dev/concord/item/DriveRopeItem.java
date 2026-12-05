package dev.concord.item;

import dev.concord.power.PulleyBlock;
import dev.concord.power.Ropes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;

import java.util.List;

/**
 * Drive rope: used on a rope pulley, then on another lined up with it, it strings a rope between
 * them (taking as many as the span needs); used sneaking on a strung pulley, it takes the rope down.
 * See {@link Ropes}.
 */
public class DriveRopeItem extends Item {
    public DriveRopeItem(Properties properties) {
        super(properties);
    }

    /** Before the block's own use, sneaking or not. */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        var player = context.getPlayer();
        if (player == null || !(context.getLevel().getBlockState(context.getClickedPos()).getBlock() instanceof PulleyBlock)) {
            return InteractionResult.PASS;
        }
        if (!(context.getLevel() instanceof ServerLevel level)) return InteractionResult.SUCCESS;
        if (dev.concord.settlement.ClaimProtection.denied(player, level, context.getClickedPos())) return InteractionResult.FAIL;
        boolean done = player.isShiftKeyDown() ? Ropes.unstring(level, context.getClickedPos(), player)
                : Ropes.use(level, context.getClickedPos(), player);
        return done ? InteractionResult.sidedSuccess(false) : InteractionResult.PASS;
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("concord.rope.item_tip").withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
