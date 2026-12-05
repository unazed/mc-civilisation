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
 * topped up each second, and without a batch's worth it can't start one. On its own it works by
 * itself (as a quern does); in a workshop only while a worker kneads at it.
 */
public class KneadingTroughBlockEntity extends MachineBlockEntity implements dev.concord.structure.Machine {
    public static final int FLOUR = 0, DOUGH = 1;
    public static final String ID = "concord:kneading_trough";
    /** A dough's flour and work if the recipes don't say: three flour in 0.03 h. */
    private static final Batches.Spec FALLBACK = new Batches.Spec(new int[]{3}, new int[]{1}, 0.03 * Recipe.WORK_PER_HOUR, 0);
    /** How long a worker's name stays up after they last kneaded (ticks). */
    private static final long IDLE = 20;
    /** The most water it keeps (L). */
    private static final double WATER_HOLDS = 4;

    private double progress, water;
    private String worker = "";
    private long workedAt;
    /** The tanks it draws from, looked for again every ten seconds. */
    private java.util.List<BlockPos> tanks = java.util.List.of();
    private long tanksAt = -1;
    /** When it last tried to fill up (game time): at most once a second. */
    private long toppedAt = -1;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            // 0 progress (‰), 1 the water it holds (mL), 2 a batch's (mL).
            return switch (index) {
                case 1 -> (int) Math.round(water * 1000);
                case 2 -> (int) Math.round(perBatch() * 1000);
                default -> (int) Math.round(1000 * progress / spec().time());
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
    public boolean dry() {
        double need = perBatch();
        if (need <= 0) return false;
        if (water < need - 1e-9 && level instanceof ServerLevel sl) {
            long now = sl.getGameTime();
            if (toppedAt < 0 || now < toppedAt || now - toppedAt >= 20) {
                toppedAt = now;
                topUp(sl);
            }
        }
        return water < need - 1e-9;
    }

    /** The water it holds (L). */
    public double water() {
        return water;
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        if (workshop() == null) work(1, "");
        else if (!worker.isEmpty() && sl.getGameTime() - workedAt > IDLE) name("");
    }

    /** Fills up from the tanks it draws from (fresh water only): when it's short of a batch's. */
    private void topUp(ServerLevel sl) {
        if (perBatch() <= 0 || water >= WATER_HOLDS - 0.01) return;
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
        setChanged();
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
        int most = perBatch() <= 0 ? Integer.MAX_VALUE : (int) Math.floor(water / perBatch() + 1e-9);
        var now = Batches.run(was, spec, Math.min(HOLDS, count(DOUGH) + most), ticks, 0);
        int made = now.out()[0] - was.out()[0];
        if (made == 0 && now.progress() == was.progress() && now.in()[0] == was.in()[0]) return;
        water = Math.max(0, water - made * perBatch());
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
        tag.putDouble("water", water);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("progress")) progress = tag.getDouble("progress");
        water = tag.getDouble("water");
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
