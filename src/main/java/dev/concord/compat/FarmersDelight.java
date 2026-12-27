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
import vectorwing.farmersdelight.common.block.entity.SkilletBlockEntity;
import vectorwing.farmersdelight.common.block.entity.CuttingBoardBlockEntity;
import vectorwing.farmersdelight.common.crafting.CookingPotRecipe;
import vectorwing.farmersdelight.common.crafting.CuttingBoardRecipe;
import vectorwing.farmersdelight.common.crafting.ingredient.ChanceResult;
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
 *
 * <p>The cutting board is a hand machine: a worker stood at it cuts what its recipe takes, one at a
 * time, by the mod's own recipe (its chances rolled as the mod rolls them). The board itself shows
 * one thing and has nowhere for what's cut, so both what's to cut and what's been cut are kept
 * beside it, in a larder as the pot's. Only what a knife cuts: stripping logs and breaking up
 * furniture are an axe's work, and not a kitchen's.
 */
final class FarmersDelight {
    static final String POT = "farmersdelight:cooking_pot";
    /** The heat a pot over a fire is counted as taking (W): a recipe's effort is its cooking time at this. */
    static final double POT_WATTS = 2000;
    static final String BOARD = "farmersdelight:cutting_board";
    static final String SKILLET = "farmersdelight:skillet";
    /** The heat a skillet over a fire is counted as taking (W). */
    static final double SKILLET_WATTS = 1000;
    /** What a skillet is stocked with to fry. */
    private static final int TO_FRY = 16;
    /** Cutting one thing up: hours of standard work. */
    private static final double CUT_HOURS = 0.01;
    /** Seeing one thing cooked (hours), for each thing that goes in it: what a cook's day is shared over their dishes by, so a stew takes more of it than a steak. */
    private static final double COOK_HOURS = 0.02;
    /** What a board is stocked with to cut. */
    private static final int TO_CUT = 32;
    /** Work done on what each board is cutting now (forgotten when the server stops: a cut begun is begun again). */
    private static final Map<GlobalPos, Double> CUTTING = new HashMap<>();
    /** The batches of a recipe a pot is stocked for. */
    private static final int BATCHES = 16;
    private static final int INPUTS = 6, CONTAINER = CookingPotBlockEntity.CONTAINER_SLOT, OUTPUT = CookingPotBlockEntity.OUTPUT_SLOT,
            MEAL = CookingPotBlockEntity.MEAL_DISPLAY_SLOT;

    /** The recipe the workshop has each pot on (told when its flow is worked out; forgotten when the server stops). */
    private static final Map<GlobalPos, Recipe> ON = new HashMap<>();
    /** The stations their workshop has told to hold off (enough of what they make): nothing new goes on from their larders. */
    private static final java.util.Set<GlobalPos> HELD = new java.util.HashSet<>();

    private static void hold(GlobalPos at, boolean held) {
        if (held) HELD.add(at);
        else HELD.remove(at);
    }
    /** A recipe's container (a stew's bowl) by recipe id: an input like the rest, but it goes in the pot's own slot for it. */
    private static final Map<String, String> CONTAINERS = new HashMap<>();
    /**
     * By recipe id, for each input that could be any of several items (a tag: any raw beef, any
     * cabbage): the item the recipe's written with here, and every item that would do, in the
     * ingredient's order.
     */
    private static final Map<String, Map<String, List<String>>> EITHER = new HashMap<>();

    private FarmersDelight() {
    }

