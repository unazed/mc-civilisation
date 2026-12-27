package dev.concord.item;

import net.minecraft.world.item.ItemStack;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

/**
 * The thermometer (slice 2 of heat). Held, it shows the temperature of the block aimed at, or of the air
 * where its holder stands, above the hotbar; used on a block with a temperature, it opens that block's readings and chart. (Sneak-use
 * reads pressure once there are fluids.)
 */
public class ThermometerItem extends Item implements Carded {
    public ThermometerItem(Properties properties) {
        super(properties);
    }

    /** Held: its holder's told the air round their head once a second. */
    @Override
    public void inventoryTick(net.minecraft.world.item.ItemStack stack, net.minecraft.world.level.Level level, net.minecraft.world.entity.Entity holder, int slot, boolean selected) {
        if (!(level instanceof ServerLevel sl) || !(holder instanceof ServerPlayer player) || holder.tickCount % 20 != 0) return;
        if (player.getMainHandItem() != stack && player.getOffhandItem() != stack) return;
        var at = net.minecraft.core.BlockPos.containing(player.getEyePosition());
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player, new dev.concord.network.AirPayload(
                (float) (dev.concord.heat.Heat.roomTemperature(sl, at) - 273.15), dev.concord.heat.Heat.indoors(sl, at)));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getLevel().getBlockEntity(context.getClickedPos()) instanceof dev.concord.heat.HeatBody)) return InteractionResult.PASS;
        if (context.getPlayer() instanceof ServerPlayer player && context.getLevel() instanceof ServerLevel level) {
            dev.concord.heat.Heat.sendReading(player, level, context.getClickedPos(), true);
        }
        return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "readings");
    }
}
