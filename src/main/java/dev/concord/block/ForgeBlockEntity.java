package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import dev.concord.settlement.Planting;
import dev.concord.sim.process.Batches;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * A forge's stock and work (the owner's ask, 2026-12-22: the smithy is an anvil and a forge): metal
 * in, the same metal out hot enough to work, on heat from a firebox it touches, as an oven bakes. What
 * it heats is its recipes' (heat effort, one item in and one out, by the item in its input slot);
 * at or above the recipe's temperature, with metal and room, the metal takes heat (more the hotter
 * the hearth) and a piece is done when it has had its recipe's. On its own or as a workshop's machine
 * alike. A hearth is open to its fire, so it runs far hotter than an oven on the same firebox, and a
 * blower at the firebox is what gets it there quickly.
 */
public class ForgeBlockEntity extends MachineBlockEntity implements HeatBody, dev.concord.structure.Machine {
    public static final int IN = 0, OUT = 1;
    public static final String ID = "concord:forge";
    /**
     * Its mass (J/K: a bed of coals in a brick rim, little to warm), its loss to the room (W/K), what
     * the metal takes a kelvin above where it starts to take heat (W/K), and what its open hearth lets
     * through from the fire under it (W/K: far more than an oven's, the coals lying in the fire's own
     * draught). It follows its fire, some 150 K behind: a bare firebox lit cold is four minutes bringing
     * it to copper's annealing heat (a chimney or a blower much quicker), and a piece then heats in about
     * twenty seconds. Copper is worked soft, not red: 400 °C is where it anneals.
     */
    private static final double CAPACITY = 8e3, LOSS = 12, LOAD = 40, FROM = 473.15, HEARTH = 60;
    /** The least it works at (°C) if no recipe says. */
    private static final double MIN_C = 400;