    static void register(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> {
            ON.clear();
            HELD.clear();
            CUTTING.clear();
        });
        bus.addListener(FarmersDelight::plated);
        // A pot or board broken drops what was kept beside it (its own contents are the mod's to drop).
        bus.addListener(net.neoforged.neoforge.event.level.BlockEvent.BreakEvent.class, e -> {
            if (!(e.getLevel() instanceof Level level) || level.isClientSide) return;
            net.minecraft.world.level.block.entity.BlockEntity station = level.getBlockEntity(e.getPos());
            if (!(station instanceof CookingPotBlockEntity || station instanceof CuttingBoardBlockEntity || station instanceof SkilletBlockEntity)
                    || !station.hasData(ConcordRegistry.LARDER)) return;
            ItemStackHandler larder = station.getData(ConcordRegistry.LARDER);
            for (int i = 0; i < larder.getSlots(); i++) {
                Containers.dropItemStack(level, e.getPos().getX(), e.getPos().getY(), e.getPos().getZ(), larder.getStackInSlot(i));
                larder.setStackInSlot(i, ItemStack.EMPTY);
            }
        });
    }

    /**
     * A workshop's skillet throws each thing it's fried out beside it (the mod's way: it has nowhere
     * to keep it): that goes into its larder instead, as it's thrown. One no workshop has on a recipe
     * is left to the mod.
     */
    private static void plated(net.neoforged.neoforge.event.entity.EntityJoinLevelEvent e) {
        if (ON.isEmpty() || e.loadedFromDisk() || e.getLevel().isClientSide || !(e.getEntity() instanceof net.minecraft.world.entity.item.ItemEntity thrown)) return;
        BlockPos pos = thrown.blockPosition();
        Recipe r = ON.get(GlobalPos.of(e.getLevel().dimension(), pos));
        if (r == null || r.outputs().isEmpty() || !(e.getLevel().getBlockEntity(pos) instanceof SkilletBlockEntity skillet)) return;
        ItemStack fried = thrown.getItem();
        if (!id(fried).equals(r.outputs().get(0).item())) return;
        ItemStack left = ItemHandlerHelper.insertItemStacked(skillet.getData(ConcordRegistry.LARDER), fried.copy(), false);
        skillet.setChanged();
        if (left.isEmpty()) e.setCanceled(true);
        else thrown.setItem(left);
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

    /** Notes an ingredient's alternatives under the item it's written as, if it has any. */
    private static void either(String recipe, Ingredient ingredient, String as) {
        ItemStack[] items = ingredient.getItems();
        if (items.length < 2) return;
        List<String> all = new ArrayList<>();
        all.add(as);
        for (ItemStack s : items) if (!all.contains(id(s)) && !s.hasCraftingRemainingItem()) all.add(id(s));
        EITHER.computeIfAbsent(recipe, k -> new HashMap<>()).putIfAbsent(as, List.copyOf(all));
    }

    /**
     * A recipe as it'd be made here now: each input that could be any of several items is the one
     * there's a batch's worth of (have: how many of an item there are to use, in the machine and in
     * stock), one the machine already holds before the others, so it doesn't change its mind over
     * the last of something; else as it's written. Its id is the same.
     */
    static Recipe fitted(Recipe r, java.util.function.ToLongFunction<String> have, Map<String, Integer> held) {
        Map<String, List<String>> either = EITHER.get(r.id());
        if (either == null) return r;
        Map<String, Double> in = new LinkedHashMap<>();
        boolean changed = false;
        for (Recipe.Stack s : r.inputs()) {
            String use = s.item();
            List<String> all = either.get(use);
            if (all != null) {
                long need = Math.max(1, Math.round(s.count()));
                String found = null;
                for (String a : all) if (found == null && held.getOrDefault(a, 0) > 0 && have.applyAsLong(a) >= need) found = a;
                for (String a : all) if (found == null && have.applyAsLong(a) >= need) found = a;
                // Not one that's another input already (two meats in a stew stay two).
                if (found != null && !found.equals(use) && r.takes(found) <= 0) {
                    use = found;
                    changed = true;
                }
            }
            in.merge(use, s.count(), Double::sum);
        }
        if (!changed) return r;
        List<Recipe.Stack> inputs = new ArrayList<>();
        in.forEach((item, n) -> inputs.add(new Recipe.Stack(item, n)));
        return new Recipe(r.id(), r.machine(), List.copyOf(inputs), r.outputs(), r.effort(), r.fluids(), r.fluidsOut());
    }

    /**
     * The pot's recipes as Concord's: each ingredient as one item (see {@link #pick}), its container
     * (a bowl a serving) as an input too, heat for its cooking time. One whose ingredient leaves
     * something behind (a bucket) is left out: the pot throws that on the floor.
     */
    static List<Recipe> recipes(MinecraftServer server) {
        List<Recipe> out = new ArrayList<>();
        CONTAINERS.clear();
        EITHER.clear();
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
            if (ok) for (Ingredient i : r.getIngredients()) either(h.id().toString(), i, id(pick(i)));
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
        out.addAll(cutting(server));
        out.addAll(frying(server));
        return out;
    }

    /**
     * What a skillet fries, as Concord's: the campfire's recipes (the mod's rule), one thing in and
     * one out, heat for the time the skillet takes over it at {@link #SKILLET_WATTS}.
     */
    private static List<Recipe> frying(MinecraftServer server) {
        List<Recipe> out = new ArrayList<>();
        for (RecipeHolder<net.minecraft.world.item.crafting.CampfireCookingRecipe> h : server.getRecipeManager().getAllRecipesFor(net.minecraft.world.item.crafting.RecipeType.CAMPFIRE_COOKING)) {
            net.minecraft.world.item.crafting.CampfireCookingRecipe r = h.value();
            ItemStack result = r.getResultItem(server.registryAccess());
            if (result.isEmpty() || r.getIngredients().size() != 1) continue;
            ItemStack in = pick(r.getIngredients().get(0));
            if (in.isEmpty() || in.hasCraftingRemainingItem() || id(in).equals(id(result))) continue;
            either(h.id().toString(), r.getIngredients().get(0), id(in));
            int ticks = Math.max(1, vectorwing.farmersdelight.common.block.SkilletBlock.getSkilletCookingTime(r.getCookingTime(), 0));
            out.add(new Recipe(h.id().toString(), SKILLET, List.of(new Recipe.Stack(id(in), 1)), List.of(new Recipe.Stack(id(result), result.getCount())),
                    new Recipe.Effort(Recipe.Kind.HEAT, ticks / 20.0 * SKILLET_WATTS, 100)));
        }
        return out;
    }

    /**
     * The cutting board's recipes a knife does, as Concord's: the one thing cut, and what it gives
     * (a chance as that share of one), for {@link #CUT_HOURS} of a worker's time.
     */
    private static List<Recipe> cutting(MinecraftServer server) {
        List<Recipe> out = new ArrayList<>();
        ItemStack knife = new ItemStack(vectorwing.farmersdelight.common.registry.ModItems.IRON_KNIFE.get());
        for (RecipeHolder<CuttingBoardRecipe> h : server.getRecipeManager().getAllRecipesFor(ModRecipeTypes.CUTTING.get())) {
            CuttingBoardRecipe r = h.value();
            if (r.getIngredients().size() != 1 || !r.getTool().test(knife)) continue;
            ItemStack in = pick(r.getIngredients().get(0));
            if (in.isEmpty() || in.hasCraftingRemainingItem()) continue;
            Map<String, Double> gives = new LinkedHashMap<>();
            for (ChanceResult c : r.getRollableResults()) {
                if (!c.stack().isEmpty() && c.chance() > 0) gives.merge(id(c.stack()), c.stack().getCount() * (double) Math.min(1, c.chance()), Double::sum);
            }
            if (gives.isEmpty() || gives.containsKey(id(in))) continue;
            either(h.id().toString(), r.getIngredients().get(0), id(in));
            List<Recipe.Stack> outputs = new ArrayList<>();
            gives.forEach((item, n) -> outputs.add(new Recipe.Stack(item, n)));
            out.add(new Recipe(h.id().toString(), BOARD, List.of(new Recipe.Stack(id(in), 1)), List.copyOf(outputs),
                    new Recipe.Effort(Recipe.Kind.WORKER, CUT_HOURS)));
        }
        return out;
    }

    static Machine machine(Level level, BlockPos pos) {
        GlobalPos at = GlobalPos.of(level.dimension(), pos.immutable());
        if (level.getBlockEntity(pos) instanceof CookingPotBlockEntity pot) return new Pot(pot, at);
        if (level.getBlockEntity(pos) instanceof CuttingBoardBlockEntity board) return new Board(board, at);
        if (level.getBlockEntity(pos) instanceof SkilletBlockEntity skillet) return new Skillet(skillet, at);
        return null;
    }

    /** What a pot or skillet's made, taken out of it: booked to its workshop, with what its recipe takes. */
    private static void cooked(Level level, BlockPos pos, Recipe r, ItemStack out) {
        if (r == null || out.isEmpty() || !(level instanceof net.minecraft.server.level.ServerLevel sl) || !r.outputs().get(0).item().equals(id(out))) return;
        BlockPos shop = dev.concord.settlement.Workshops.stationOf(sl, pos);
        if (shop == null) return;
        // The bowl it's served in is no part of what it's worth: it comes back.
        Map<String, Double> in = new HashMap<>(dev.concord.settlement.Economy.inputs(r));
        String container = CONTAINERS.get(r.id());
        if (container != null) in.remove(container);
        double parts = 0;
        for (Map.Entry<String, Double> e : in.entrySet()) if (!e.getKey().equals(dev.concord.settlement.Economy.FUEL)) parts += e.getValue();
        in.replaceAll((item, n) -> n * out.getCount());
        dev.concord.settlement.Workshops.made(sl, shop, out.getItem(), out.getCount(), COOK_HOURS * Math.max(1, parts) * Recipe.WORK_PER_HOUR, in);
    }

    private static int kept(ItemStackHandler larder, String item) {
        int n = 0;
        for (int i = 0; i < larder.getSlots(); i++) if (!larder.getStackInSlot(i).isEmpty() && id(larder.getStackInSlot(i)).equals(item)) n += larder.getStackInSlot(i).getCount();
        return n;
    }

    /** Takes up to n of an item out of a larder. */
    private static ItemStack draw(ItemStackHandler larder, String item, int n) {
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

    /** A cutting board as a workshop's hand machine: what's to cut and what's been cut, in its larder. */
    private static final class Board implements Machine {
        private final CuttingBoardBlockEntity board;
        private final GlobalPos at;
        private final ItemStackHandler larder;

        Board(CuttingBoardBlockEntity board, GlobalPos at) {
            this.board = board;
            this.at = at;
            this.larder = board.getData(ConcordRegistry.LARDER);
        }

        @Override
        public void recipe(Recipe r) {
            if (r == null) ON.remove(at);
            else ON.put(at, r);
        }

        @Override
        public void hold(boolean held) {
            FarmersDelight.hold(at, held);
        }

        /** The mod's own recipe for the one it's on, or null. */
        private CuttingBoardRecipe cut() {
            Recipe r = ON.get(at);
            Level level = board.getLevel();
            if (r == null || level == null) return null;
            net.minecraft.resources.ResourceLocation key = net.minecraft.resources.ResourceLocation.tryParse(r.id());
            return key == null ? null : level.getRecipeManager().byKey(key).map(RecipeHolder::value)
                    .filter(v -> v instanceof CuttingBoardRecipe).map(v -> (CuttingBoardRecipe) v).orElse(null);
        }

        @Override
        public Map<String, Integer> holds() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (int i = 0; i < larder.getSlots(); i++) {
                ItemStack s = larder.getStackInSlot(i);
                if (!s.isEmpty()) out.merge(id(s), s.getCount(), Integer::sum);
            }
            return out;
        }

        @Override
        public int room(String item) {
            Recipe r = ON.get(at);
            if (r == null || r.takes(item) <= 0) return 0;
            int want = TO_CUT - kept(larder, item);
            if (want <= 0) return 0;
            // One slot's worth: the rest of the larder is for what's cut.
            for (int i = 0; i < larder.getSlots(); i++) {
                ItemStack s = larder.getStackInSlot(i);
                if (!s.isEmpty() && id(s).equals(item)) return Math.min(want, Math.max(0, s.getMaxStackSize() - s.getCount()));
            }
            ItemStack left = ItemHandlerHelper.insertItemStacked(larder, new ItemStack(dev.concord.settlement.Planting.item(item), want), true);
            return want - left.getCount();
        }

        @Override
        public int put(ItemStack stack) {
            if (stack.isEmpty()) return 0;
            int n = Math.min(stack.getCount(), room(id(stack)));
            if (n <= 0) return 0;
            ItemStack left = ItemHandlerHelper.insertItemStacked(larder, stack.copyWithCount(n), false);
            board.setChanged();
            return n - left.getCount();
        }

        /** What it's cut, or something kept that its recipe no longer takes. */
        @Override
        public ItemStack take(String item, int n) {
            Recipe r = ON.get(at);
            if (n <= 0 || r != null && r.takes(item) > 0) return ItemStack.EMPTY;
            ItemStack out = draw(larder, item, n);
            if (!out.isEmpty()) board.setChanged();
            return out;
        }

        @Override
        public int size() {
            return 64;
        }

        @Override
        public boolean hand() {
            return true;
        }

        /** Something to cut, and room beside it for the most a cut can give. */
        @Override
        public boolean ready() {
            Recipe r = ON.get(at);
            CuttingBoardRecipe cut = cut();
            if (r == null || cut == null || HELD.contains(at) || kept(larder, r.inputs().get(0).item()) <= 0) return false;
            ItemStackHandler after = new ItemStackHandler(larder.getSlots());
            for (int i = 0; i < larder.getSlots(); i++) after.setStackInSlot(i, larder.getStackInSlot(i).copy());
            for (ChanceResult c : cut.getRollableResults()) {
                if (!ItemHandlerHelper.insertItemStacked(after, c.stack().copy(), false).isEmpty()) return false;
            }
            return true;
        }

        @Override
        public void work(double ticks, String who) {
            Recipe r = ON.get(at);
            if (r == null || !(board.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) return;
            double each = r.effort().amount() * Recipe.WORK_PER_HOUR, done = CUTTING.getOrDefault(at, 0.0) + ticks;
            while (done >= each && ready()) {
                done -= each;
                cutOne(level, r);
            }
            if (!ready()) done = 0;
            CUTTING.put(at, done);
        }

        private void cutOne(net.minecraft.server.level.ServerLevel level, Recipe r) {
            CuttingBoardRecipe cut = cut();
            String in = r.inputs().get(0).item();
            ItemStack taken = draw(larder, in, 1);
            if (cut == null || taken.isEmpty()) return;
            BlockPos pos = at.pos();
            BlockPos shop = dev.concord.settlement.Workshops.stationOf(level, pos);
            boolean first = true;
            for (ChanceResult c : cut.getRollableResults()) {
                ItemStack got = c.rollOutput(level.random, 0);
                if (got.isEmpty()) continue;
                // The work of a cut is credited to the first thing it gives.
                if (first && shop != null) {
                    dev.concord.settlement.Workshops.made(level, shop, got.getItem(), got.getCount(), r.effort().amount() * Recipe.WORK_PER_HOUR / got.getCount(),
                            Map.of(in, 1.0));
                }
                first = false;
                ItemStack left = ItemHandlerHelper.insertItemStacked(larder, got, false);
                if (!left.isEmpty()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), left);
            }
            board.spawnCuttingParticles(level, pos, taken);
            level.playSound(null, pos, net.minecraft.sounds.SoundEvents.WOOD_HIT, net.minecraft.sounds.SoundSource.BLOCKS, 0.5f, 1.2f);
            board.setChanged();
        }
    }

    /**
     * A skillet as a workshop's machine: what's to fry and what's fried are kept in its larder (it
     * holds one stack and throws what it's fried out: {@link #plated}); over a fire, a stack of its
     * recipe's goes on when it's bare, and the mod fries it.
     */
    private static final class Skillet implements Machine {
        private final SkilletBlockEntity skillet;
        private final GlobalPos at;
        private final ItemStackHandler larder;

        Skillet(SkilletBlockEntity skillet, GlobalPos at) {
            this.skillet = skillet;
            this.at = at;
            this.larder = skillet.getData(ConcordRegistry.LARDER);
            feed();
        }

        @Override
        public void recipe(Recipe r) {
            if (r == null) ON.remove(at);
            else ON.put(at, r);
        }

        @Override
        public void hold(boolean held) {
            FarmersDelight.hold(at, held);
        }

        private void feed() {
            Recipe r = ON.get(at);
            if (r == null || HELD.contains(at) || r.inputs().isEmpty() || skillet.hasStoredStack() || !skillet.isHeated()
                    || skillet.getBlockState().getValue(vectorwing.farmersdelight.common.block.SkilletBlock.WATERLOGGED)) return;
            ItemStack on = draw(larder, r.inputs().get(0).item(), TO_FRY);
            if (on.isEmpty()) return;
            ItemStack left = skillet.addItemToCook(on, null);
            if (!left.isEmpty()) ItemHandlerHelper.insertItemStacked(larder, left, false);
            skillet.setChanged();
        }

        @Override
        public Map<String, Integer> holds() {
            Map<String, Integer> out = new LinkedHashMap<>();
            for (int i = 0; i < larder.getSlots(); i++) {
                ItemStack s = larder.getStackInSlot(i);
                if (!s.isEmpty()) out.merge(id(s), s.getCount(), Integer::sum);
            }
            ItemStack on = skillet.getStoredStack();
            if (!on.isEmpty()) out.merge(id(on), on.getCount(), Integer::sum);
            return out;
        }

        @Override
        public int room(String item) {
            Recipe r = ON.get(at);
            if (r == null || r.takes(item) <= 0) return 0;
            ItemStack on = skillet.getStoredStack();
            int want = TO_FRY - kept(larder, item) - (!on.isEmpty() && id(on).equals(item) ? on.getCount() : 0);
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
            skillet.setChanged();
            feed();
            return n - left.getCount();
        }

        /** What it's fried, or something kept that its recipe no longer takes. */
        @Override
        public ItemStack take(String item, int n) {
            Recipe r = ON.get(at);
            if (n <= 0 || r != null && r.takes(item) > 0) return ItemStack.EMPTY;
            ItemStack out = draw(larder, item, n);
            if (!out.isEmpty()) skillet.setChanged();
            cooked(skillet.getLevel(), at.pos(), r, out);
            return out;
        }

        @Override
        public int size() {
            return 64;
        }

        /** Over a fire it takes its heat; over none, nothing. */
        @Override
        public double drive() {
            return skillet.isHeated() ? SKILLET_WATTS : 0;
        }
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
            return FarmersDelight.kept(larder, item);
        }

        private ItemStack draw(String item, int n) {
            return FarmersDelight.draw(larder, item, n);
        }

        /**
         * Puts whole batches of its recipe into the pot from the larder, once the pot has cooked what
         * it had: as many as the larder has all of, as its output slot has room for, and as a slot holds.
         */
        @Override
        public void hold(boolean held) {
            FarmersDelight.hold(at, held);
        }

        private void feed() {
            Recipe r = recipe();
            if (r == null || HELD.contains(at) || r.outputs().isEmpty()) return;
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
            if (!made.isEmpty() && id(made).equals(item)) {
                out = inv.extractItem(OUTPUT, n, false);
                cooked(pot.getLevel(), at.pos(), recipe(), out);
            }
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
