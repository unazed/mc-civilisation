package dev.concord.item;

import dev.concord.settlement.Barrels;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;


/** A full barrel of one liquid (settlement/Barrels): its own good, named for what's in it. */
public class BarrelItem extends Item implements Carded {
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
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.CONTENTS, "barrel", Math.round(Barrels.kgIn(stack, fluid) / Barrels.kg(fluid) * Barrels.LITRES), Math.round(Barrels.LITRES),
                Math.round(Barrels.kgIn(stack, fluid)));
    }

    @Override
    public String cardKey() {
        return "barrel_full";
    }
}
