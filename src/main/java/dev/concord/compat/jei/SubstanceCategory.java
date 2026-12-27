package dev.concord.compat.jei;

import dev.concord.Concord;
import dev.concord.client.Substances;
import dev.concord.client.Substances.Row;
import dev.concord.client.Substances.Substance;
import mezz.jei.api.gui.builder.IRecipeLayoutBuilder;
import mezz.jei.api.gui.drawable.IDrawable;
import mezz.jei.api.gui.ingredient.IRecipeSlotsView;
import mezz.jei.api.helpers.IGuiHelper;
import mezz.jei.api.recipe.IFocusGroup;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.category.IRecipeCategory;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/**
 * What a thing is, as a JEI page (the owner's design, 2026-12-11): clicking a fluid, something carried
 * in one, or a mineral shows its name and formula, what it's like, and rows of the things it has to do
 * with, each a slot to click through to that thing's own page. A fuel (the fuel table's): its heat, what lights it, what's in it. A fluid: what it carries, what it
 * becomes, where it's used. A mineral or a made thing: the deposits it's found in, what it's made
 * into and from. A deposit family: its minerals, how deep and how big. Nothing a page names goes
 * unlinked (the owner's rule), and a row's slots count as uses: asking what a thing is used for
 * brings every page that names it. A mineral the colony hasn't read shows nothing but itself.
 * What a page says is client/Substances, which the journal's index shows too.
 */
public class SubstanceCategory implements IRecipeCategory<Substance> {
    public static final RecipeType<Substance> TYPE = RecipeType.create(Concord.MODID, "substance", Substance.class);
    private static final int W = 170, H = 170, LINE = 10, ROW = 18, ACROSS = 4, ROWS = 5;
    private static final int TEXT = 0xFF404040, FORMULA = 0xFF7A5C00;
    private final IDrawable icon;

    public SubstanceCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableItemStack(new ItemStack(Items.GLASS_BOTTLE));
    }

    @Override
    public RecipeType<Substance> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("concord.jei.substance");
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

    /** The rows there's room for. */
    private static List<Row> shown(Substance s) {
        List<Row> rows = Substances.rows(s);
        return rows.size() > ROWS ? rows.subList(0, ROWS) : rows;
    }

    /** Where a page's slots start: past its widest label, leaving room for so many slots (a longer label is cut). */
    private static int slotsX(List<Row> rows) {
        var font = Minecraft.getInstance().font;
        int widest = 0;
        for (Row r : rows) widest = Math.max(widest, font.width(r.label()));
        return Math.min(widest + 6, W - ACROSS * 18);
    }

    /** Where the lines start: under the icon, or a line lower when the formula is too long to sit beside it under the name. */
    private static int linesTop(Substance s) {
        String f = Substances.read(s) ? Substances.formula(s) : null;
        return f != null && Minecraft.getInstance().font.width(f) > W - 23 ? 22 + LINE : 22;
    }

    /** The room a slot's caption takes after it. */
    private static int captionWidth(String caption) {
        return caption == null ? 0 : Minecraft.getInstance().font.width(caption) + 6;
    }

    private static int rowsTop(Substance s) {
        var font = Minecraft.getInstance().font;
        int y = linesTop(s);
        for (Component c : Substances.lines(s)) y += font.split(c, W - 2).size() * LINE;
        return y + 4;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Substance s, IFocusGroup focuses) {
        // The subject, found whether the thing was clicked for its recipes or its uses.
        var subject = builder.addSlot(RecipeIngredientRole.OUTPUT, 1, 1).setStandardSlotBackground();
        var also = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT);
        if (s.item()) {
            ItemStack stack = new ItemStack(Substances.item(s.id()));
            subject.addItemStack(stack);
            also.addItemStack(stack);
        } else {
            subject.addIngredient(FluidIngredient.TYPE, FluidIngredient.of(s.id()));
            also.addIngredient(FluidIngredient.TYPE, FluidIngredient.of(s.id()));
        }
        if (!Substances.read(s)) return;
        int y = rowsTop(s);
        List<Row> rows = shown(s);
        int left = slotsX(rows);
        for (Row row : rows) {
            int x = left;
            for (int i = 0; i < row.things().size(); i++) {
                Object thing = row.things().get(i);
                if (x + 18 > W) break;
                var slot = builder.addSlot(RecipeIngredientRole.INPUT, x + 1, y + 1).setStandardSlotBackground();
                if (thing instanceof ItemStack stack) slot.addItemStack(stack);
                else slot.addIngredient(FluidIngredient.TYPE, FluidIngredient.of((String) thing));
                x += 18 + captionWidth(row.caption(i));
            }
            y += ROW;
        }
    }

    @Override
    public void draw(Substance s, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
        var font = Minecraft.getInstance().font;
        Component name = s.item() ? new ItemStack(Substances.item(s.id())).getHoverName() : Substances.name(s.id());
        // The name beside the icon and the formula under it; a formula too long for that has the line below to itself.
        String formula = Substances.read(s) ? Substances.formula(s) : null;
        g.drawString(font, font.plainSubstrByWidth(name.getString(), W - 23), 22, formula == null ? 5 : 1, TEXT, false);
        if (!Substances.read(s)) return;
        int y = linesTop(s);
        if (formula != null) g.drawString(font, font.plainSubstrByWidth(formula, W - 2), y > 22 ? 1 : 22, y > 22 ? 22 : 11, FORMULA, false);
        for (Component c : Substances.lines(s)) {
            for (var part : font.split(c, W - 2)) {
                g.drawString(font, part, 1, y, TEXT, false);
                y += LINE;
            }
        }
        y += 4;
        List<Row> rows = shown(s);
        int left = slotsX(rows);
        for (Row row : rows) {
            String label = font.plainSubstrByWidth(row.label().getString(), left - 4);
            g.drawString(font, label, 1, y + 5, TEXT, false);
            int x = left;
            for (int i = 0; i < row.things().size() && x + 18 <= W; i++) {
                if (row.caption(i) != null) g.drawString(font, row.caption(i), x + 20, y + 5, TEXT, false);
                x += 18 + captionWidth(row.caption(i));
            }
            y += ROW;
        }
    }
}
