package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.process.Batches;
import dev.concord.sim.process.Recipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A kneading trough's stock and work: flour and water in, dough out, by hand. The water comes from
 * fresh water in tanks against it, or in its workshop's space or against that: it keeps a few litres,
 * and without a batch's worth it can't start one (FluidSlot: piped or from a tank against it, else
 * carried to it). It's kneaded by hand: by a worker in a workshop, on its own by a player stood at
 * its open screen.
 */
public class KneadingTroughBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine, dev.concord.liquid.PipeFeed {
    public static final int FLOUR = 0, DOUGH = 1;
    public static final String ID = "concord:kneading_trough";
    /** A dough's flour and work if the recipes don't say: three flour in 0.03 h. */
    private static final Batches.Spec FALLBACK = new Batches.Spec(new int[]{3}, new int[]{1}, 0.03 * Recipe.WORK_PER_HOUR, 0);
    /** How long a worker's name stays up after they last kneaded (ticks). */
    private static final long IDLE = 20;
    /** The most water it keeps (L). */
    private static final double WATER_HOLDS = 4;

    private double progress;
    private final FluidSlot water = new FluidSlot("water", WATER_HOLDS);
    private String worker = "";
    private long workedAt;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            // 0 progress (‰), 1 the water it holds (mL), 2 a batch's (mL), 3 the most it holds (mL), 4 its water's temperature (tenths of a °C).
            return switch (index) {
                case 1 -> (int) Math.round(water.held() * 1000);
                case 2 -> (int) Math.round(perBatch() * 1000);
                case 3 -> (int) Math.round(WATER_HOLDS * 1000);
                case 4 -> (int) Math.round((water.lot().kelvin() - 273.15) * 10);
                default -> (int) Math.round(1000 * progress / spec().time());
            };
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 5;
        }
    };

    public KneadingTroughBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.KNEADING_TROUGH_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    private static Batches.Spec spec() {
        return dev.concord.settlement.Processes.spec(ID, Recipe.Kind.WORKER, FALLBACK);
    }

    /** A batch's water (L) by its recipe; 0 if it takes none. */
    private static double perBatch() {
        return dev.concord.settlement.Processes.litres(ID, Recipe.Kind.WORKER, "water");
    }

    /** Short of a batch's water, even after filling up: it can't knead. */
    @Override
    public boolean dry() {
        return water.shortOf(this, perBatch());
    }

    /** The water it holds (L). */
    public double water() {
        return water.held();
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        water.settle(sl, worldPosition);
        if (workshop() == null && tended()) work(1, tender());
        else if (!worker.isEmpty() && sl.getGameTime() - workedAt > IDLE) name("");
    }

    // ---- in the pipes ----

    @Override
    public FluidSlot fluidSlot() {
        return water;
    }

    /** Pipes join it on any side: a sink of fresh water while its slot has room (liquid/MachinePorts). */
    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("water", dev.concord.sim.flows.Cells.ALL);
    }

    @Override
    public dev.concord.sim.flows.Feed feed() {
        return new dev.concord.sim.flows.Feed(false, FluidSlot.PIPED, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    // ---- as a workshop machine ----

    @Override
    public java.util.Map<String, Integer> holds() {
        return java.util.Map.of("concord:flour", count(FLOUR), "concord:dough", count(DOUGH));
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
        return item.equals("concord:dough") ? take(DOUGH, n) : ItemStack.EMPTY;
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
        return !dry() && Batches.ready(new Batches.State(new int[]{count(FLOUR)}, new int[]{count(DOUGH)}, 0, 0, progress), spec(), HOLDS);
    }

    /** Worked for so many ticks: by a worker stood at it (who), or by itself. */
    @Override
    public void work(double ticks, String who) {
        if (level != null) workedAt = level.getGameTime();
        name(who);
        if (dry()) return;
        Batches.Spec spec = spec();
        var was = new Batches.State(new int[]{count(FLOUR)}, new int[]{count(DOUGH)}, 0, 0, progress);
        // No further than the water lets it: a batch at a time past what it holds.
        int room = perBatch() <= 0 ? HOLDS : Math.min(HOLDS, count(DOUGH) + (int) Math.floor(water.held() / perBatch() + 1e-9));
        var now = Batches.run(was, spec, room, ticks, 0);
        int made = now.out()[0] - was.out()[0];
        if (made == 0 && now.progress() == was.progress() && now.in()[0] == was.in()[0]) return;
        water.take(made * perBatch());
        if (level != null) {
            dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:flour", true, was.in()[0] - now.in()[0]);
            dev.concord.settlement.Workshops.counted(level, worldPosition, "concord:dough", false, made);
        }
        hold(FLOUR, ConcordRegistry.FLOUR.get(), now.in()[0]);
        hold(DOUGH, ConcordRegistry.DOUGH.get(), now.out()[0]);
        progress = now.progress();
        setChanged();
        BlockPos shop = workshop();
        if (shop != null && made > 0 && level instanceof ServerLevel sl) {
            dev.concord.settlement.Workshops.made(sl, shop, ConcordRegistry.DOUGH.get(), made, spec.time());
        }
    }

    private void name(String who) {
        if (worker.equals(who)) return;
        worker = who;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Who's kneading at it right now, or nobody (empty). */
    public String worker() {
        return worker;
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        water.save(tag, "water");
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("progress")) progress = tag.getDouble("progress");
        water.load(tag, "water");
        if (tag.contains("worker")) worker = tag.getString("worker");
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** All a client needs of it outside its screen: who's at it. */
    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        CompoundTag tag = new CompoundTag();
        tag.putString("worker", worker);
        return tag;
    }
}
