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
        return out;
    }

    public static Component name(String id) {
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
            if (fluid == null && !f.id().equals("ammonia")) {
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

        /** Its name, formula and what it's like: liquid or gas and how heavy, where it boils and freezes, its heat and thickness, what it can carry. */
        @SuppressWarnings("removal")
        @Override
        public List<Component> getTooltip(FluidIngredient f, TooltipFlag flag) {
            List<Component> out = new ArrayList<>();
            out.add(name(f.id()));
            String formula = dev.concord.sim.Formulas.fluid(f.id()) != null ? dev.concord.sim.Formulas.fluid(f.id()) : dev.concord.sim.Formulas.carried(f.id());
            if (formula != null) out.add(Component.literal(formula).withStyle(ChatFormatting.YELLOW));
            Fluid fluid = Fluids.get(f.id());
            if (f.millilitres() > 0) out.add(Component.literal(FluidTray.litres(f.millilitres() / 1000.0)).withStyle(ChatFormatting.GRAY));
            if (fluid == null) return out;
            out.add(grey(fluid.gas() ? "concord.jei.fluid.gas" : "concord.jei.fluid.liquid",
                    figure(fluid.density(Fluid.ATMOSPHERE, Fluid.AMBIENT))));
            if (!Double.isNaN(fluid.boilsK())) out.add(grey("concord.jei.fluid.boils", Math.round(fluid.boilsK() - 273.15)));
            if (!Double.isNaN(fluid.freezesK())) out.add(grey("concord.jei.fluid.freezes", Math.round(fluid.freezesK() - 273.15)));
            out.add(grey("concord.jei.fluid.heat", figure(fluid.specificHeat() / 1000)));
            out.add(grey("concord.jei.fluid.viscosity", figure(fluid.viscosity() * 1000)));
            if (!fluid.carries().isEmpty()) {
                List<String> names = new ArrayList<>();
                for (String c : fluid.carries()) {
                    String n = I18n.exists("concord.carried." + c) ? I18n.get("concord.carried." + c) : c, cf = dev.concord.sim.Formulas.carried(c);
                    names.add(cf == null ? n : n + " (" + cf + ")");
                }
                out.add(grey("concord.jei.fluid.carries", String.join(", ", names)));
            }
            return out;
        }

        private static Component grey(String key, Object... args) {
            return Component.translatable(key, args).withStyle(ChatFormatting.GRAY);
        }

        /** A number to three figures or so: 1000, 1.23, 0.018. */
        private static String figure(double v) {
            if (v >= 100) return String.valueOf(Math.round(v));
            return new java.math.BigDecimal(v).round(new java.math.MathContext(3)).stripTrailingZeros().toPlainString();
        }
    };
}
