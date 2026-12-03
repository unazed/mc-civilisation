package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.settlement.Bakehouses;
import dev.concord.sim.Baking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An oven's stock and work: flour and fuel in, bread out. Once it has both it bakes by itself,
 * on its own or as a bakehouse's station. Its heat is its own: what a fuel burns past the loaf
 * it was lit for stays for the next.
 */
public class OvenBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int FLOUR = 0, FUEL = 1, BREAD = 2;

    private double burn, progress;
    /** What the fuel last lit burns for: the flame's full height. */
    private int lit;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return switch (index) {
                case 0 -> (int) Math.round(1000 * progress / dev.concord.settlement.Processes.baking().bakeTicks());
                case 1 -> burn <= 0 ? 0 : (int) Math.round(1000 * Math.min(1, burn / (lit > 0 ? lit : burn)));
                default -> (int) Math.min(Short.MAX_VALUE, Math.floor(burn / dev.concord.settlement.Processes.baking().burnPerLoaf()));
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
        super(ConcordRegistry.OVEN_ENTITY.get(), pos, state, 3);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    void serverTick() {
        ItemStack fuel = stack(FUEL);
        var was = new dev.concord.sim.process.Batches.State(new int[]{count(FLOUR)}, new int[]{count(BREAD)}, fuel.getCount(), burn, progress);
        int fuelBurn = fuel.isEmpty() ? 0 : Bakehouses.burn(fuel.getItem());
        var now = dev.concord.sim.process.Batches.run(was, dev.concord.sim.process.Recipe.oven(dev.concord.settlement.Processes.baking()), HOLDS, 1, fuelBurn);
        showLit(now.progress() != was.progress() || now.out()[0] != was.out()[0]);
        if (now.in()[0] == was.in()[0] && now.out()[0] == was.out()[0] && now.fuel() == was.fuel()
                && now.burn() == was.burn() && now.progress() == was.progress()) return;
        if (now.fuel() < was.fuel()) {
            take(FUEL, was.fuel() - now.fuel());
            lit = fuelBurn;
        }
        if (level != null) {
            dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:flour", true, was.in()[0] - now.in()[0]);
            dev.concord.settlement.Workshops.counted(level, worldPosition, dev.concord.settlement.Workshops.FUEL, true, was.fuel() - now.fuel());
            dev.concord.settlement.Workshops.counted(level, worldPosition, "minecraft:bread", false, now.out()[0] - was.out()[0]);
        }
        hold(FLOUR, ConcordRegistry.FLOUR.get(), now.in()[0]);
        hold(BREAD, Items.BREAD, now.out()[0]);
        burn = now.burn();
        progress = now.progress();
        setChanged();
        BlockPos house = bakehouse();
        if (house != null && level instanceof net.minecraft.server.level.ServerLevel sl) {
            Bakehouses.made(sl, house, Items.BREAD, now.out()[0] - was.out()[0], dev.concord.settlement.Processes.baking().bakeTicks());
        }
    }

    private void showLit(boolean baking) {
        if (level == null || level.isClientSide) return;
        BlockState state = getBlockState();
        if (state.hasProperty(OvenBlock.LIT) && state.getValue(OvenBlock.LIT) != baking) {
            level.setBlock(worldPosition, state.setValue(OvenBlock.LIT, baking), 3);
        }
    }

    // ---- as a workshop machine ----

    /** Loaves' fuel an oven is fuelled for past the flour in it, so it isn't fed a coal at a time. */
    private static final int SPARE_LOAVES = 4;

    @Override
    public java.util.Map<String, Integer> holds() {
        java.util.Map<String, Integer> out = new java.util.HashMap<>();
        out.put("concord:flour", count(FLOUR));
        out.put("minecraft:bread", count(BREAD));
        ItemStack fuel = stack(FUEL);
        if (!fuel.isEmpty()) out.put(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(fuel.getItem()).toString(), fuel.getCount());
        return out;
    }

    @Override
    public int room(String item) {
        if (item.equals("concord:flour")) return room(FLOUR, new ItemStack(ConcordRegistry.FLOUR.get()));
        var it = net.minecraft.core.registries.BuiltInRegistries.ITEM.get(net.minecraft.resources.ResourceLocation.parse(item));
        int lasts = Bakehouses.burn(it);
        if (lasts <= 0) return 0;
        // Only the fuel it's short of: for the flour in it and a few loaves more, past its heat and what's in it.
        var r = dev.concord.settlement.Processes.baking();
        double need = (count(FLOUR) / (double) r.flourPerLoaf() + SPARE_LOAVES) * r.burnPerLoaf() - fire();
        int items = (int) Math.ceil(Math.max(0, need) / lasts);
        return Math.min(items, room(FUEL, new ItemStack(it)));
    }

    @Override
    public int put(ItemStack stack) {
        if (stack.is(ConcordRegistry.FLOUR.get())) return put(FLOUR, stack);
        return Bakehouses.burn(stack.getItem()) > 0 ? put(FUEL, stack) : 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        return item.equals("minecraft:bread") ? take(BREAD, n) : ItemStack.EMPTY;
    }

    @Override
    public int size() {
        return HOLDS;
    }

    /** The burn it has to hand: its heat, and what the fuel in it would give. */
    public double fire() {
        ItemStack fuel = stack(FUEL);
        return burn + (fuel.isEmpty() ? 0 : (double) Bakehouses.burn(fuel.getItem()) * fuel.getCount());
    }

    /** Heat left (ticks of burn). */
    public double burn() {
        return burn;
    }

    /** As a baker fuelling it sees it. */
    public Baking.Fire asFire() {
        return new Baking.Fire(count(FLOUR), HOLDS - count(FLOUR), fire());
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("burn", burn);
        tag.putDouble("progress", progress);
        tag.putInt("lit", lit);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        burn = tag.getDouble("burn");
        progress = tag.getDouble("progress");
        lit = tag.getInt("lit");
    }
}
