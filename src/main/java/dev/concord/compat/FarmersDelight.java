package dev.concord.compat;

import dev.concord.ConcordRegistry;
import dev.concord.sim.process.Recipe;
import dev.concord.structure.Machine;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.items.ItemHandlerHelper;
import net.neoforged.neoforge.items.ItemStackHandler;
import vectorwing.farmersdelight.common.block.entity.CookingPotBlockEntity;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;
import vectorwing.farmersdelight.common.registry.ModRecipeTypes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Farmer's Delight, asked. Only {@link Kitchen} names this class, and only when the mod is loaded.
 *
 * <p>The cooking pot cooks by the mod's own rules (over heat, a meal in its recipe's time), and it
 * cooks whatever its slots happen to match: rice put in ahead of the rest of a fried rice would be
 * boiled as plain rice. So what workers bring is kept beside the pot (its larder, a store of
 * Concord's on the pot's block entity) and only put into the pot as whole batches of the recipe the
 * workshop has it on: the pot never holds part of a meal.
 */
final class FarmersDelight {
    static final String POT = "farmersdelight:cooking_pot";
    /** The heat a pot over a fire is counted as taking (W): a recipe's effort is its cooking time at this. */
    static final double POT_WATTS = 2000;
    /** The batches of a recipe a pot is stocked for. */
    private static final int BATCHES = 16;
    private static final int INPUTS = 6, CONTAINER = CookingPotBlockEntity.CONTAINER_SLOT, OUTPUT = CookingPotBlockEntity.OUTPUT_SLOT,
            MEAL = CookingPotBlockEntity.MEAL_DISPLAY_SLOT;

    /** The recipe the workshop has each pot on (told when its flow is worked out; forgotten when the server stops). */
    private static final Map<GlobalPos, Recipe> ON = new HashMap<>();
    /** A recipe's container (a stew's bowl) by recipe id: an input like the rest, but it goes in the pot's own slot for it. */
    private static final Map<String, String> CONTAINERS = new HashMap<>();

    private FarmersDelight() {
    }

