package dev.concord.compat.jei;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.client.ClientState;
import dev.concord.liquid.Fluids;
import dev.concord.sim.Formulas;
import dev.concord.sim.TarStill;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.process.Recipe;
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
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a thing is, as a JEI page (the owner's design, 2026-12-11): clicking a fluid, something carried
 * in one, or a mineral shows its name and formula, what it's like, and rows of the things it has to do
 * with, each a slot to click through to that thing's own page. A fuel (the fuel table's): its heat, what lights it, what's in it. A fluid: what it carries, what it
 * becomes, where it's used. A mineral or a made thing: the deposits it's found in, what it's made
 * into and from. A deposit family: its minerals, how deep and how big. Nothing a page names goes
 * unlinked (the owner's rule), and a row's slots count as uses: asking what a thing is used for
 * brings every page that names it. A mineral the colony hasn't read shows nothing but itself.
 */
public class SubstanceCategory implements IRecipeCategory<SubstanceCategory.Substance> {
    /** A page's subject: a fluid or carried thing (by FluidIngredient's id), or an item (by its full id). */
    public record Substance(String id, boolean item) {
    }

    /** A row: its label (a lang key and its argument), and the things in it (FluidIngredients and ItemStacks). */
    private record Row(Component label, List<Object> things, List<String> captions) {
        Row(Component label, List<Object> things) {
            this(label, things, null);
        }

        /** What's written after a thing's slot ("5%"), or null. */
        String caption(int i) {
            return captions == null || i >= captions.size() ? null : captions.get(i);
        }
    }

    public static final RecipeType<Substance> TYPE = RecipeType.create(Concord.MODID, "substance", Substance.class);
    private static final int W = 170, H = 170, LINE = 10, ROW = 18, ACROSS = 4, ROWS = 5;
    private static final int TEXT = 0xFF404040, FORMULA = 0xFF7A5C00;
    private final IDrawable icon;

    public SubstanceCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableItemStack(new ItemStack(Items.GLASS_BOTTLE));
    }

    /** Every page: the fluids and carried things, then the minerals and every other item with a formula. */
    public static List<Substance> all() {
        List<Substance> out = new ArrayList<>();
        for (FluidIngredient f : FluidIngredient.all()) out.add(new Substance(f.id(), false));
        Set<String> items = new LinkedHashSet<>();
        for (String m : ConcordRegistry.MINERAL_IDS) items.add(Concord.MODID + ":" + m);
        for (String c : ConcordRegistry.CRUSHED_IDS) items.add(Concord.MODID + ":" + c);
        List<String> rest = new ArrayList<>(Formulas.items());
        java.util.Collections.sort(rest);
        items.addAll(rest);
        items.addAll(dev.concord.settlement.Fuels.listed());
        for (String id : items) if (BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse(id))) out.add(new Substance(id, true));
        return out;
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

    private static boolean read(Substance s) {
        return !s.item() || ClientState.formulaRead(ResourceLocation.parse(s.id()));
    }

    private static Item item(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? null : BuiltInRegistries.ITEM.get(at);
    }

    /** Something carried, as the thing to click: the fluid of that name, else the item, else itself (ammonia, silt). */
    private static Object carried(String what) {
        if (Fluids.get(what) != null) return FluidIngredient.of(what);
        Item i = item(Concord.MODID + ":" + what);
        return i != null ? new ItemStack(i) : FluidIngredient.of(what);
    }

    /** The deposit family a page is about, or null. */
    private static dev.concord.world.Family family(Substance s) {
        String id = s.item() ? null : FluidIngredient.of(s.id()).familyId();
        if (id == null) return null;
        for (dev.concord.world.Family f : dev.concord.settlement.Deposits.families()) if (f.id().equals(id)) return f;
        return null;
    }

    private static Component label(String key, Object... args) {
        return Component.translatable("concord.jei.substance." + key, args);
    }

    /** A recipe's stack as the things it can be (a tag as any of its items). */
    private static List<ItemStack> stacks(Recipe.Stack s) {
        if (s.item().startsWith("#")) {
            List<ItemStack> out = new ArrayList<>();
            BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, ResourceLocation.parse(s.item().substring(1))))
                    .forEach(h -> out.add(new ItemStack(h.value())));
            return out;
        }
        Item i = item(s.item());
        return i == null ? List.of() : List.of(new ItemStack(i));
    }

    private static Component machine(String id) {
        Item i = item(id);
        return i == null ? Component.literal(id) : i.getDescription();
    }

    /** The rows of a page, the most telling first (a page shows so many). */
    private static List<Row> rows(Substance s) {
        List<Row> out = new ArrayList<>();
        List<Recipe> recipes = dev.concord.settlement.Processes.all();
        if (s.id().equals("volatiles")) {
            out.add(new Row(label("of_coal"), List.of(FluidIngredient.of("coal_gas"))));
            out.add(new Row(label("of_wood"), List.of(FluidIngredient.of("wood_gas"))));
        }
        if (s.id().equals("wood_gas")) out.add(new Row(label("part_of"), List.of(FluidIngredient.of("volatiles"))));
        dev.concord.world.Family family = family(s);
        if (family != null) {
            if (item(family.main()) != null) out.add(new Row(label("chiefly"), List.of(new ItemStack(item(family.main())))));
            List<Object> with = new ArrayList<>();
            List<String> shares = new ArrayList<>();
            family.companions().forEach((m, share) -> {
                if (item(m) == null) return;
                with.add(new ItemStack(item(m)));
                shares.add(percent(share) + "%");
            });
            if (!with.isEmpty()) out.add(new Row(label("with"), with, shares));
        }
        if (s.item()) {
            List<Object> found = new ArrayList<>();
            for (String id : dev.concord.settlement.Mines.familiesOf(s.id())) found.add(FluidIngredient.family(id));
            if (!found.isEmpty()) out.add(new Row(label("found_in"), found));
        }
        // A fuel: what's in it and what it leaves, each with its share, and the air it burns in.
        dev.concord.sim.flows.Fuel fuel = s.item() && item(s.id()) != null ? dev.concord.settlement.Fuels.listed(item(s.id())) : null;
        if (fuel != null) {
            List<Object> holds = new ArrayList<>();
            List<String> shares = new ArrayList<>();
            if (fuel.moisture() > 0) {
                holds.add(FluidIngredient.of("water"));
                shares.add(percent(fuel.moisture()) + "%");
            }
            if (fuel.volatiles() > 0) {
                holds.add(FluidIngredient.of("volatiles"));
                shares.add(percent(fuel.volatiles()) + "%");
            }
            Item sulphur = item(Concord.MODID + ":sulfur"), ash = item(Concord.MODID + ":ash");
            if (fuel.sulphur() > 0 && sulphur != null) {
                holds.add(new ItemStack(sulphur));
                shares.add(percent(fuel.sulphur()) + "%");
            }
            if (!holds.isEmpty()) out.add(new Row(label("holds"), holds, shares));
            if (fuel.ash() > 0 && ash != null) out.add(new Row(label("leaves"), List.of(new ItemStack(ash)), List.of(percent(fuel.ash()) + "%")));
            out.add(new Row(label("burns_in"), List.of(FluidIngredient.of("air")), List.of(label("air_a_kg", figure(fuel.airPerKg())).getString())));
        }
        if (!s.item()) {
            Fluid f = Fluids.get(s.id());
            if (f != null && !f.carries().isEmpty()) {
                List<Object> things = new ArrayList<>();
                for (String c : f.carries()) things.add(carried(c));
                out.add(new Row(label("carries"), things));
            }
            // The one liquid whose vapour is piped, so the one pair of entries a change of state joins: where, and at what pressure.
            String boils = label("at_one_atm", Math.round(Fluid.WATER.boilsK() - 273.15)).getString();
            if (s.id().equals("water")) out.add(new Row(label("boils_to"), List.of(FluidIngredient.of("steam")), List.of(boils)));
            if (s.id().equals("steam")) out.add(new Row(label("condenses_to"), List.of(FluidIngredient.of("water")), List.of(boils)));
            if (s.id().equals("tar")) {
                List<Object> cuts = new ArrayList<>();
                for (String c : TarStill.CUTS) cuts.add(FluidIngredient.of(c));
                cuts.add(new ItemStack(ConcordRegistry.PITCH.get()));
                out.add(new Row(label("distils_to"), cuts));
            }
            if (TarStill.CUTS.contains(s.id())) out.add(new Row(label("distilled_from"), List.of(FluidIngredient.of("tar"))));
            Set<String> used = new LinkedHashSet<>(), given = new LinkedHashSet<>();
            for (Recipe r : recipes) {
                for (Recipe.Liquid l : r.fluids()) if (l.fluid().equals(s.id())) used.add(r.machine());
                for (Recipe.Outflow o : r.fluidsOut()) if (o.fluid().equals(s.id()) || o.carries().containsKey(s.id())) given.add(r.machine());
            }
            if (!used.isEmpty()) out.add(new Row(label("used_at"), machines(used)));
            if (!given.isEmpty()) out.add(new Row(label("given_off_at"), machines(given)));
        }
        // Carried in: the fluids that can hold it (salt the item, ammonia, silt).
        String path = s.item() ? (s.id().startsWith(Concord.MODID + ":") ? s.id().substring(Concord.MODID.length() + 1) : "") : s.id();
        List<Object> in = new ArrayList<>();
        for (FluidIngredient f : FluidIngredient.all()) {
            Fluid fl = Fluids.get(f.id());
            if (fl != null && !f.id().equals(path) && fl.carries().contains(path)) in.add(f);
        }
        if (!in.isEmpty()) out.add(new Row(label("carried_in"), in));
        if (s.item()) {
            // Made into and made from, a row a machine (a hand recipe and its powered twin are one).
            Map<String, Set<Item>> into = new LinkedHashMap<>(), from = new LinkedHashMap<>();
            for (Recipe r : recipes) {
                boolean takes = r.inputs().stream().anyMatch(st -> st.item().equals(s.id())), gives = r.outputs().stream().anyMatch(st -> st.item().equals(s.id()));
                if (takes) for (Recipe.Stack o : r.outputs()) for (ItemStack st : stacks(o)) into.computeIfAbsent(r.machine(), k -> new LinkedHashSet<>()).add(st.getItem());
                if (gives) for (Recipe.Stack i : r.inputs()) for (ItemStack st : stacks(i)) from.computeIfAbsent(r.machine(), k -> new LinkedHashSet<>()).add(st.getItem());
            }
            into.forEach((m, items) -> out.add(new Row(label("at_gives", machine(m)), new ArrayList<>(items.stream().map(ItemStack::new).toList()))));
            from.forEach((m, items) -> {
                if (!items.isEmpty()) out.add(new Row(label("at_from", machine(m)), new ArrayList<>(items.stream().map(ItemStack::new).toList())));
            });
        }
        return out.size() > ROWS ? out.subList(0, ROWS) : out;
    }

    private static List<Object> machines(Set<String> ids) {
        List<Object> out = new ArrayList<>();
        for (String id : ids) {
            Item i = item(id);
            if (i != null) out.add(new ItemStack(i));
        }
        return out;
    }

    /** What it's like, a line each: a fluid's state and weight, where it boils and freezes, its heat and thickness; a mineral's deposits. */
    private static List<Component> lines(Substance s) {
        List<Component> out = new ArrayList<>();
        dev.concord.world.Family family = family(s);
        if (family != null) {
            out.add(label("family_depth", family.depth()[0], family.depth()[1]));
            out.add(label("family_size", Component.translatable("concord.jei.substance.shape." + family.shape().name().toLowerCase(Locale.ROOT)),
                    figure(family.size()[0]), figure(family.size()[1])));
            return out;
        }
        if (!s.item()) {
            Fluid f = Fluids.get(s.id());
            if (f == null) return out;
            out.add(Component.translatable(f.gas() ? "concord.jei.fluid.gas" : "concord.jei.fluid.liquid", figure(f.density(Fluid.ATMOSPHERE, Fluid.AMBIENT))));
            if (!Double.isNaN(f.boilsK()) && !Double.isNaN(f.freezesK())) {
                out.add(label("boils_freezes", Math.round(f.boilsK() - 273.15), Math.round(f.freezesK() - 273.15)));
            }
            out.add(label("heat_viscosity", figure(f.specificHeat() / 1000), figure(f.viscosity() * 1000)));
            return out;
        }
        // A fuel: what it gives burning, what it takes to light and burn, what's in it.
        Item it = item(s.id());
        dev.concord.sim.flows.Fuel fuel = it == null ? null : dev.concord.settlement.Fuels.listed(it);
        if (fuel != null) {
            out.add(label("fuel_heat", figure(fuel.mjPerKg()), figure(fuel.mass()), figure(fuel.mjPerKg() * fuel.mass())));
            out.add(label("fuel_lights", Math.round(fuel.ignitionC())));
        }
        return out;
    }

    private static String percent(double share) {
        return figure(share * 100);
    }

    static String figure(double v) {
        if (v == 0) return "0";
        if (v >= 100) return String.valueOf(Math.round(v));
        return new java.math.BigDecimal(v).round(new java.math.MathContext(3)).stripTrailingZeros().toPlainString();
    }

    /** Where a page's slots start: past its widest label, leaving room for so many slots (a longer label is cut). */
    private static int slotsX(List<Row> rows) {
        var font = Minecraft.getInstance().font;
        int widest = 0;
        for (Row r : rows) widest = Math.max(widest, font.width(r.label()));
        return Math.min(widest + 6, W - ACROSS * 18);
    }

    private static String formula(Substance s) {
        return s.item() ? Formulas.item(s.id()) : Formulas.fluid(s.id()) != null ? Formulas.fluid(s.id()) : Formulas.carried(s.id());
    }

    /** Where the lines start: under the icon, or a line lower when the formula is too long to sit beside it under the name. */
    private static int linesTop(Substance s) {
        String f = read(s) ? formula(s) : null;
        return f != null && Minecraft.getInstance().font.width(f) > W - 23 ? 22 + LINE : 22;
    }

    /** The room a slot's caption takes after it. */
    private static int captionWidth(String caption) {
        return caption == null ? 0 : Minecraft.getInstance().font.width(caption) + 6;
    }

    private static int rowsTop(Substance s) {
        var font = Minecraft.getInstance().font;
        int y = linesTop(s);
        for (Component c : lines(s)) y += font.split(c, W - 2).size() * LINE;
        return y + 4;
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Substance s, IFocusGroup focuses) {
        // The subject, found whether the thing was clicked for its recipes or its uses.
        var subject = builder.addSlot(RecipeIngredientRole.OUTPUT, 1, 1).setStandardSlotBackground();
        var also = builder.addInvisibleIngredients(RecipeIngredientRole.INPUT);
        if (s.item()) {
            ItemStack stack = new ItemStack(item(s.id()));
            subject.addItemStack(stack);
            also.addItemStack(stack);
        } else {
            subject.addIngredient(FluidIngredient.TYPE, FluidIngredient.of(s.id()));
            also.addIngredient(FluidIngredient.TYPE, FluidIngredient.of(s.id()));
        }
        if (!read(s)) return;
        int y = rowsTop(s);
        List<Row> rows = rows(s);
        int left = slotsX(rows);
        for (Row row : rows) {
            int x = left;
            for (int i = 0; i < row.things().size(); i++) {
                Object thing = row.things().get(i);
                if (x + 18 > W) break;
                var slot = builder.addSlot(RecipeIngredientRole.INPUT, x + 1, y + 1).setStandardSlotBackground();
                if (thing instanceof ItemStack stack) slot.addItemStack(stack);
                else slot.addIngredient(FluidIngredient.TYPE, (FluidIngredient) thing);
                x += 18 + captionWidth(row.caption(i));
            }
            y += ROW;
        }
    }

    @Override
    public void draw(Substance s, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
        var font = Minecraft.getInstance().font;
        Component name = s.item() ? new ItemStack(item(s.id())).getHoverName() : FluidIngredient.name(s.id());
        // The name beside the icon and the formula under it; a formula too long for that has the line below to itself.
        String formula = read(s) ? formula(s) : null;
        g.drawString(font, font.plainSubstrByWidth(name.getString(), W - 23), 22, formula == null ? 5 : 1, TEXT, false);
        if (!read(s)) return;
        int y = linesTop(s);
        if (formula != null) g.drawString(font, font.plainSubstrByWidth(formula, W - 2), y > 22 ? 1 : 22, y > 22 ? 22 : 11, FORMULA, false);
        for (Component c : lines(s)) {
            for (var part : font.split(c, W - 2)) {
                g.drawString(font, part, 1, y, TEXT, false);
                y += LINE;
            }
        }
        y += 4;
        List<Row> rows = rows(s);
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
