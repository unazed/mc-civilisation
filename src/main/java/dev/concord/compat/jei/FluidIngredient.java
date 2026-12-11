package dev.concord.compat.jei;

import com.mojang.serialization.Codec;
import dev.concord.Concord;
import dev.concord.client.ui.FluidTray;
import dev.concord.liquid.Fluids;
import dev.concord.sim.flows.Fluid;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientRenderer;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.subtypes.UidContext;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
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

    /** Every fluid there is: the liquids, then the gases, by name. */
    public static List<FluidIngredient> all() {
        List<FluidIngredient> out = new ArrayList<>();
        for (String id : Fluids.liquids()) out.add(of(id));
        List<String> gases = new ArrayList<>();
        for (String id : Fluids.ids()) if (Fluids.get(id).gas()) gases.add(id);
        java.util.Collections.sort(gases);
        for (String id : gases) out.add(of(id));
        java.util.Set<String> carried = new java.util.TreeSet<>();
        for (String id : Fluids.ids()) carried.addAll(Fluids.get(id).carries());
        for (String c : carried) {
            if (Fluids.get(c) == null && !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(
                    ResourceLocation.fromNamespaceAndPath(Concord.MODID, c))) out.add(of(c));
        }
        out.add(of("volatiles")); // what heat drives off a fuel: a fuel's page links it
        out.add(of("wood_gas")); // wood's volatiles: nothing pipes it, a kiln burns its own
        for (dev.concord.world.Family f : dev.concord.settlement.Deposits.families()) out.add(family(f.id()));
        return out;
    }

    /** A deposit family as an entry, so a mineral's page can link where it's found. */
    public static FluidIngredient family(String familyId) {
        return of("family/" + familyId.replace(':', '/'));
    }

    /** The deposit family an entry is ("concord:banded_iron"), or null. */
    public String familyId() {
        if (!id.startsWith("family/")) return null;
        String rest = id.substring("family/".length());
        int cut = rest.indexOf('/');
        return cut < 0 ? rest : rest.substring(0, cut) + ":" + rest.substring(cut + 1);
    }

    private static boolean cloud(String id) {
        return id.equals("ammonia") || id.equals("volatiles") || id.equals("wood_gas");
    }

    public static Component name(String id) {
        if (id.startsWith("family/")) {
            String fk = "concord.family." + id.substring("family/".length()).replace('/', '.');
            return I18n.exists(fk) ? Component.translatable(fk) : Component.literal(id);
        }
        String key = "concord.fluid." + id;
        if (I18n.exists(key)) return Component.translatable(key);
        String carried = "concord.carried." + id;
        if (!I18n.exists(carried)) return Component.literal(id);
        String n = I18n.get(carried);
        return Component.literal(n.isEmpty() ? n : n.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + n.substring(1));
    }

    public static final IIngredientHelper<FluidIngredient> HELPER = new IIngredientHelper<>() {
        @Override
        public IIngredientType<FluidIngredient> getIngredientType() {
            return TYPE;
        }

        @Override
        public String getDisplayName(FluidIngredient f) {
            return name(f.id()).getString();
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
        /** A liquid is a full square of its colour with a lit surface; a gas is the same colour as a loose cloud. */
        @SuppressWarnings("removal")
        @Override
        public void render(GuiGraphics g, FluidIngredient f) {
            int c = FluidTray.colour(f.id());
            Fluid fluid = Fluids.get(f.id());
            if (f.id().startsWith("family/")) {
                // A deposit family: ground in beds, a seam through it.
                g.fill(1, 1, 15, 15, 0xFF7A7A7A);
                g.fill(1, 1, 15, 4, 0xFF6B8E4E);
                g.fill(1, 4, 15, 6, 0xFF8B6B47);
                g.fill(1, 9, 15, 11, 0xFF5A5A5A);
                int h = f.id().hashCode();
                int seam = 0xFF000000 | (0x808080 | h & 0x7F7F7F);
                g.fill(3, 11, 9, 13, seam);
                g.fill(8, 12, 13, 14, seam);
            } else if (fluid == null && !cloud(f.id())) {
                // Something solid carried (silt, smoke): the gases' cloud, thinner, as grains hanging in it.
                for (int y = 1; y < 15; y++) {
                    for (int x = 1; x < 15; x++) {
                        int dx = 2 * x - 15, dy = 2 * y - 15;
                        if (dx * dx + dy * dy <= 196 && (x + 2 * y) % 4 == 0) g.fill(x, y, x + 1, y + 1, c);
                    }
                }
            } else if (fluid == null || fluid.gas()) {
                for (int y = 1; y < 15; y++) {
                    for (int x = 1; x < 15; x++) {
                        int dx = 2 * x - 15, dy = 2 * y - 15;
                        if (dx * dx + dy * dy <= 196 && (x + y) % 2 == 0) g.fill(x, y, x + 1, y + 1, c);
                    }
                }
            } else {
                g.fill(1, 3, 15, 15, c);
                g.fill(1, 3, 15, 4, lit(c, 70));
                g.fill(1, 4, 2, 15, lit(c, 30));
                g.fill(14, 4, 15, 15, lit(c, -40));
                g.fill(1, 14, 15, 15, lit(c, -40));
            }
        }

        private static int lit(int argb, int by) {
            int r = Math.clamp((argb >> 16 & 0xFF) + by, 0, 255), gr = Math.clamp((argb >> 8 & 0xFF) + by, 0, 255), b = Math.clamp((argb & 0xFF) + by, 0, 255);
            return 0xFF000000 | r << 16 | gr << 8 | b;
        }

        /** Its name and formula: the rest is on its page (SubstanceCategory). */
        @SuppressWarnings("removal")
        @Override
        public List<Component> getTooltip(FluidIngredient f, TooltipFlag flag) {
            List<Component> out = new ArrayList<>();
            out.add(name(f.id()));
            String formula = dev.concord.sim.Formulas.fluid(f.id()) != null ? dev.concord.sim.Formulas.fluid(f.id()) : dev.concord.sim.Formulas.carried(f.id());
            if (formula != null) out.add(Component.literal(formula).withStyle(ChatFormatting.YELLOW));
            if (f.millilitres() > 0) out.add(Component.literal(FluidTray.litres(f.millilitres() / 1000.0)).withStyle(ChatFormatting.GRAY));
            return out;
        }
    };
}