    private double temperature = Double.NaN, progress, draw;
    private String recipe = "";
    private final Readings readings = new Readings(1);

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            Recipe r = current();
            return switch (index) {
                case 0 -> r == null ? 0 : (int) Math.round(1000 * progress / r.spec().time());
                case 1 -> (int) Math.round(temperature() - 273.15);
                default -> (int) Math.round(minimum());
            };
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 3;
        }
    };

    public ForgeBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.FORGE_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) Heat.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) Heat.remove(level, worldPosition);
    }

    /** Its recipes: one item in, one out, done by heat. */
    public static List<Recipe> recipes() {
        List<Recipe> out = new ArrayList<>();
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (r.machine().equals(ID) && r.effort().kind() == Recipe.Kind.HEAT && r.inputs().size() == 1 && r.outputs().size() == 1) out.add(r);
        }
        return out;
    }

    /** What its input slot takes (item ids): its recipes are the server's, so they go with its menu. */
    public static List<String> takes() {
        List<String> out = new ArrayList<>();
        for (Recipe r : recipes()) out.add(r.inputs().get(0).item());
        return out;
    }

    private static Recipe recipeFor(String item) {
        for (Recipe r : recipes()) if (r.inputs().get(0).item().equals(item)) return r;
        return null;
    }

    /** The recipe for what's in its input slot, or null. */
    private Recipe current() {
        ItemStack in = stack(IN);
        return in.isEmpty() ? null : recipeFor(Planting.id(in.getItem()));
    }

    /** The least it works at (°C): what's on it, else the least of its recipes. */
    @Override
    public double minimum() {
        Recipe r = current();
        if (r != null && !Double.isNaN(r.effort().temperature())) return r.effort().temperature();
        double least = Double.NaN;
        for (Recipe q : recipes()) {
            double t = q.effort().temperature();
            if (!Double.isNaN(t) && (Double.isNaN(least) || t < least)) least = t;
        }
        return Double.isNaN(least) ? MIN_C : least;
    }

    // ---- heat ----

    @Override
    public double temperature() {
        if (Double.isNaN(temperature) && level != null) temperature = Heat.ambient(level, worldPosition);
        return Double.isNaN(temperature) ? 288.15 : temperature;
    }

    @Override
    public void temperature(double kelvin) {
        temperature = kelvin;
    }

    @Override
    public double capacity() {
        return CAPACITY;
    }

    @Override
    public double loss() {
        return LOSS;
    }

    @Override
    public double contact() {
        return HEARTH;
    }

    private Batches.State state() {
        return new Batches.State(new int[]{count(IN)}, new int[]{count(OUT)}, 0, 0, progress);
    }

    /** What it makes has room for another: its output slot empty or holding the same. */
    private boolean roomFor(Recipe r) {
        ItemStack out = stack(OUT);
        return out.isEmpty() || Planting.id(out.getItem()).equals(r.outputs().get(0).item());
    }

    private boolean heating(Recipe r) {
        return r != null && roomFor(r) && temperature() - 273.15 >= minimum() && Batches.ready(state(), r.spec(), HOLDS);
    }

    /** What metal on it would take now (W), heating or not. */
    @Override
    public double drive() {
        return LOAD * Math.max(0, temperature() - FROM);
    }

    @Override
    public double heatIn() {
        Recipe r = current();
        if (r == null ? !recipe.isEmpty() : !r.id().equals(recipe)) {
            recipe = r == null ? "" : r.id();
            progress = 0;
        }
        draw = heating(r) ? drive() : 0;
        return -draw;
    }

    @Override
    public void heated(double seconds) {
        Recipe r = current();
        boolean on = draw > 0 && r != null;
        if (on) {
            String inId = r.inputs().get(0).item(), outId = r.outputs().get(0).item();
            var was = state();
            var now = Batches.run(was, r.spec(), HOLDS, draw * seconds, 0);
            int made = now.out()[0] - was.out()[0];
            if (level != null) {
                dev.concord.settlement.Workshops.counted(level, worldPosition, inId, true, was.in()[0] - now.in()[0]);
                dev.concord.settlement.Workshops.counted(level, worldPosition, outId, false, made);
            }
            hold(IN, Planting.item(inId), now.in()[0]);
            hold(OUT, Planting.item(outId), now.out()[0]);
            progress = now.progress();
            BlockPos shop = workshop();
            // The fire does it: nobody's hours go into a heated piece.
            if (shop != null && made > 0 && level instanceof net.minecraft.server.level.ServerLevel sl) {
                dev.concord.settlement.Workshops.made(sl, shop, Planting.item(outId), made, 0);
            }
        }
        showLit(on);
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature() - 273.15);
        sync();
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    /** The temperature clients last heard (K): a block update is sent when it moves a degree. */
    private double synced = Double.NaN;

    private void sync() {
        if (level == null || level.isClientSide) return;
        double t = temperature();
        if (!Double.isNaN(synced) && Math.abs(t - synced) < 1) return;
        synced = t;
        level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    @Override
    public net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener> getUpdatePacket() {
        return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
    }

    /** All a client needs of it outside its screen: how hot it is (the thermometer reads it). */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putDouble("temperature", temperature());
        return tag;
    }

    @Override
    public void handleUpdateTag(CompoundTag tag, HolderLookup.Provider registries) {
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
    }

    @Override
    public void onDataPacket(net.minecraft.network.Connection net, net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket pkt,
                             HolderLookup.Provider registries) {
        handleUpdateTag(pkt.getTag(), registries);
    }

    private void showLit(boolean on) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (state.hasProperty(ForgeBlock.LIT) && state.getValue(ForgeBlock.LIT) != on) {
            level.setBlock(worldPosition, state.setValue(ForgeBlock.LIT, on), 3);
        }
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
        return recipeFor(item) == null ? 0 : room(IN, new ItemStack(Planting.item(item)));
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
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
        tag.putDouble("progress", progress);
        tag.putString("recipe", recipe);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        progress = tag.getDouble("progress");
        recipe = tag.getString("recipe");
    }
}
