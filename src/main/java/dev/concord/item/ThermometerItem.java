package dev.concord.item;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The thermometer (slice 2 of heat). Held, it shows the temperature of the block aimed at above the
 * hotbar; used on a block with a temperature, it opens that block's readings and chart. (Sneak-use
 * reads pressure once there are fluids.)
 */
public class ThermometerItem extends Item {
    public ThermometerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof dev.concord.heat.HeatBody)) return InteractionResult.PASS;
        if (context.getPlayer() instanceof ServerPlayer player && context.getLevel() instanceof ServerLevel level) {
            dev.concord.heat.Heat.sendReading(player, level, context.getClickedPos(), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }
}
