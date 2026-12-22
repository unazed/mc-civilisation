package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.settlement.Planting;
import dev.concord.sim.process.Batches;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A smith's anvil's stock and work (the owner's ask, 2026-12-22): hot metal and whatever else a
 * piece takes (a haft) in, the piece out, hammered by hand. What it makes is its recipes' (worker
 * effort, up to two things in, and one out with maybe a by-product: the slag beaten out of a bloom). Several make different things of the same metal, so
 * it's always on one of them: in a workshop the one it's told ({@link #recipe}: the flow's, or the
 * chief's pick on the workshop's flow page). On its own, the kind of tool is picked in its screen
 * ({@link #pick}: a pickaxe, an axe, a hoe) and the metal is whatever billet is on it. Each thing
 * in has its own slot, in the recipe's order. Worked by a worker in a workshop, on its own by a player stood at its open screen.
 */
public class SmithsAnvilBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int A = 0, B = 1, OUT = 2, SLAG = 3;
    public static final String ID = "concord:smiths_anvil";

    private double progress;
    /** Part of a by-product not yet a whole one (a bloom gives a fifth of a slag). */
    private double part;
    /** The recipe its workshop has it on ("": none told), the kind of thing picked in its screen ({@link #kind}), and the recipe the progress is on. */
    private String told = "", picked = "", on = "";

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Recipe r = current();
            // The kind it's on, for its screen's picker; -1 in a workshop, where the flow page says.
            if (index == 1) return r == null || workshop() != null ? -1 : kinds().indexOf(kind(r));
            return r == null ? 0 : (int) Math.round(1000 * progress / r.spec().time());
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 2;
        }
    };

    public SmithsAnvilBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.SMITHS_ANVIL_ENTITY.get(), pos, state, 4);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    /** Its recipes, in their ids' order: one or two things in, one out (and a by-product at most), done by hand. */
    public static List<Recipe> recipes() {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (r.machine().equals(ID) && r.effort().kind() == Recipe.Kind.WORKER && !r.inputs().isEmpty() && r.inputs().size() <= 2
                    && !r.outputs().isEmpty() && r.outputs().size() <= 2) out.add(r);
        }
        out.sort(java.util.Comparator.comparing(Recipe::id));
        return out;
    }

    /** The kinds of tool the game has a tag for, in the order they're offered. */
    private static final List<net.minecraft.tags.TagKey<net.minecraft.world.item.Item>> KINDS = List.of(net.minecraft.tags.ItemTags.PICKAXES,
            net.minecraft.tags.ItemTags.AXES, net.minecraft.tags.ItemTags.HOES, net.minecraft.tags.ItemTags.SHOVELS, net.minecraft.tags.ItemTags.SWORDS);

    /**
     * The kind of thing a recipe makes: its tool tag's name ("pickaxes"), whatever metal it's of; a
     * thing with none is a kind of its own (its item id). What a lone anvil's screen picks between.
     */
    private static String kind(Recipe r) {
        Item made = Planting.item(r.outputs().get(0).item());
        if (made != null) for (var tag : KINDS) if (new ItemStack(made).is(tag)) return tag.location().getPath();
        return r.outputs().get(0).item();
    }

    /** The kinds its recipes make, tools first in {@link #KINDS}' order. */
    private static List<String> kinds() {
        List<String> out = new ArrayList<>();
        for (var tag : KINDS) for (Recipe r : recipes()) if (kind(r).equals(tag.location().getPath()) && !out.contains(kind(r))) out.add(kind(r));
        for (Recipe r : recipes()) if (!out.contains(kind(r))) out.add(kind(r));
        return out;
    }

    /**
     * What goes with its menu: each thing a slot takes ("slot>item"), and the kinds it can make
     * ("r>kind|item": the kind and something of it to show, in {@link #kinds}' order).
     */
    public static List<String> listed() {
        List<String> out = new ArrayList<>();
        List<Recipe> all = recipes();
        for (Recipe r : all) {
            for (int i = 0; i < r.inputs().size(); i++) {
                String t = i + ">" + r.inputs().get(i).item();
                if (!out.contains(t)) out.add(t);
            }
        }
        for (String kind : kinds()) {
            for (Recipe r : all) {
                if (!kind(r).equals(kind)) continue;
                out.add("r>" + kind + "|" + r.outputs().get(0).item());
                break;
            }
        }
        return out;
    }

    /** Picked in its own screen: the kind at that place among its kinds. */
    public void pick(int index) {
        List<String> all = kinds();
        if (index < 0 || index >= all.size()) return;
        picked = all.get(index);
        setChanged();
    }

    @Override
    public void recipe(Recipe recipe) {
        told = recipe == null || !recipe.machine().equals(ID) ? "" : recipe.id();
    }

    /** Whether what's on it is a recipe's: each slot empty or holding that recipe's thing for it. */
    private boolean suits(Recipe r) {
        for (int i = 0; i < 2; i++) {
            ItemStack s = stack(i);
            if (s.isEmpty()) continue;
            if (i >= r.inputs().size() || !Planting.id(s.getItem()).equals(r.inputs().get(i).item())) return false;
        }
        return true;
    }

    /**
     * The recipe it's on. In a workshop: the one told, else its first. On its own: of the kind picked
     * (its first kind with none picked), the one whose metal is on it, else that kind's first. Null with no recipes.
     */
    private Recipe current() {
        List<Recipe> all = recipes();
        if (all.isEmpty()) return null;
        if (workshop() != null) {
            for (Recipe r : all) if (r.id().equals(told)) return r;
            return all.get(0);
        }
        List<String> kinds = kinds();
        String want = kinds.contains(picked) ? picked : kinds.get(0);
        Recipe first = null;
        for (Recipe r : all) {
            if (!kind(r).equals(want)) continue;
            if (suits(r)) return r;
            if (first == null) first = r;
        }
        return first;
    }

    /** The slot an item goes in: its place in the recipe it's on; with none, in the first recipe that takes it. -1: not taken. */
    private int slotOf(String item) {
        Recipe on = current();
        List<Recipe> ask = on != null ? List.of(on) : recipes();
        for (Recipe r : ask) for (int i = 0; i < r.inputs().size(); i++) if (r.inputs().get(i).item().equals(item)) return i;
        return -1;
    }

    /** The most of what a recipe makes its slot takes: one of a thing that doesn't stack (a tool). */
    private static int outHolds(Recipe r) {
        Item made = Planting.item(r.outputs().get(0).item());
        return made == null ? HOLDS : Math.min(HOLDS, new ItemStack(made).getMaxStackSize());
    }

    /**
     * A batch of it without its by-product, which is a share of an item: counted into the batch, a
     * whole one would want several blooms on the anvil before the first could be struck.
     */
    private static Batches.Spec spec(Recipe r) {
        return new Recipe(r.id(), r.machine(), r.inputs(), List.of(r.outputs().get(0)), r.effort()).spec();
    }

    private Batches.State state(Recipe r) {
        int[] in = new int[r.inputs().size()];
        for (int i = 0; i < in.length; i++) {
            ItemStack s = stack(i);
            in[i] = !s.isEmpty() && Planting.id(s.getItem()).equals(r.inputs().get(i).item()) ? s.getCount() : 0;
        }
        return new Batches.State(in, new int[]{count(OUT)}, 0, 0, progress);
    }

    /** Its output slot is empty or holds what this makes; so its by-product's, if it has one, with room for another. */
    private boolean roomFor(Recipe r) {
        ItemStack out = stack(OUT), by = stack(SLAG);
        if (!out.isEmpty() && !Planting.id(out.getItem()).equals(r.outputs().get(0).item())) return false;
        return r.outputs().size() < 2 || by.isEmpty() || by.getCount() < HOLDS && Planting.id(by.getItem()).equals(r.outputs().get(1).item());
    }

    void serverTick() {
        if (!(level instanceof ServerLevel)) return;
        if (workshop() == null && tended()) work(1, tender());
    }

    // ---- as a workshop machine ----

    @Override
    public Map<String, Integer> holds() {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (int slot : new int[]{A, B, OUT, SLAG}) {
            ItemStack s = stack(slot);
            if (!s.isEmpty()) out.merge(Planting.id(s.getItem()), s.getCount(), Integer::sum);
        }
        return out;
    }

    @Override
    public int room(String item) {
        int slot = slotOf(item);
        return slot < 0 ? 0 : room(slot, new ItemStack(Planting.item(item)));
    }

    @Override
    public int put(ItemStack stack) {
        int slot = slotOf(Planting.id(stack.getItem()));
        return slot < 0 ? 0 : put(slot, stack);
    }

    @Override
    public ItemStack take(String item, int n) {
        for (int slot : new int[]{OUT, SLAG}) {
            ItemStack out = stack(slot);
            if (!out.isEmpty() && Planting.id(out.getItem()).equals(item)) return take(slot, n);
        }
        int slot = strayIn(item);
        return slot < 0 ? ItemStack.EMPTY : take(slot, n);
    }

    @Override
    public boolean stray(String item) {
        return strayIn(item) >= 0;
    }

    /** The input slot holding an item the recipe it's on doesn't take there (the chief changed it), or -1. */
    private int strayIn(String item) {
        Recipe r = current();
        if (r == null) return -1;
        for (int slot : new int[]{A, B}) {
            ItemStack s = stack(slot);
            if (s.isEmpty() || !Planting.id(s.getItem()).equals(item)) continue;
            if (slot >= r.inputs().size() || !r.inputs().get(slot).item().equals(item)) return slot;
        }
        return -1;
    }

    @Override
    public int size() {
        return HOLDS;
    }

    @Override
    public boolean hand() {
        return true;
    }

    @Override
    public boolean ready() {
        Recipe r = current();
        return r != null && roomFor(r) && Batches.ready(state(r), spec(r), outHolds(r));
    }

    /** Worked for so many ticks: by a worker stood at it (who), or by a player at its screen. */
    @Override
    public void work(double ticks, String who) {
        Recipe r = current();
        if (r == null ? !on.isEmpty() : !r.id().equals(on)) {
            on = r == null ? "" : r.id();
            progress = 0;
        }
        if (r == null || !roomFor(r)) return;
        var was = state(r);
        var now = Batches.run(was, spec(r), outHolds(r), ticks, 0);
        int made = now.out()[0] - was.out()[0];
        boolean same = made == 0 && now.progress() == was.progress();
        for (int i = 0; same && i < was.in().length; i++) same = now.in()[i] == was.in()[i];
        if (same) return;
        String outId = r.outputs().get(0).item();
        for (int i = 0; i < was.in().length; i++) {
            String inId = r.inputs().get(i).item();
            if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, inId, true, was.in()[i] - now.in()[i]);
            hold(i, Planting.item(inId), now.in()[i]);
        }
        if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, outId, false, made);
        hold(OUT, Planting.item(outId), now.out()[0]);
        progress = now.progress();
        BlockPos shop = workshop();
        if (made > 0 && r.outputs().size() > 1) beaten(r.outputs().get(1), made, shop);
        setChanged();
        if (shop != null && made > 0 && level instanceof ServerLevel sl) {
            dev.concord.settlement.Workshops.made(sl, shop, Planting.item(outId), made, r.spec().time());
        }
    }

    /** The by-product of so many pieces, a whole one at a time; what its slot can't hold isn't kept. */
    private void beaten(Recipe.Stack by, int pieces, BlockPos shop) {
        part += by.count() * pieces;
        int whole = Math.min((int) Math.floor(part + 1e-9), HOLDS - count(SLAG));
        part = Math.min(1, Math.max(0, part - whole));
        if (whole <= 0) return;
        Item item = Planting.item(by.item());
        hold(SLAG, item, count(SLAG) + whole);
        if (level != null) dev.concord.settlement.Workshops.counted(level, worldPosition, by.item(), false, whole);
        // The hours went on the piece itself.
        if (shop != null && level instanceof ServerLevel sl) dev.concord.settlement.Workshops.made(sl, shop, item, whole, 0);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putDouble("part", part);
        tag.putString("on", on);
        tag.putString("picked", picked);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        progress = tag.getDouble("progress");
        part = tag.getDouble("part");
        on = tag.getString("on");
        picked = tag.getString("picked");
    }
}
