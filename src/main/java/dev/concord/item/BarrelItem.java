package dev.concord.item;

import dev.concord.settlement.Barrels;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;

import java.util.List;

/** A full barrel of one liquid (settlement/Barrels): its own good, named for what's in it. */
public class BarrelItem extends Item {
    private final String fluid;

    public BarrelItem(String fluid, Properties properties) {
        super(properties);
        this.fluid = fluid;
    }

    public String fluid() {
        return fluid;
    }

    @Override
    public Component getName(ItemStack stack) {
        return Component.translatable("item.concord.full_barrel", Component.translatable("concord.fluid." + fluid));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.concord.full_barrel.tip", Math.round(Barrels.LITRES), Math.round(Barrels.kg(fluid)))
                .withStyle(ChatFormatting.GRAY));
    }
}
