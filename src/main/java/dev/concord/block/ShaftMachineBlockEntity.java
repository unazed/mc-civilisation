package dev.concord.block;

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
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Any machine a shaft drives with one item in and one out (a stamp battery): what it does is its
 * recipes' (rotation effort, by the item in its input slot), and while it works it takes a fixed
 * torque off the shaft, the work done being that torque over the angle turned. Nobody works it by
 * hand. In a workshop its workers fill and empty it, as its flow says.
 */
public class ShaftMachineBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int IN = 0, OUT = 1;

    private final String machine;
    private final double torque;
    private double progress;
    /** The recipe the progress is on: a different one starts from nothing. */
    private String recipe = "";
    /** Taking its torque off the shaft right now (its load is on the network). */
    private boolean working;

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

    public ShaftMachineBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state, String machine, double torque) {
        super(type, pos, state, 2);
        this.machine = machine;
        this.torque = torque;
    }

    /** A kinetic part: Power learns when it loads or goes, so a network is cut at an unloaded edge. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    /** Its recipes: one item in, one out, done by a shaft. */
    public static List<Recipe> recipes(String machine) {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (r.machine().equals(machine) && r.effort().kind() == Recipe.Kind.ROTATION && r.inputs().size() == 1 && r.outputs().size() == 1) out.add(r);
        }
        return out;
    }

    /** The item ids its input slot takes. */
    public static List<String> takes(String machine) {
        List<String> out = new ArrayList<>();
        for (Recipe r : recipes(machine)) out.add(r.inputs().get(0).item());
        return out;
    }

    private Recipe recipeFor(String item) {
        for (Recipe r : recipes(machine)) if (r.inputs().get(0).item().equals(item)) return r;
        return null;
    }

    /** The recipe for what's in its input slot, or null. */
    private Recipe current() {
        ItemStack in = stack(IN);
        return in.isEmpty() ? null : recipeFor(Planting.id(in.getItem()));
    }

    /** Whether a shaft turns it: joined to anything kinetic. */
    public boolean powered() {
        if (level == null || level.isClientSide) return false;
        dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
        return n != null && n.size() > 1;
    }

    /** Taking its torque off the shaft: powered, with something to work. */
    public boolean working() {
        return working;
    }

    /** What it makes now holds room for another batch: its output slot empty or holding the same, with room. */
    private boolean roomFor(Recipe r) {
        ItemStack out = stack(OUT);
        String product = r.outputs().get(0).item();
        if (!out.isEmpty() && !Planting.id(out.getItem()).equals(product)) return false;
        return out.getCount() + (int) Math.round(r.outputs().get(0).count()) <= HOLDS;
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        Recipe r = current();
        if (r == null ? !recipe.isEmpty() : !r.id().equals(recipe)) {
            recipe = r == null ? "" : r.id();
            progress = 0;
        }
        boolean w = powered() && r != null && count(IN) >= Math.round(r.inputs().get(0).count()) && roomFor(r);
        if (w != working) {
            working = w;
            dev.concord.power.Power.update(sl, worldPosition, ((dev.concord.power.KineticBlock) getBlockState().getBlock()).part(sl, worldPosition, getBlockState()));
        }
        if (!w) return;
        dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
        double speed = n == null ? 0 : Math.abs(n.speed(worldPosition.asLong()));
        if (speed > 0) run(r, torque * speed * dev.concord.power.Power.DT);
    }

    /** So many joules into the batch. */
    private void run(Recipe r, double joules) {
        String inId = r.inputs().get(0).item(), outId = r.outputs().get(0).item();
        Item outItem = Planting.item(outId);
        var was = new Batches.State(new int[]{count(IN)}, new int[]{count(OUT)}, 0, 0, progress);
        var now = Batches.run(was, r.spec(), HOLDS, joules, 0);
        if (now.progress() == was.progress() && now.in()[0] == was.in()[0] && now.out()[0] == was.out()[0]) return;
        int used = was.in()[0] - now.in()[0], made = now.out()[0] - was.out()[0];
        if (level != null) {
            String group = dev.concord.settlement.Groups.groupOf(inId); // the flow's import is the group
            dev.concord.settlement.Workshops.counted(level, worldPosition, group != null ? group : inId, true, used);
            dev.concord.settlement.Workshops.counted(level, worldPosition, outId, false, made);
        }
        hold(IN, Planting.item(inId), now.in()[0]);
        hold(OUT, outItem, now.out()[0]);
        progress = now.progress();
        setChanged();
        BlockPos shop = workshop();
        // Off a shaft nobody's hours go into it: what it makes carries no work of its own.
        if (shop != null && made > 0 && level instanceof ServerLevel sl) dev.concord.settlement.Workshops.made(sl, shop, outItem, made, 0);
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
        if (recipeFor(item) == null) return 0;
        return room(IN, new ItemStack(Planting.item(item)));
    }

    @Override
    public int put(ItemStack stack) {
        return recipeFor(Planting.id(stack.getItem())) == null ? 0 : put(IN, stack);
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
    public double shaftPower() {
        if (!powered()) return Double.NaN;
        dev.concord.sim.kinetics.Network n = dev.concord.power.Power.networkAt(level, worldPosition);
        return torque * (n == null ? 0 : Math.abs(n.speed(worldPosition.asLong())));
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putString("recipe", recipe);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        progress = tag.getDouble("progress");
        recipe = tag.getString("recipe");
    }
}
