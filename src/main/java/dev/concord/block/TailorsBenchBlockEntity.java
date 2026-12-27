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
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * A tailor's bench's stock and work (the owner's yes, 2026-12-27): leather in, a garment out, cut and
 * sewn by hand. Its recipes are of worker effort, one thing in and one out. They all take leather, so
 * as an anvil is it's always on one of them: in a workshop the one it's told ({@link #recipe}), on its
 * own the one picked in its screen ({@link #pick}). Worked by a worker in a workshop, on its own by a
 * player stood at its open screen.
 */
public class TailorsBenchBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int IN = 0, OUT = 1;
    public static final String ID = "concord:tailors_bench";

    private double progress;
    /** The recipe its workshop has it on ("": none told), the one picked in its screen, and the one the progress is on. */
    private String told = "", picked = "", on = "";

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Recipe r = current();
            // The garment it's on, for its screen's picker; -1 in a workshop, where the flow page says.
            if (index == 1) return r == null || workshop() != null ? -1 : recipes().indexOf(r);
            return r == null || !r.id().equals(on) ? 0 : (int) Math.round(1000 * progress / r.spec().time());
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 2;
        }
    };

    public TailorsBenchBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.TAILORS_BENCH_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    /** Its recipes, head to foot by what they make (what isn't worn last), then by id. */
    private static List<Recipe> recipes() {
        return dev.concord.settlement.Processes.all().stream().filter(r -> r.machine().equals(ID) && r.effort().kind() == Recipe.Kind.WORKER
                        && r.inputs().size() == 1 && r.outputs().size() == 1)
                .sorted(Comparator.comparingInt(TailorsBenchBlockEntity::worn).thenComparing(Recipe::id)).toList();
    }

    private static int worn(Recipe r) {
        return Planting.item(r.outputs().get(0).item()) instanceof ArmorItem a ? -a.getEquipmentSlot().getIndex() : 1;
    }

    /** What goes with its menu, as an anvil's does: what its slot takes ("0>item") and what it can make ("r>kind|item"), in {@link #recipes}' order. */
    public static List<String> listed() {
        List<String> out = new ArrayList<>();
        for (Recipe r : recipes()) {
            String t = "0>" + r.inputs().get(0).item();
            if (!out.contains(t)) out.add(t);
        }
        for (Recipe r : recipes()) out.add("r>" + r.outputs().get(0).item() + "|" + r.outputs().get(0).item());
        return out;
    }

    /** Picked in its own screen: the one at that place among its recipes. */
    public void pick(int index) {
        List<Recipe> all = recipes();
        if (index < 0 || index >= all.size()) return;
        picked = all.get(index).id();
        setChanged();
    }

    @Override
    public void recipe(Recipe recipe) {
        told = recipe == null || !recipe.machine().equals(ID) ? "" : recipe.id();
    }

    /** The recipe it's on: the one told in a workshop, the one picked on its own, else its first. Null with no recipes. */
    private Recipe current() {
        List<Recipe> all = recipes();
        String want = workshop() != null ? told : picked;
        for (Recipe r : all) if (r.id().equals(want)) return r;
        return all.isEmpty() ? null : all.get(0);
    }

    private static String input(Recipe r) {
        return r.inputs().get(0).item();
    }

    private static Item made(Recipe r) {
        return Planting.item(r.outputs().get(0).item());
    }

    /** The most of a garment its slot takes: one, as they don't stack. */
    private static int outHolds(Recipe r) {
        Item made = made(r);
        return made == null ? HOLDS : Math.min(HOLDS, new ItemStack(made).getMaxStackSize());
    }

    private Batches.State state(Recipe r) {
        ItemStack in = stack(IN);
        return new Batches.State(new int[]{!in.isEmpty() && Planting.id(in.getItem()).equals(input(r)) ? in.getCount() : 0},
                new int[]{count(OUT)}, 0, 0, progress);
    }

    private boolean roomFor(Recipe r) {
        ItemStack out = stack(OUT);
        return out.isEmpty() || out.is(made(r));
    }

    void serverTick() {
        if (!(level instanceof ServerLevel)) return;
        if (workshop() == null && tended()) work(1, tender());
    }

    // ---- as a workshop machine ----

    @Override
    public Map<String, Integer> holds() {
        Map<String, Integer> out = new java.util.HashMap<>();
        for (int slot : new int[]{IN, OUT}) {
            ItemStack s = stack(slot);
            if (!s.isEmpty()) out.merge(Planting.id(s.getItem()), s.getCount(), Integer::sum);
        }
        return out;
    }

    private boolean takes(String item) {
        Recipe r = current();
        return r != null && input(r).equals(item);
    }

    @Override
    public int room(String item) {
        return takes(item) ? room(IN, new ItemStack(Planting.item(item))) : 0;
    }

    @Override
    public int put(ItemStack stack) {
        return takes(Planting.id(stack.getItem())) ? put(IN, stack) : 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        ItemStack out = stack(OUT);
        if (!out.isEmpty() && Planting.id(out.getItem()).equals(item)) return take(OUT, n);
        return stray(item) ? take(IN, n) : ItemStack.EMPTY;
    }

    @Override
    public boolean stray(String item) {
        ItemStack in = stack(IN);
        return !in.isEmpty() && Planting.id(in.getItem()).equals(item) && current() != null && !takes(item);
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
        String id = r == null ? "" : r.id();
        if (!id.equals(on)) {
            on = id;
            progress = 0;
        }
        if (r == null || !roomFor(r)) return;
        var was = state(r);
        var now = Batches.run(was, r.spec(), outHolds(r), ticks, 0);
        int made = now.out()[0] - was.out()[0];
        if (made == 0 && now.progress() == was.progress()) return;
        progress = now.progress();
        if (made > 0) {
            hold(IN, Planting.item(input(r)), now.in()[0]);
            hold(OUT, made(r), now.out()[0]);
            BlockPos shop = workshop();
            if (shop != null && level instanceof ServerLevel sl) {
                dev.concord.settlement.Workshops.made(sl, shop, made(r), made, r.spec().time() / r.outputs().get(0).count(), r);
            }
        }
        setChanged();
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
