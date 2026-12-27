package dev.concord.client;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.client.ui.FluidTray;
import dev.concord.liquid.Fluids;
import dev.concord.sim.Coking;
import dev.concord.sim.Formulas;
import dev.concord.sim.TarStill;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.process.Recipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.resources.language.I18n;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * What a substance's page says, for JEI's (compat/jei/SubstanceCategory) and the journal's index alike: a
 * fluid's, something carried in one's, a mineral's or a deposit family's. Nothing here touches JEI, which
 * may not be there.
 */
public final class Substances {
    private Substances() {
    }

    /** A page's subject: a fluid or carried thing (by its id), or an item (by its full id). */
    public record Substance(String id, boolean item) {
    }

    /** A row: its label (a lang key and its argument), and the things in it (a fluid or carried thing by its id, an item as an ItemStack). */
    public record Row(Component label, List<Object> things, List<String> captions) {
        Row(Component label, List<Object> things) {
            this(label, things, null);
        }

        /** What's written after a thing's slot ("5%"), or null. */
        public String caption(int i) {
            return captions == null || i >= captions.size() ? null : captions.get(i);
        }
    }

    /** Every page: the fluids and carried things, then the minerals and every other item with a formula. */
    public static List<Substance> all() {
        List<Substance> out = new ArrayList<>();
        for (String id : fluids()) out.add(new Substance(id, false));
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

    public static boolean read(Substance s) {
        return !s.item() || ClientState.formulaRead(ResourceLocation.parse(s.id()));
    }

    public static Item item(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? null : BuiltInRegistries.ITEM.get(at);
    }

    /** Something carried, as the thing to click: the fluid of that name, else the item, else itself (ammonia, silt). */
    private static Object carried(String what) {
        if (Fluids.get(what) != null) return what;
        Item i = item(Concord.MODID + ":" + what);
        return i != null ? new ItemStack(i) : what;
    }

    /** The deposit family a page is about, or null. */
    private static dev.concord.world.Family family(Substance s) {
        String id = s.item() ? null : familyId(s.id());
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

    /** The rows of a page, the most telling first (JEI's page has room for so many). */
    public static List<Row> rows(Substance s) {
        List<Row> out = new ArrayList<>();
        List<Recipe> recipes = dev.concord.settlement.Processes.all();
        if (s.id().equals("volatiles")) {
            out.add(new Row(label("of_coal"), List.of("coal_gas")));
            out.add(new Row(label("of_wood"), List.of("wood_gas")));
        }
        if (s.id().equals("wood_gas")) out.add(new Row(label("part_of"), List.of("volatiles")));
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
            for (String id : dev.concord.settlement.Mines.familiesOf(s.id())) found.add(family(id));
            if (!found.isEmpty()) out.add(new Row(label("found_in"), found));
        }
        // A fuel: what's in it and what it leaves, each with its share, and the air it burns in.
        dev.concord.sim.flows.Fuel fuel = s.item() && item(s.id()) != null ? dev.concord.settlement.Fuels.listed(item(s.id())) : null;
        if (fuel != null) {
            List<Object> holds = new ArrayList<>();
            List<String> shares = new ArrayList<>();
            if (fuel.moisture() > 0) {
                holds.add("water");
                shares.add(percent(fuel.moisture()) + "%");
            }
            if (fuel.volatiles() > 0) {
                holds.add("volatiles");
                shares.add(percent(fuel.volatiles()) + "%");
            }
            Item sulphur = item(Concord.MODID + ":sulfur"), ash = item(Concord.MODID + ":ash");
            if (fuel.sulphur() > 0 && sulphur != null) {
                holds.add(new ItemStack(sulphur));
                shares.add(percent(fuel.sulphur()) + "%");
            }
            if (!holds.isEmpty()) out.add(new Row(label("holds"), holds, shares));
            if (fuel.ash() > 0 && ash != null) out.add(new Row(label("leaves"), List.of(new ItemStack(ash)), List.of(percent(fuel.ash()) + "%")));
            out.add(new Row(label("burns_in"), List.of("air"), List.of(label("air_a_kg", figure(fuel.airPerKg())).getString())));
        }
        if (!s.item()) {
            Fluid f = Fluids.get(s.id());
            if (f != null && !f.carries().isEmpty()) {
                List<Object> things = new ArrayList<>();
                for (String c : f.carries()) things.add(carried(c));
                out.add(new Row(label("carries"), things));
            }
            if (s.id().equals(Fluid.COAL_GAS.name())) out.add(new Row(label("burns_in"), List.of("air"), List.of(label("air_a_kg", figure(Coking.GAS_AIR)).getString())));
            // The one liquid whose vapour is piped, so the one pair of entries a change of state joins: where, and at what pressure.
            String boils = label("at_one_atm", Math.round(Fluid.WATER.boilsK() - 273.15)).getString();
            if (s.id().equals("water")) out.add(new Row(label("boils_to"), List.of("steam"), List.of(boils)));
            if (s.id().equals("steam")) out.add(new Row(label("condenses_to"), List.of("water"), List.of(boils)));
            if (s.id().equals("tar")) {
                List<Object> cuts = new ArrayList<>();
                for (String c : TarStill.CUTS) cuts.add(c);
                cuts.add(new ItemStack(ConcordRegistry.PITCH.get()));
                out.add(new Row(label("distils_to"), cuts));
            }
            if (TarStill.CUTS.contains(s.id())) out.add(new Row(label("distilled_from"), List.of("tar")));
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
        for (String id : fluids()) {
            Fluid fl = Fluids.get(id);
            if (fl != null && !id.equals(path) && fl.carries().contains(path)) in.add(id);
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
        return out;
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
    public static List<Component> lines(Substance s) {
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
            if (s.id().equals(Fluid.COAL_GAS.name())) out.add(label("burns", figure(Coking.GAS_HEAT / 1e6)));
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

    public static String figure(double v) {
        if (v == 0) return "0";
        if (v >= 100) return String.valueOf(Math.round(v));
        return new java.math.BigDecimal(v).round(new java.math.MathContext(3)).stripTrailingZeros().toPlainString();
    }

    public static String formula(Substance s) {
        return s.item() ? Formulas.item(s.id()) : Formulas.fluid(s.id()) != null ? Formulas.fluid(s.id()) : Formulas.carried(s.id());
    }

    /** Every fluid there is: the liquids, then the gases, by name. */
    public static List<String> fluids() {
        List<String> out = new ArrayList<>();
        for (String id : Fluids.liquids()) out.add(id);
        List<String> gases = new ArrayList<>();
        for (String id : Fluids.ids()) if (Fluids.get(id).gas()) gases.add(id);
        java.util.Collections.sort(gases);
        for (String id : gases) out.add(id);
        java.util.Set<String> carried = new java.util.TreeSet<>();
        for (String id : Fluids.ids()) carried.addAll(Fluids.get(id).carries());
        for (String c : carried) {
            if (Fluids.get(c) == null && !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(
                    ResourceLocation.fromNamespaceAndPath(Concord.MODID, c))) out.add(c);
        }
        out.add("volatiles"); // what heat drives off a fuel: a fuel's page links it
        out.add("wood_gas"); // wood's volatiles: nothing pipes it, a kiln burns its own
        for (dev.concord.world.Family f : dev.concord.settlement.Deposits.families()) out.add(family(f.id()));
        return out;
    }

    /** A deposit family as an entry, so a mineral's page can link where it's found. */
    public static String family(String familyId) {
        return "family/" + familyId.replace(':', '/');
    }

    /** The deposit family an entry is ("concord:banded_iron"), or null. */
    public static String familyId(String id) {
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

    /** Its picture, 16 a side: a liquid is a full square of its colour with a lit surface; a gas is the same colour as a loose cloud. */
    public static void icon(GuiGraphics g, String id) {
        int c = FluidTray.colour(id);
        Fluid fluid = Fluids.get(id);
        if (id.startsWith("family/")) {
            // A deposit family: ground in beds, a seam through it.
            g.fill(1, 1, 15, 15, 0xFF7A7A7A);
            g.fill(1, 1, 15, 4, 0xFF6B8E4E);
            g.fill(1, 4, 15, 6, 0xFF8B6B47);
            g.fill(1, 9, 15, 11, 0xFF5A5A5A);
            int h = id.hashCode();
            int seam = 0xFF000000 | (0x808080 | h & 0x7F7F7F);
            g.fill(3, 11, 9, 13, seam);
            g.fill(8, 12, 13, 14, seam);
        } else if (fluid == null && !cloud(id)) {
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
}
