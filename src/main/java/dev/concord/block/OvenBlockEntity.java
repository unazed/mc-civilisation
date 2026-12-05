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
 * An oven's stock and work (slice 2 of heat): flour in, bread out, baked on heat from a firebox it
 * touches. It has a temperature (Heat); at or above its recipe's (180 °C) and with flour and room it
 * bakes, the loaves taking heat as they go (more the hotter it is), a loaf done when it's had its
 * recipe's heat. The dough takes water too (the recipe's litres a loaf): it keeps a few litres,
 * topped up each second from fresh water in tanks against it or in its workshop's space or against
 * that, and without a loaf's worth it doesn't bake. On its own or as a workshop's machine alike.
 * Numbers are placeholders.
 */
public class OvenBlockEntity extends MachineBlockEntity implements HeatBody, dev.concord.structure.Machine {
    public static final int FLOUR = 0, BREAD = 1;
    /** Its mass (J/K: an iron box of about 30 kg), its loss to the room (W/K), and what the loaves take a kelvin above 100 °C (W/K). */
    private static final double CAPACITY = 1.5e4, LOSS = 15, LOAD = 60, DOUGH = 373.15;
    /** A loaf's heat (J) and the least it bakes at (°C) if the recipes don't say. */
    private static final Batches.Spec FALLBACK = new Batches.Spec(new int[]{3}, new int[]{1}, 200_000, 0);
    private static final double MIN_C = 180;

    private double temperature = Double.NaN, progress, draw;
    /** The water it holds for dough (L), and the most it holds. */
    private double water;
    private static final double WATER_HOLDS = 4;
    /** The tanks it draws from, looked for again every ten seconds. */
    private java.util.List<BlockPos> tanks = java.util.List.of();
    private long tanksAt = -1;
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

    /** A loaf's water (L) by its recipe; 0 if it takes none. */
    private static double perLoaf() {
        return dev.concord.settlement.Processes.litres("concord:oven", Recipe.Kind.HEAT, "water");
    }

    /** Short of a loaf's water: it can't bake. */
    public boolean dry() {
        double need = perLoaf();
        return need > 0 && water < need - 1e-9;
    }

    /** The water it holds for dough (L). */
    public double water() {
        return water;
    }

    /** Fills up from the tanks it draws from (fresh water only). */
    private void topUp() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || perLoaf() <= 0 || water >= WATER_HOLDS - 0.01) return;
        long now = sl.getGameTime();
        if (tanksAt < 0 || now < tanksAt || now - tanksAt >= 200) {
            tanksAt = now;
            java.util.Set<BlockPos> found = new java.util.LinkedHashSet<>();
            for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values()) {
                BlockPos q = worldPosition.relative(d);
                if (sl.isLoaded(q) && sl.getBlockEntity(q) instanceof TankBlockEntity) found.add(q);
            }
            BlockPos shop = workshop();
            if (shop != null) found.addAll(dev.concord.settlement.Workshops.tanks(sl, shop));
            tanks = java.util.List.copyOf(found);
        }
        if (tanks.isEmpty()) return;
        // Fresh water's a kilogram a litre near enough.
        water += dev.concord.liquid.LiquidStores.drawFresh(sl, tanks, dev.concord.sim.Thirst.FRESH, WATER_HOLDS - water);
    }

    private boolean baking() {
        Batches.Spec s = spec();
        return !dry() && temperature() - 273.15 >= minimum() && Batches.ready(
                new Batches.State(new int[]{count(FLOUR)}, new int[]{count(BREAD)}, 0, 0, progress), s, HOLDS);
    }

    /** What loaves would take now (W), baking or not. */
    @Override
    public double drive() {
        return LOAD * Math.max(0, temperature() - DOUGH);
    }

    @Override
    public double heatIn() {
        draw = baking() ? drive() : 0;
        return -draw;
    }

    @Override
    public void heated(double seconds) {
        topUp();
        boolean on = draw > 0;
        if (on) {
            var was = new Batches.State(new int[]{count(FLOUR)}, new int[]{count(BREAD)}, 0, 0, progress);
            var now = Batches.run(was, spec(), HOLDS, draw * seconds, 0);
            int made = now.out()[0] - was.out()[0];
            water = Math.max(0, water - made * perLoaf());
            if (level != null) {
                dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:flour", true, was.in()[0] - now.in()[0]);
                dev.concord.settlement.Workshops.counted(level, worldPosition, "minecraft:bread", false, made);
            }
            hold(FLOUR, ConcordRegistry.FLOUR.get(), now.in()[0]);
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
        out.put("concord:flour", count(FLOUR));
        out.put("minecraft:bread", count(BREAD));
        return out;
    }

    @Override
    public int room(String item) {
        return item.equals("concord:flour") ? room(FLOUR, new ItemStack(ConcordRegistry.FLOUR.get())) : 0;
    }

    @Override
    public int put(ItemStack stack) {
        return stack.is(ConcordRegistry.FLOUR.get()) ? put(FLOUR, stack) : 0;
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
        tag.putDouble("water", water);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        progress = tag.getDouble("progress");
        water = tag.getDouble("water");
    }
}