    static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> ON.clear());
        // A pot broken drops what was kept beside it (the pot's own contents are the mod's to drop).
        bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent.class, e -> {
            if (!(e.getLevel() instanceof Level level) || level.isClientSide) return;
            if (!(level.getBlockEntity(e.getPos()) instanceof CookingPotBlockEntity pot) || !pot.hasData(ConcordRegistry.LARDER)) return;
            ItemStackHandler larder = pot.getData(ConcordRegistry.LARDER);
            for (int i = 0; i < larder.getSlots(); i++) {
                Containers.dropItemStack(level, e.getPos().getX(), e.getPos().getY(), e.getPos().getZ(), larder.getStackInSlot(i));
                larder.setStackInSlot(i, ItemStack.EMPTY);
            }
        });
    }

    private static String id(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
    }

    /** One item to stand for an ingredient: a vanilla one if it takes any, else its first. */
    private static ItemStack pick(Ingredient ingredient) {
        ItemStack[] items = ingredient.getItems();
        for (ItemStack s : items) if (BuiltInRegistries.ITEM.getKey(s.getItem()).getNamespace().equals("minecraft")) return s;
        return items.length == 0 ? ItemStack.EMPTY : items[0];
    }

    /**
     * The pot's recipes as Concord's: each ingredient as one item (see {@link #pick}), its container
     * (a bowl a serving) as an input too, heat for its cooking time. One whose ingredient leaves
     * something behind (a bucket) is left out: the pot throws that on the floor.
     */
    static List<Recipe> recipes(MinecraftServer server) {
        List<Recipe> out = new ArrayList<>();
        CONTAINERS.clear();
        for (RecipeHolder<CookingPotRecipe> h : server.getRecipeManager().getAllRecipesFor(ModRecipeTypes.COOKING.get())) {
            CookingPotRecipe r = h.value();
            ItemStack result = r.getResultItem(server.registryAccess());
            Map<String, Double> in = new LinkedHashMap<>();
            boolean ok = !result.isEmpty() && !r.getIngredients().isEmpty() && r.getIngredients().size() <= INPUTS;
            for (Ingredient i : r.getIngredients()) {
                ItemStack s = pick(i);
                if (s.isEmpty() || s.hasCraftingRemainingItem()) ok = false;
                else in.merge(id(s), 1.0, Double::sum);
            }
            ItemStack container = r.getOutputContainer();
            if (!ok || !container.isEmpty() && in.containsKey(id(container))) continue;
            String rid = h.id().toString();
            if (!container.isEmpty()) {
                in.put(id(container), (double) result.getCount());
                CONTAINERS.put(rid, id(container));
            }
            List<Recipe.Stack> inputs = new ArrayList<>();
            in.forEach((item, n) -> inputs.add(new Recipe.Stack(item, n)));
            out.add(new Recipe(rid, POT, List.copyOf(inputs), List.of(new Recipe.Stack(id(result), result.getCount())),
                    new Recipe.Effort(Recipe.Kind.HEAT, Math.max(1, r.getCookTime()) / 20.0 * POT_WATTS, 100)));
        }
        return out;
    }

    static Machine machine(Level level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof CookingPotBlockEntity pot)) return null;
        return new Pot(pot, GlobalPos.of(level.dimension(), pos.immutable()));
    }

    /** A cooking pot as a workshop's machine: its larder and the pot's own slots. */
    private static final class Pot implements Machine {
        private final CookingPotBlockEntity pot;
        private final GlobalPos at;
        private final ItemStackHandler larder, inv;

        Pot(CookingPotBlockEntity pot, GlobalPos at) {
            this.pot = pot;
            this.at = at;
            this.larder = pot.getData(ConcordRegistry.LARDER);
            this.inv = pot.getInventory();
            feed();
        }

        private Recipe recipe() {
            return ON.get(at);
        }

        @Override
        public void recipe(Recipe r) {
            if (r == null) ON.remove(at);
            else ON.put(at, r);
        }

        private static int count(ItemStackHandler h, int from, int to, String item) {
            int n = 0;
            for (int i = from; i < to; i++) if (!h.getStackInSlot(i).isEmpty() && id(h.getStackInSlot(i)).equals(item)) n += h.getStackInSlot(i).getCount();
            return n;
        }

        private int kept(String item) {
            return count(larder, 0, larder.getSlots(), item);
        }

        /** Takes up to n of an item out of the larder. */
        private ItemStack draw(String item, int n) {
            ItemStack out = ItemStack.EMPTY;
            for (int i = 0; i < larder.getSlots() && n > 0; i++) {
                ItemStack s = larder.getStackInSlot(i);
                if (s.isEmpty() || !id(s).equals(item) || !out.isEmpty() && !ItemStack.isSameItemSameComponents(out, s)) continue;
                ItemStack got = larder.extractItem(i, n, false);
                n -= got.getCount();
                if (out.isEmpty()) out = got;
                else out.grow(got.getCount());
            }
            return out;
        }

        /**
         * Puts whole batches of its recipe into the pot from the larder, once the pot has cooked what
         * it had: as many as the larder has all of, as its output slot has room for, and as a slot holds.
         */
        private void feed() {
            Recipe r = recipe();
            if (r == null || r.outputs().isEmpty()) return;
            for (int i = 0; i < INPUTS; i++) if (!inv.getStackInSlot(i).isEmpty()) return;
            if (!inv.getStackInSlot(MEAL).isEmpty()) return; // a meal still waiting on its bowls
            String container = CONTAINERS.get(r.id());
            ItemStack made = inv.getStackInSlot(OUTPUT);
            int serves = (int) Math.round(r.outputs().get(0).count());
            if (serves <= 0) return;
            int n = BATCHES;
            if (!made.isEmpty()) {
                if (!id(made).equals(r.outputs().get(0).item())) return;
                n = Math.min(n, (made.getMaxStackSize() - made.getCount()) / serves);
            }
            int slots = 0;
            for (Recipe.Stack s : r.inputs()) {
                int each = (int) Math.round(s.count());
                if (each <= 0) return;
                n = Math.min(n, kept(s.item()) / each);
                if (s.item().equals(container)) {
                    ItemStack in = inv.getStackInSlot(CONTAINER);
                    if (!in.isEmpty() && !id(in).equals(container)) return;
                    n = Math.min(n, (64 - in.getCount()) / each);
                } else {
                    slots += each;
                    n = Math.min(n, dev.concord.settlement.Planting.item(s.item()).getDefaultMaxStackSize());
                }
            }
            if (n <= 0 || slots > INPUTS) return;
            int slot = 0;
            for (Recipe.Stack s : r.inputs()) {
                int each = (int) Math.round(s.count());
                if (s.item().equals(container)) {
                    ItemStack got = draw(s.item(), n * each), in = inv.getStackInSlot(CONTAINER);
                    if (in.isEmpty()) inv.setStackInSlot(CONTAINER, got);
                    else inv.setStackInSlot(CONTAINER, in.copyWithCount(in.getCount() + got.getCount()));
                } else {
                    for (int k = 0; k < each; k++) inv.setStackInSlot(slot++, draw(s.item(), n));
                }
            }
            pot.setChanged();
        }

        @Override
        public Map<String, Integer> holds() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (int i = 0; i < larder.getSlots(); i++) add(out, larder.getStackInSlot(i));
            for (int i = 0; i < INPUTS; i++) add(out, inv.getStackInSlot(i));
            add(out, inv.getStackInSlot(CONTAINER));
            add(out, inv.getStackInSlot(OUTPUT));
            return out;
        }

        private static void add(Map<String, Integer> out, ItemStack s) {
            if (!s.isEmpty()) out.merge(id(s), s.getCount(), Integer::sum);
        }

        @Override
        public int room(String item) {
            Recipe r = recipe();
            int each = r == null ? 0 : (int) Math.round(r.takes(item));
            if (each <= 0) return 0;
            int have = kept(item) + count(inv, 0, INPUTS, item) + count(inv, CONTAINER, CONTAINER + 1, item);
            int want = BATCHES * each - have;
            if (want <= 0) return 0;
            ItemStack left = ItemHandlerHelper.insertItemStacked(larder, new ItemStack(dev.concord.settlement.Planting.item(item), want), true);
            return want - left.getCount();
        }

        @Override
        public int put(ItemStack stack) {
            if (stack.isEmpty()) return 0;
            int n = Math.min(stack.getCount(), room(id(stack)));
            if (n <= 0) return 0;
            ItemStack left = ItemHandlerHelper.insertItemStacked(larder, stack.copyWithCount(n), false);
            pot.setChanged();
            feed();
            return n - left.getCount();
        }

        /** What it's made, from the pot's output; or something kept that its recipe no longer takes. */
        @Override
        public ItemStack take(String item, int n) {
            if (n <= 0) return ItemStack.EMPTY;
            ItemStack made = inv.getStackInSlot(OUTPUT);
            ItemStack out = ItemStack.EMPTY;
            if (!made.isEmpty() && id(made).equals(item)) out = inv.extractItem(OUTPUT, n, false);
            else {
                Recipe r = recipe();
                if (r == null || r.takes(item) <= 0) out = draw(item, n);
            }
            if (!out.isEmpty()) {
                pot.setChanged();
                feed();
            }
            return out;
        }

        @Override
        public int size() {
            return 64;
        }

        /** Over a fire it takes its heat; over none, nothing. */
        @Override
        public double drive() {
            return pot.isHeated() ? POT_WATTS : 0;
        }
    }
}
