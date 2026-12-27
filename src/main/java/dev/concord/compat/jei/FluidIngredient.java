package dev.concord.compat.jei;

import com.mojang.serialization.Codec;
import dev.concord.Concord;
import dev.concord.client.Substances;
import dev.concord.client.ui.FluidTray;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.TooltipFlag;

import java.util.ArrayList;
import java.util.List;

/**
 * One of the mod's fluids as a JEI ingredient (the owner's ask, 2026-12-11: liquids and gases listed
 * beside the items, as GregTech's are): its id in Fluids, and for a recipe's slot the millilitres a
 * batch takes or gives (0 in the list). They're not vanilla fluids: nothing places them as blocks.
 * The things a fluid carries that are neither a fluid nor an item (ammonia, silt, smoke) are listed
 * too, under their own names, so a page can link to them (SubstanceCategory).
 */
public record FluidIngredient(String id, long millilitres) {
    public static final IIngredientType<FluidIngredient> TYPE = () -> FluidIngredient.class;
    public static final Codec<FluidIngredient> CODEC = Codec.STRING.xmap(id -> new FluidIngredient(id, 0), FluidIngredient::id);

    public static FluidIngredient of(String id) {
        return new FluidIngredient(id, 0);
    }

    /** Every one there is, as JEI lists them. */
    public static List<FluidIngredient> all() {
        return Substances.fluids().stream().map(FluidIngredient::of).toList();
    }

    public static final IIngredientHelper<FluidIngredient> HELPER = new IIngredientHelper<>() {
        @Override
        public IIngredientType<FluidIngredient> getIngredientType() {
            return TYPE;
        }

        @Override
        public String getDisplayName(FluidIngredient f) {
            return Substances.name(f.id()).getString();
        }

        @SuppressWarnings("removal")
        @Override
        public String getUniqueId(FluidIngredient f, UidContext context) {
            return "concord_fluid:" + f.id();
        }

        @Override
        public Object getUid(FluidIngredient f, UidContext context) {
            return "concord_fluid:" + f.id();
        }

        @Override
        public Object getGroupingUid(FluidIngredient f) {
            return "concord_fluid:" + f.id();
        }

        @Override
        public ResourceLocation getResourceLocation(FluidIngredient f) {
            return ResourceLocation.fromNamespaceAndPath(Concord.MODID, f.id());
        }

        @Override
        public long getAmount(FluidIngredient f) {
            return f.millilitres();
        }

        @Override
        public FluidIngredient copyWithAmount(FluidIngredient f, long amount) {
            return new FluidIngredient(f.id(), amount);
        }

        @Override
        public Iterable<Integer> getColors(FluidIngredient f) {
            return List.of(FluidTray.colour(f.id()));
        }

        @Override
        public FluidIngredient copyIngredient(FluidIngredient f) {
            return f;
        }

        @Override
        public FluidIngredient normalizeIngredient(FluidIngredient f) {
            return of(f.id());
        }

        @Override
        public String getErrorInfo(FluidIngredient f) {
            return f == null ? "null" : "concord fluid " + f.id();
        }
    };

    public static final IIngredientRenderer<FluidIngredient> RENDERER = new IIngredientRenderer<>() {
        @SuppressWarnings("removal")
        @Override
        public void render(GuiGraphics g, FluidIngredient f) {
            Substances.icon(g, f.id());
        }

        /** Its name and formula: the rest is on its page (SubstanceCategory). */
        @SuppressWarnings("removal")
        @Override
        public List<Component> getTooltip(FluidIngredient f, TooltipFlag flag) {
            List<Component> out = new ArrayList<>();
            out.add(Substances.name(f.id()));
            String formula = Substances.formula(new Substances.Substance(f.id(), false));
            if (formula != null) out.add(Component.literal(formula).withStyle(ChatFormatting.YELLOW));
            if (f.millilitres() > 0) out.add(Component.literal(FluidTray.litres(f.millilitres() / 1000.0)).withStyle(ChatFormatting.GRAY));
            return out;
        }
    };
}
