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
 * effort, up to two things in and one out). Several make different things of the same metal, so
 * it's always on one of them: in a workshop the one it's told ({@link #recipe}: the flow's, or the
 * chief's pick), on its own the one picked in its screen ({@link #pick}), else the first. Each thing
 * in has its own slot, in the recipe's order. Worked by a worker in a workshop, on its own by a player stood at its open screen.
 */
public class SmithsAnvilBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int A = 0, B = 1, OUT = 2;
    public static final String ID = "concord:smiths_anvil";

    private double progress;
    /** The recipe its workshop has it on ("": none told), the one picked in its screen, and the one the progress is on. */
    private String told = "", picked = "", on = "";

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Recipe r = current();
            if (index == 1) return r == null ? -1 : recipes().indexOf(r);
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
        super(ConcordRegistry.SMITHS_ANVIL_ENTITY.get(), pos, state, 3);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    /** Its recipes, in their ids' order: one or two things in, one out, done by hand. */
    public static List<Recipe> recipes() {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (r.machine().equals(ID) && r.effort().kind() == Recipe.Kind.WORKER && !r.inputs().isEmpty() && r.inputs().size() <= 2
                    && r.outputs().size() == 1) out.add(r);
        }
        out.sort(java.util.Comparator.comparing(Recipe::id));
        return out;
    }

    /** What goes with its menu: each thing a slot takes ("slot>item"), and what it can make ("r>item", in its recipes' order). */
    public static List<String> listed() {
        List<String> out = new ArrayList<>();
        for (Recipe r : recipes()) {
            for (int i = 0; i < r.inputs().size(); i++) {
                String t = i + ">" + r.inputs().get(i).item();
                if (!out.contains(t)) out.add(t);
            }
        }
        for (Recipe r : recipes()) out.add("r>" + r.outputs().get(0).item());
        return out;
    }

    /**
     * Picked in its screen: the recipe at that place among its recipes. A workshop's machines stay open
     * to players, so in one this is the workshop's pick for it (as picked in the workshop's own screen).
     */
    public void pick(int index) {
        List<Recipe> all = recipes();
        if (index < 0 || index >= all.size()) return;
        picked = all.get(index).id();
        setChanged();
        BlockPos shop = workshop();
        if (shop != null && level instanceof ServerLevel sl) {
            dev.concord.data.ConcordData.get(sl.getServer()).setRecipe(dev.concord.settlement.SettlementService.dimensionId(sl), shop, worldPosition, picked);
            dev.concord.settlement.Workshops.changed();
            told = picked;
        }
    }

    @Override
    public void recipe(Recipe recipe) {
        told = recipe == null || !recipe.machine().equals(ID) ? "" : recipe.id();
    }

    /** The recipe it's on: its workshop's, or on its own the one picked; with neither, its first. Null with no recipes. */
    private Recipe current() {
        List<Recipe> all = recipes();
        String want = workshop() != null ? told : picked;
        for (Recipe r : all) if (r.id().equals(want)) return r;
        return all.isEmpty() ? null : all.get(0);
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

    private Batches.State state(Recipe r) {
        int[] in = new int[r.inputs().size()];
        for (int i = 0; i < in.length; i++) {
            ItemStack s = stack(i);
            in[i] = !s.isEmpty() && Planting.id(s.getItem()).equals(r.inputs().get(i).item()) ? s.getCount() : 0;
        }
        return new Batches.State(in, new int[]{count(OUT)}, 0, 0, progress);
    }

    /** Its output slot is empty or holds what this makes. */
    private boolean roomFor(Recipe r) {
        ItemStack out = stack(OUT);
        return out.isEmpty() || Planting.id(out.getItem()).equals(r.outputs().get(0).item());
    }

    void serverTick() {
        if (!(level instanceof ServerLevel)) return;
        if (workshop() == null && tended()) work(1, tender());
    }

    // ---- as a workshop machine ----

    @Override
    public Map<String, Integer> holds() {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (int slot : new int[]{A, B, OUT}) {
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
        ItemStack out = stack(OUT);
        return !out.isEmpty() && Planting.id(out.getItem()).equals(item) ? take(OUT, n) : ItemStack.EMPTY;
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
        return r != null && roomFor(r) && Batches.ready(state(r), r.spec(), outHolds(r));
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
        var now = Batches.run(was, r.spec(), outHolds(r), ticks, 0);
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
        setChanged();
        BlockPos shop = workshop();
        if (shop != null && made > 0 && level instanceof ServerLevel sl) {
            dev.concord.settlement.Workshops.made(sl, shop, Planting.item(outId), made, r.spec().time());
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putString("on", on);
        tag.putString("picked", picked);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        progress = tag.getDouble("progress");
        on = tag.getString("on");
        picked = tag.getString("picked");
    }
}
