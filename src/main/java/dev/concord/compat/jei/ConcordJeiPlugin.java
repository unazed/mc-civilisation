package dev.concord.compat.jei;

import dev.concord.Concord;
import dev.concord.client.StockpileScreen;
import mezz.jei.api.IModPlugin;
import mezz.jei.api.JeiPlugin;
import mezz.jei.api.gui.handlers.IGhostIngredientHandler;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.registration.IGuiHandlerRegistration;
import net.minecraft.client.renderer.Rect2i;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JEI support: drag an item from JEI onto a free container in the stockpile screen to assign
 * that container to it; and the structures as pages (StructureCategory). Only loaded by JEI, so
 * Concord runs fine without it.
 */
@JeiPlugin
public class ConcordJeiPlugin implements IModPlugin {

    @Override
    public ResourceLocation getPluginUid() {
        return ResourceLocation.fromNamespaceAndPath(Concord.MODID, "jei");
    }

    /** The mod's liquids and gases, listed beside the items (FluidIngredient). */
    @Override
    public void registerIngredients(mezz.jei.api.registration.IModIngredientRegistration registration) {
        registration.register(FluidIngredient.TYPE, FluidIngredient.all(), FluidIngredient.HELPER, FluidIngredient.RENDERER, FluidIngredient.CODEC);
    }

    @Override
    public void registerCategories(mezz.jei.api.registration.IRecipeCategoryRegistration registration) {
        registration.addRecipeCategories(new StructureCategory(registration.getJeiHelpers().getGuiHelper()),
                new WorkbenchCategory(registration.getJeiHelpers().getGuiHelper()));
    }

    @Override
    public void registerRecipes(mezz.jei.api.registration.IRecipeRegistration registration) {
        registration.addRecipes(StructureCategory.TYPE, dev.concord.structure.Examples.all());
        registration.addRecipes(WorkbenchCategory.TYPE, dev.concord.settlement.Construction.RECIPES);
        // Where each fluid comes from and what it's for: JEI's own information page.
        for (FluidIngredient f : FluidIngredient.all()) {
            String key = "concord.jei.fluid.info." + f.id();
            if (net.minecraft.client.resources.language.I18n.exists(key)) {
                registration.addIngredientInfo(f, FluidIngredient.TYPE, net.minecraft.network.chat.Component.translatable(key));
            }
        }
    }

    @Override
    public void registerRecipeCatalysts(mezz.jei.api.registration.IRecipeCatalystRegistration registration) {
        registration.addRecipeCatalyst(new ItemStack(dev.concord.ConcordRegistry.WORKBENCH_ITEM.get()), WorkbenchCategory.TYPE);
    }

    @Override
    public void onRuntimeAvailable(mezz.jei.api.runtime.IJeiRuntime runtime) {
        StructureCategory.runtime = runtime;
    }

    @Override
    public void onRuntimeUnavailable() {
        StructureCategory.runtime = null;
    }

    @Override
    public void registerGuiHandlers(IGuiHandlerRegistration registration) {
        registration.addGhostIngredientHandler(StockpileScreen.class, new IGhostIngredientHandler<>() {
            @Override
            public <I> List<Target<I>> getTargetsTyped(StockpileScreen screen, ITypedIngredient<I> ingredient, boolean doStart) {
                Optional<ItemStack> stack = ingredient.getItemStack();
                List<Target<I>> targets = new ArrayList<>();
                if (stack.isEmpty()) {
                    return targets;
                }
                for (Rect2i area : screen.freeCellAreas()) {
                    targets.add(new Target<>() {
                        @Override
                        public Rect2i getArea() {
                            return area;
                        }

                        @Override
                        public void accept(I ignored) {
                            StockpileScreen.assignGhost(stack.get());
                        }
                    });
                }
                return targets;
            }

            @Override
            public void onComplete() {
            }
        });
    }
}
