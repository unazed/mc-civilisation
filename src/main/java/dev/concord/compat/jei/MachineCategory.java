package dev.concord.compat.jei;

import dev.concord.Concord;
import dev.concord.ConcordRegistry;
import dev.concord.sim.Charring;
import dev.concord.sim.Coking;
import dev.concord.sim.Kiln;
import dev.concord.sim.TarStill;
import dev.concord.sim.Techs;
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
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What the machines make, as JEI pages (the owner's layout, 2026-12-11): what goes in down the left,
 * what comes out down the right, each a slot with its amount beside it (items and fluids alike), then
 * the machine (and the parts a page's cycle needs of it, slots under it) and what a batch costs it. A page a recipe of Processes.all(), a hand recipe and its
 * powered twin a page each; and a page each for what the structures worked out in code give of a
 * typical cycle (clamp, kiln, coke ovens, condenser, tar still, boiler), from the same numbers their
 * burns use.
 */
public class MachineCategory implements IRecipeCategory<MachineCategory.Page> {
    /** One thing on a page (an ItemStacks' list: any of them; or a FluidIngredient) and what's written beside it. */
    public record Part(Object thing, String amount) {
    }

    /** A page: the machine's item id, what goes in and comes out, and the lines under them. */
    public record Page(String machine, List<Part> in, List<Part> out, List<Component> lines, List<String> with) {
        public Page(String machine, List<Part> in, List<Part> out, List<Component> lines) {
            this(machine, in, out, lines, List.of());
        }
    }

    public static final RecipeType<Page> TYPE = RecipeType.create(Concord.MODID, "machine", Page.class);
    private static final int W = 170, H = 150, ROW = 18, ROWS = 5, RIGHT = 78;
    private static final int TEXT = 0xFF404040, FAINT = 0xFF606060;
    private final IDrawable icon;

    public MachineCategory(IGuiHelper helper) {
        this.icon = helper.createDrawableItemStack(new ItemStack(ConcordRegistry.QUERN_ITEM.get()));
    }

    // ---- the pages ----

    private static Item item(String id) {
        ResourceLocation at = ResourceLocation.tryParse(id);
        return at == null || !BuiltInRegistries.ITEM.containsKey(at) ? null : BuiltInRegistries.ITEM.get(at);
    }

    private static List<ItemStack> stacks(String id) {
        List<ItemStack> out = new ArrayList<>();
        if (id.startsWith("#")) {
            BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, ResourceLocation.parse(id.substring(1))))
                    .forEach(h -> out.add(new ItemStack(h.value())));
        } else if (item(id) != null) {
            out.add(new ItemStack(item(id)));
        }
        return out;
    }

    private static String number(double v) {
        if (Math.abs(v - Math.round(v)) < 1e-9) return String.format(Locale.ROOT, "%,d", Math.round(v));
        return v >= 100 ? String.format(Locale.ROOT, "%,.0f", v) : SubstanceCategory.figure(v);
    }

    /** So many of an item: "×3", or the chance of one a batch for less than one ("80%"). */
    private static String count(double n) {
        return n < 1 ? Math.round(n * 100) + "%" : "×" + number(n);
    }

    private static Part items(String id, double n) {
        return new Part(stacks(id), count(n));
    }

    private static Part fluid(String id, String amount) {
        return new Part(FluidIngredient.of(id), amount);
    }

    private static String kg(double v) {
        return (v >= 10 || Math.abs(v - Math.round(v)) < 1e-9 ? number(Math.round(v)) : String.format(Locale.ROOT, v < 1 ? "%.2f" : "%.1f", v)) + " kg";
    }

    private static Component line(String key, Object... args) {
        return Component.translatable("concord.jei.machine." + key, args);
    }

    /** What a batch costs, by its kind: a worker's time, the shaft's work, heat (at a temperature), fuel burnt. */
    private static Component effort(Recipe.Effort e) {
        return switch (e.kind()) {
            case WORKER -> e.amount() < 1 ? line("by_hand_min", number(e.amount() * 60)) : line("by_hand", number(e.amount()));
            case ROTATION -> line("shaft", energy(e.amount()));
            case HEAT -> Double.isNaN(e.temperature()) ? line("heat", energy(e.amount())) : line("heat_at", energy(e.amount()), number(e.temperature()));
            case BURN -> line("burn", number(e.amount()));
        };
    }

    private static String energy(double joules) {
        return joules >= 1e6 ? number(joules / 1e6) + " MJ" : joules >= 1e3 ? number(joules / 1e3) + " kJ" : number(joules) + " J";
    }

    private static Page of(Recipe r) {
        List<Part> in = new ArrayList<>(), out = new ArrayList<>();
        for (Recipe.Stack s : r.inputs()) in.add(items(s.item(), s.count()));
        for (Recipe.Liquid l : r.fluids()) in.add(fluid(l.fluid(), number(l.litres()) + " L"));
        for (Recipe.Stack s : r.outputs()) out.add(items(s.item(), s.count()));
        for (Recipe.Outflow o : r.fluidsOut()) {
            StringBuilder amount = new StringBuilder(number(o.litres()) + " L");
            o.carries().forEach((what, share) -> amount.append(", ").append(number(share * 100)).append("% ")
                    .append(net.minecraft.client.resources.language.I18n.get("concord.carried." + what)));
            out.add(fluid(o.fluid(), amount.toString()));
        }
        return new Page(r.machine(), in, out, List.of(effort(r.effort())));
    }

    /**
     * The structures whose burns are worked out in code, a typical cycle each: a clamp of six logs
     * watched; a kiln of ten at 450 °C; a beehive oven's charge open and sealed; what a condenser parts
     * that charge's raw gas into; a hundred kilograms of tar at the still's own cuts; a litre boiled.
     */
    private static List<Page> worked() {
        List<Page> out = new ArrayList<>();
        String logs = "#minecraft:logs", coal = "concord:bituminous_coal", coke = "concord:coke", charcoal = "minecraft:charcoal";
        out.add(new Page("concord:clamp_stake", List.of(items(logs, 6)), List.of(items(charcoal, Charring.yield(6, 1))),
                List.of(line("clamp", Charring.yield(6, 0)))));
        double dry = 10 * 5 * 0.7; // Kilns' log: 5 kg, three tenths of it water
        out.add(new Page("concord:kiln_crown", List.of(items(logs, 10)),
                List.of(items(charcoal, Math.round(dry * Kiln.yield(723.15) / Kiln.CHARCOAL_KG))), List.of(line("kiln"))));
        int charge = Coking.FULL;
        double[] y = Coking.yields(charge * Coking.COAL_KG, false);
        long cokes = Math.round(y[0] / Coking.COKE_KG);
        out.add(new Page("concord:beehive_oven", List.of(items(coal, charge)), List.of(items(coke, cokes)), List.of(line("beehive"))));
        // An oven's raw gas is one hot stream: the gas itself with tar, water (as steam) and ammonia in it. Each is named
        // with its own weight, so what goes into a condenser is plainly what comes out of it, parted.
        double ammonia = charge * Coking.COAL_KG * Coking.VOLATILES * Coking.shares(false)[1];
        List<Part> stream = List.of(fluid("coal_gas", kg(y[1])), fluid("tar", kg(y[2])), fluid("water", kg(y[3] - ammonia)),
                fluid("ammonia", kg(ammonia)));
        List<Part> sealed = new ArrayList<>(List.of(items(coke, cokes)));
        sealed.addAll(stream);
        out.add(new Page("concord:beehive_oven", List.of(items(coal, charge)), sealed, List.of(line("sealed")), List.of("concord:offtake")));
        out.add(new Page("concord:condenser", stream, stream, List.of(line("condenser"))));
        double[] cuts = TarStill.shares(TarStill.DEFAULT_CUTS);
        List<Part> oils = new ArrayList<>();
        for (int i = 0; i < TarStill.CUTS.size(); i++) oils.add(fluid(TarStill.CUTS.get(i), kg(cuts[i] * 100)));
        oils.add(new Part(List.of(new ItemStack(ConcordRegistry.PITCH.get())), kg(cuts[cuts.length - 1] * 100)));
        out.add(new Page("concord:tar_still", List.of(fluid("tar", kg(100))), oils, List.of(line("still"))));
        out.add(new Page("concord:boiler", List.of(fluid("water", "1 L")), List.of(fluid("steam", "1 kg")), List.of(line("boiler")),
                List.of("concord:firebox", "concord:safety_valve")));
        out.removeIf(p -> item(p.machine()) == null);
        return out;
    }

    public static List<Page> all() {
        List<Page> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) out.add(of(r));
        out.addAll(worked());
        return out;
    }

    // ---- the category ----

    @Override
    public RecipeType<Page> getRecipeType() {
        return TYPE;
    }

    @Override
    public Component getTitle() {
        return Component.translatable("concord.jei.machine");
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

    /** Where a page's foot (its machine and lines) starts: right under its rows. */
    private static int foot(Page page) {
        return Math.max(1, Math.min(ROWS, Math.max(page.in().size(), page.out().size()))) * ROW + 6;
    }

    @SuppressWarnings("unchecked")
    private static void column(IRecipeLayoutBuilder builder, List<Part> parts, RecipeIngredientRole role, int x) {
        for (int i = 0; i < parts.size() && i < ROWS; i++) {
            Part p = parts.get(i);
            var slot = builder.addSlot(role, x + 1, i * ROW + 1).setStandardSlotBackground();
            if (p.thing() instanceof FluidIngredient f) slot.addIngredient(FluidIngredient.TYPE, f);
            else slot.addItemStacks((List<ItemStack>) p.thing());
            slot.addRichTooltipCallback((view, tip) -> tip.add(Component.literal(p.amount()).withStyle(net.minecraft.ChatFormatting.GRAY)));
        }
    }

    @Override
    public void setRecipe(IRecipeLayoutBuilder builder, Page page, IFocusGroup focuses) {
        column(builder, page.in(), RecipeIngredientRole.INPUT, 0);
        column(builder, page.out(), RecipeIngredientRole.OUTPUT, RIGHT);
        // The machine, so its own pages come up when it's asked what it's used for.
        builder.addSlot(RecipeIngredientRole.CATALYST, 1, foot(page) + 1).setStandardSlotBackground().addItemStack(new ItemStack(item(page.machine())));
        int y = foot(page) + 1 + ROW;
        for (String id : page.with()) {
            if (item(id) == null) continue;
            builder.addSlot(RecipeIngredientRole.CATALYST, 1, y).setStandardSlotBackground().addItemStack(new ItemStack(item(id)));
            y += ROW;
        }
    }

    @Override
    public void draw(Page page, IRecipeSlotsView view, GuiGraphics g, double mouseX, double mouseY) {
        var font = Minecraft.getInstance().font;
        for (int i = 0; i < page.in().size() && i < ROWS; i++) {
            g.drawString(font, font.plainSubstrByWidth(page.in().get(i).amount(), RIGHT - 36), 21, i * ROW + 5, TEXT, false);
        }
        for (int i = 0; i < page.out().size() && i < ROWS; i++) {
            g.drawString(font, font.plainSubstrByWidth(page.out().get(i).amount(), W - RIGHT - 21), RIGHT + 21, i * ROW + 5, TEXT, false);
        }
        int rows = Math.max(1, Math.min(ROWS, Math.max(page.in().size(), page.out().size())));
        g.drawString(font, "→", RIGHT - 12, (rows * ROW) / 2 - 4, FAINT, false);
        int y = foot(page) + 1;
        g.drawString(font, font.plainSubstrByWidth(item(page.machine()).getDescription().getString(), W - 22), 22, y, TEXT, false);
        y += 10;
        // The tech it waits on: bottom left, in bold (the owner's ask).
        Techs.unlocking(page.machine()).ifPresent(t -> g.drawString(font, Component.translatable("concord.journal.locked",
                Component.translatable("concord.tech." + t.id())).withStyle(net.minecraft.ChatFormatting.BOLD), 1, H - 9, TEXT, false));
        for (Component c : page.lines()) {
            for (var part : font.split(c, W - 22)) {
                g.drawString(font, part, 22, y, FAINT, false);
                y += 10;
            }
        }
    }
}
