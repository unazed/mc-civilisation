package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import dev.concord.sim.process.Batches;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An oven's stock and work (slice 2 of heat): dough in (from a kneading trough), bread out, baked on
 * heat from a firebox it touches. It has a temperature (Heat); at or above its recipe's (180 °C) and
 * with dough and room it bakes, the loaves taking heat as they go (more the hotter it is), a loaf done
 * when it's had its recipe's heat. On its own or as a workshop's machine alike. Numbers are
 * placeholders.
 */
public class OvenBlockEntity extends MachineBlockEntity implements HeatBody, dev.concord.structure.Machine {
    public static final int DOUGH = 0, BREAD = 1;
    /**
     * Its mass (J/K: an iron box with a brick hearth), its loss to the room (W/K), what the loaves take a
     * kelvin above 100 °C (W/K), and what its hearth lets through from the fire under it (W/K). Set so a
     * fire of 1100 to 1200 °C bakes it at about 215 °C, a loaf in about 28 s, hot in about ten minutes.
     */
    private static final double CAPACITY = 3e4, LOSS = 15, LOAD = 60, BOIL = 373.15, HEARTH = 11;
    /** A loaf's heat (J) and the least it bakes at (°C) if the recipes don't say. */
    private static final Batches.Spec FALLBACK = new Batches.Spec(new int[]{1}, new int[]{1}, 200_000, 0);
    private static final double MIN_C = 180;

    private double temperature = Double.NaN, progress, draw;
    private final Readings readings = new Readings(1);

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> (int) Math.round(1000 * progress / spec().time());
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

    public OvenBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.OVEN_ENTITY.get(), pos, state, 2);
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

    private static Batches.Spec spec() {
        return dev.concord.settlement.Processes.spec("concord:oven", Recipe.Kind.HEAT, FALLBACK);
    }

    /** The least it bakes at (°C). */
    @Override
    public double minimum() {
        return least();
    }

    public static double least() {
        for (Recipe r : dev.concord.settlement.Processes.all()) {
            if (r.machine().equals("concord:oven") && r.effort().kind() == Recipe.Kind.HEAT && !Double.isNaN(r.effort().temperature())) {
                return r.effort().temperature();
            }
        }
        return MIN_C;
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

    private boolean baking() {
        Batches.Spec s = spec();
        return temperature() - 273.15 >= minimum() && Batches.ready(
                new Batches.State(new int[]{count(DOUGH)}, new int[]{count(BREAD)}, 0, 0, progress), s, HOLDS);
    }

    /** What loaves would take now (W), baking or not. */
    @Override
    public double drive() {
        return LOAD * Math.max(0, temperature() - BOIL);
    }

    @Override
    public double heatIn() {
        draw = baking() ? drive() : 0;
        return -draw;
    }

    @Override
    public void heated(double seconds) {
        boolean on = draw > 0;
        if (on) {
            var was = new Batches.State(new int[]{count(DOUGH)}, new int[]{count(BREAD)}, 0, 0, progress);
            var now = Batches.run(was, spec(), HOLDS, draw * seconds, 0);
            int made = now.out()[0] - was.out()[0];
            if (level != null) {
                dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:dough", true, was.in()[0] - now.in()[0]);
                dev.concord.settlement.Workshops.counted(level, worldPosition, "minecraft:bread", false, made);
            }
            hold(DOUGH, ConcordRegistry.DOUGH.get(), now.in()[0]);
            hold(BREAD, Items.BREAD, now.out()[0]);
            progress = now.progress();
            BlockPos shop = workshop();
            if (shop != null && made > 0 && level instanceof net.minecraft.server.level.ServerLevel sl) {
                dev.concord.settlement.Workshops.made(sl, shop, Items.BREAD, made, dev.concord.settlement.Processes.baking().bakeTicks());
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

    /** Heat the loaves took over the last second (W). */
    public double draw() {
        return draw;
    }

    private void showLit(boolean baking) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (state.hasProperty(OvenBlock.LIT) && state.getValue(OvenBlock.LIT) != baking) {
            level.setBlock(worldPosition, state.setValue(OvenBlock.LIT, baking), 3);
        }
    }

    // ---- as a workshop machine ----

    @Override
    public java.util.Map<String, Integer> holds() {
        java.util.Map<String, Integer> out = new java.util.HashMap<>();
        out.put("concord:dough", count(DOUGH));
        out.put("minecraft:bread", count(BREAD));
        return out;
    }

    @Override
    public int room(String item) {
        return item.equals("concord:dough") ? room(DOUGH, new ItemStack(ConcordRegistry.DOUGH.get())) : 0;
    }

    @Override
    public int put(ItemStack stack) {
        return stack.is(ConcordRegistry.DOUGH.get()) ? put(DOUGH, stack) : 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        return item.equals("minecraft:bread") ? take(BREAD, n) : ItemStack.EMPTY;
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
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        progress = tag.getDouble("progress");
    }
}
