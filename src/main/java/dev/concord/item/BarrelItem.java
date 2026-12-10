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
        boolean part = Barrels.kgIn(stack, fluid) < Barrels.kg(fluid) - 0.01;
        return Component.translatable(part ? "item.concord.part_barrel" : "item.concord.full_barrel", Component.translatable("concord.fluid." + fluid));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        double kg = Barrels.kgIn(stack, fluid), full = Barrels.kg(fluid);
        if (kg < full - 0.01) {
            tooltip.add(Component.translatable("item.concord.part_barrel.tip", Math.round(kg / full * Barrels.LITRES), Math.round(Barrels.LITRES),
                    Math.round(kg)).withStyle(ChatFormatting.GRAY));
        } else {
            tooltip.add(Component.translatable("item.concord.full_barrel.tip", Math.round(Barrels.LITRES), Math.round(full)).withStyle(ChatFormatting.GRAY));
        }
    }
}
