package dev.concord.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The pressure gauge (slice 3 of heat). Held, it shows a flue's pressure and flow, a firebox's
 * draught, or the smoke in the air, above the hotbar (Flues); used on a flue or a firebox with one,
 * it opens its readings and chart.
 */
public class PressureGaugeItem extends Item {
    public PressureGaugeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (context.getLevel() instanceof ServerLevel level) {
            if (!dev.concord.heat.Flues.reads(level, context.getClickedPos())) return InteractionResult.PASS;
            if (context.getPlayer() instanceof ServerPlayer player) dev.concord.heat.Flues.sendReading(player, level, context.getClickedPos(), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }
}
