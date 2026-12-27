package dev.concord.compat.jei;

import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.recipe.RecipeIngredientRole;
import net.minecraft.world.item.ItemStack;

/** JEI opened from the mod's own screens (the journal's item links). Only touched when JEI is loaded. */
public final class JeiLinks {
    private JeiLinks() {
    }

    /** The item under the mouse in JEI's own list, or null. */
    public static ItemStack hovered() {
        var runtime = StructureCategory.runtime;
        return runtime == null ? null : runtime.getIngredientListOverlay().getIngredientUnderMouse(VanillaTypes.ITEM_STACK);
    }

    /** Whether JEI's search is being typed in. */
    public static boolean typing() {
        var runtime = StructureCategory.runtime;
        return runtime != null && runtime.getIngredientListOverlay().hasKeyboardFocus();
    }

    /** Whether anything in JEI makes an item. */
    public static boolean made(ItemStack stack) {
        var runtime = StructureCategory.runtime;
        if (runtime == null || stack.isEmpty()) return false;
        var focus = runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack);
        return runtime.getRecipeManager().createRecipeCategoryLookup().limitFocus(java.util.List.of(focus)).get().findAny().isPresent();
    }

    /** Opens JEI on how an item's made; false when JEI isn't up yet. */
    public static boolean recipe(ItemStack stack) {
        var runtime = StructureCategory.runtime;
        if (runtime == null || stack.isEmpty()) return false;
        runtime.getRecipesGui().show(runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, VanillaTypes.ITEM_STACK, stack));
        return true;
    }

    /** The liquid or gas under the mouse in JEI's own list, by its id, or null. */
    public static String hoveredFluid() {
        var runtime = StructureCategory.runtime;
        FluidIngredient f = runtime == null ? null : runtime.getIngredientListOverlay().getIngredientUnderMouse(FluidIngredient.TYPE);
        return f == null ? null : f.id();
    }

    private static mezz.jei.api.recipe.IFocus<FluidIngredient> making(String fluid) {
        return StructureCategory.runtime.getJeiHelpers().getFocusFactory().createFocus(RecipeIngredientRole.OUTPUT, FluidIngredient.TYPE, FluidIngredient.of(fluid));
    }

    private static java.util.List<MachineCategory.Page> makers(String fluid) {
        return StructureCategory.runtime.getRecipeManager().createRecipeLookup(MachineCategory.TYPE).limitFocus(java.util.List.of(making(fluid))).get().toList();
    }

    /** Whether any machine makes a liquid or gas. */
    public static boolean made(String fluid) {
        return StructureCategory.runtime != null && !makers(fluid).isEmpty();
    }

    /** Opens JEI on the machines that make a liquid or gas. */
    public static void recipe(String fluid) {
        var runtime = StructureCategory.runtime;
        if (runtime == null) return;
        runtime.getRecipesGui().showRecipes(runtime.getRecipeManager().getRecipeCategory(MachineCategory.TYPE), makers(fluid), java.util.List.of(making(fluid)));
    }

    /** Opens JEI's own page on a substance the index has none for. */
    public static void page(String fluid) {
        if (StructureCategory.runtime != null) StructureCategory.runtime.getRecipesGui().show(making(fluid));
    }
}
