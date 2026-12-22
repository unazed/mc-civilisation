package dev.concord.settlement;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Household things ({@code concord:market_goods}): what people have of their own besides food, clothes so far, one of each
 * kind at a time and another bought when it's worn out. Never what stands in a room (a bed, a light): the chief places those.
 */
final class Household {
    private static final TagKey<Item> GOODS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "market_goods"));

    private Household() {
    }

    /** The kind of household thing it is, or null if it isn't one. */
    static String kind(ItemStack st) {
        if (!st.is(GOODS)) return null;
        if (st.getItem() instanceof ArmorItem a) return a.getEquipmentSlot().getName();
        return BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    /** How long one lasts, in days: clothes wear through. */
    static int days(ItemStack st) {
        return 30;
    }
}
