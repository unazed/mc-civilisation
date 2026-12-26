package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.settlement.Mint;
import dev.concord.settlement.Planting;
import dev.concord.sim.process.Batches;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.List;
import java.util.Map;

/**
 * A coining bench's stock and work (the owner's yes, 2026-12-22): billets in, coins out, struck by hand; its
 * recipes are of worker effort, one thing in and one out, and the billet on it says which. A coin's struck with
 * the design of the settlement it stands in (settlement/Mint), or plain outside any. A bench with coins of an
 * older design on it waits for them to be taken.
 */
public class CoiningBenchBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int IN = 0, OUT = 1;
    public static final String ID = "concord:coining_bench";

    private double progress;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Recipe r = current();
            return r == null ? 0 : (int) Math.round(1000 * progress / r.spec().time());
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 1;
        }
    };

    public CoiningBenchBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.COINING_BENCH_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    private static List<Recipe> recipes() {
        return dev.concord.settlement.Processes.all().stream().filter(r -> r.machine().equals(ID) && r.effort().kind() == Recipe.Kind.WORKER
                && r.inputs().size() == 1 && r.outputs().size() == 1).sorted(java.util.Comparator.comparing(Recipe::id)).toList();
    }

    /** What goes with its menu: the items its slot takes. */
    public static List<String> takes() {
        return recipes().stream().map(r -> r.inputs().get(0).item()).distinct().toList();
    }

    /** The recipe of what's on it, or null. */
    private Recipe current() {
        ItemStack in = stack(IN);
        if (in.isEmpty()) return null;
        String id = Planting.id(in.getItem());
        for (Recipe r : recipes()) if (r.inputs().get(0).item().equals(id)) return r;
        return null;
    }

    /** What a recipe strikes here now, one of it. */
    private ItemStack struck(Recipe r) {
        ItemStack one = new ItemStack(Planting.item(r.outputs().get(0).item()));
        return level instanceof ServerLevel sl ? Mint.stamp(sl, worldPosition, one) : one;
    }

    private Batches.State state(Recipe r) {
        return new Batches.State(new int[]{count(IN)}, new int[]{count(OUT)}, 0, 0, progress);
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

    @Override
    public int room(String item) {
        return takes().contains(item) ? room(IN, new ItemStack(Planting.item(item))) : 0;
    }

    @Override
    public int put(ItemStack stack) {
        return takes().contains(Planting.id(stack.getItem())) ? put(IN, stack) : 0;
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
        return r != null && room(OUT, struck(r)) > 0 && Batches.ready(state(r), r.spec(), HOLDS);
    }

    /** Worked for so many ticks: by a worker stood at it (who), or by a player at its screen. */
    @Override
    public void work(double ticks, String who) {
        Recipe r = current();
        if (r == null) {
            progress = 0;
            return;
        }
        ItemStack coin = struck(r);
        if (room(OUT, coin) <= 0) return;
        var was = state(r);
        var now = Batches.run(was, r.spec(), HOLDS, ticks, 0);
        int made = now.out()[0] - was.out()[0];
        if (made == 0 && now.progress() == was.progress() && now.in()[0] == was.in()[0]) return;
        hold(IN, stack(IN).getItem(), now.in()[0]);
        progress = now.progress();
        if (made > 0) {
            put(OUT, coin.copyWithCount(made));
            if (level instanceof ServerLevel sl) {
                Mint.struck(sl, worldPosition, made);
                BlockPos shop = workshop();
                if (shop != null) dev.concord.settlement.Workshops.made(sl, shop, coin.getItem(), made, r.spec().time() / r.outputs().get(0).count(), r);
            }
        }
        setChanged();
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        progress = tag.getDouble("progress");
    }
}
