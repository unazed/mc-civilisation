package dev.concord.compat.jei;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.world.item.ItemStack;

/** JEI opened from the mod's own screens (the journal's item links). Only touched when JEI is loaded. */
public final class JeiLinks {
    private JeiLinks() {
    }

    /** Opens JEI on how an item's made; false when JEI isn't up yet. */
    public static boolean recipe(ItemStack stack) {
        var runtime = StructureCategory.runtime;
        if (runtime == null || stack.isEmpty()) return false;
        runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack));
        return true;
    }
}
