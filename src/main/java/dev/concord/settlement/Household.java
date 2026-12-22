package dev.concord.settlement;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Household things ({@code concord:market_goods}): what people live with besides food, one of each kind owned at a time
 * and another bought when it's worn out. Which of a kind (a red bed, a blue one) is all the same to them.
 */
final class Household {
    private static final TagKey<Item> GOODS = TagKey.create(Registries.ITEM, ResourceLocation.fromNamespaceAndPath("concord", "market_goods"));

    private Household() {
    }

    /** The kind of household thing it is, or null if it isn't one. */
    static String kind(ItemStack st) {
        if (!st.is(GOODS)) return null;
        if (st.is(ItemTags.BEDS)) return "bed";
        if (st.is(ItemTags.CANDLES) || st.is(Items.LANTERN)) return "light";
        if (st.getItem() instanceof ArmorItem a) return a.getEquipmentSlot().getName();
        return BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
    }

    /** How long one lasts, in days: a candle burns down, clothes wear through, a bed goes on for years. */
    static int days(ItemStack st) {
        if (st.is(ItemTags.CANDLES)) return 6;
        if (st.is(ItemTags.BEDS)) return 120;
        return st.is(Items.LANTERN) ? 60 : 30;
    }
}
