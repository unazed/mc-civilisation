package dev.concord.item;

import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The pressure gauge (slice 3 of heat). Held, it shows a flue's pressure and flow, a firebox's
 * draught, or the smoke in the air, above the hotbar (Flues); used on a flue or a firebox with one,
 * it opens its readings and chart. Held, it also shows the flue view (every flue around, coloured by
 * pressure, flow, temperature or smoke; sneak and hit to change which); sneak and use to pin it.
 */
public class PressureGaugeItem extends Item implements Carded {
    public PressureGaugeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getPlayer() != null && context.getPlayer().isShiftKeyDown()) {
            if (context.getPlayer() instanceof ServerPlayer sp) pin(sp);
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if (context.getLevel() instanceof ServerLevel level) {
            if (!dev.concord.heat.Flues.reads(level, context.getClickedPos())) return InteractionResult.PASS;
            if (context.getPlayer() instanceof ServerPlayer player) dev.concord.heat.Flues.sendReading(player, level, context.getClickedPos(), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> use(net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
        net.minecraft.world.item.ItemStack stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) return net.minecraft.world.InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer sp) pin(sp);
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /** The flue view stays up with the gauge put away, until done again. */
    private static void pin(ServerPlayer player) {
        boolean on = dev.concord.heat.Flues.togglePin(player);
        player.displayClientMessage(net.minecraft.network.chat.Component.translatable(on ? "concord.gauge.pinned" : "concord.gauge.unpinned"), true);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "readings").does(Card.Button.SNEAK_USE, "pin").does(Card.Button.SNEAK_HIT, "cycle");
    }
}
