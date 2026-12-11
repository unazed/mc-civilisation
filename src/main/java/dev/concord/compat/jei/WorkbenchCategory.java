package dev.concord.compat.jei;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.settlement.Construction;
import dev.concord.sim.Techs;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;

import java.util.List;

/**
 * What the Workbench makes, as JEI recipes (the owner's ask, 2026-12-11: the journal's item links had
 * nowhere to go for things no crafting grid makes). One page a recipe of Construction.RECIPES: its
 * materials (a tag as any of its items), what's made and how many, and the tech it waits on.
 */
public class WorkbenchCategory implements IRecipeCategory<Construction.Recipe> {
    public static final RecipeType<Construction.Recipe> TYPE = RecipeType.create(Concord.MODID, "workbench", Construction.Recipe.class);
    private static final int W = 124, H = 52, ACROSS = 3;
    private final IDrawable icon;

    public WorkbenchCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableItemStack(new ItemStack(ConcordRegistry.WORKBENCH_ITEM.get()));
    }

    @Override
    public RecipeType<Construction.Recipe> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("block.concord.workbench");
    }

    @Override
    public int getWidth() {
        return W;
    }

    @Override
    public int getHeight() {
        return H;
    }

    @Override
    public IDrawable getIcon() {
        return icon;
    }

    private static Ingredient of(Construction.Cost c) {
        if (c.what().startsWith("#")) return Ingredient.of(TagKey.create(Registries.ITEM, ResourceLocation.parse(c.what().substring(1))));
        return Ingredient.of(BuiltInRegistries.ITEM.get(ResourceLocation.parse(c.what())));
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Construction.Recipe recipe, IFocusGroup focuses) {
        List<Construction.Cost> costs = recipe.costs();
        for (int i = 0; i < costs.size(); i++) {
            Construction.Cost c = costs.get(i);
            var slot = builder.addInputSlot(1 + (i % ACROSS) * 18, 1 + (i / ACROSS) * 18).setStandardSlotBackground();
            for (ItemStack s : of(c).getItems()) slot.addItemStack(s.copyWithCount(c.count()));
        }
        builder.addOutputSlot(W - 21, 10).setOutputSlotBackground()
                .addItemStack(new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(recipe.block())), recipe.count()));
    }

    @Override
    public void draw(Construction.Recipe recipe, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
        var font = Minecraft.getInstance().font;
        g.drawString(font, "→", W - 40, 14, 0xFF606060, false);
        Techs.unlocking(recipe.block()).ifPresent(t -> g.drawString(font,
                Component.translatable("concord.journal.locked", Component.translatable("concord.tech." + t.id())).withStyle(net.minecraft.ChatFormatting.BOLD), 1, H - 10, 0xFF404040, false));
    }
}
