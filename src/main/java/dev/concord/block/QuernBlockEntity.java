package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.Baking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A quern's stock and work: wheat in, flour out. On its own it turns by itself; as a bakehouse's
 * station it only turns while a baker stands at it. There its flour is shared out by the
 * bakehouse's rules once, as a baker sees to it: so much of what's in the slot is kept to bake,
 * and the rest hasn't been shared out yet.
 */
public class QuernBlockEntity extends MachineBlockEntity {
    public static final int WHEAT = 0, FLOUR = 1;
    /** How long a baker's name stays up after their last turn of the stone (ticks). */
    private static final long IDLE = 20;

    private double progress;
    private int baking;
    private String worker = "";
    private long workedAt;
    /** When the stone last moved (game time); it shows as turning for a moment after. */
    private long turnedAt = Long.MIN_VALUE / 2;
    private static final long TURNING = 10;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return (int) Math.round(1000 * progress / dev.concord.settlement.Processes.baking().millTicks());
        }

        @Override
        public void set(int index, int value) {
        }

        @Override
        public int getCount() {
            return 1;
        }
    };

    public QuernBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.QUERN_ENTITY.get(), pos, state, 2);
    }

    @Override
    public ContainerData data() {
        return data;
    }

    void serverTick() {
        if (!(level instanceof ServerLevel sl)) return;
        if (bakehouse() == null) work(1, "");
        else if (!worker.isEmpty() && sl.getGameTime() - workedAt > IDLE) name("");
        boolean turning = sl.getGameTime() - turnedAt < TURNING;
        BlockState state = getBlockState();
        if (state.hasProperty(QuernBlock.WORKING) && state.getValue(QuernBlock.WORKING) != turning) {
            sl.setBlock(worldPosition, state.setValue(QuernBlock.WORKING, turning), 3);
        }
    }

    /** Whether there's milling to do: wheat in it, and room for the flour. */
    public boolean milling() {
        return count(WHEAT) > 0 && count(FLOUR) < HOLDS;
    }

    /** Worked for so many ticks: by a baker stood at it (who), or by itself. */
    public void work(double ticks, String who) {
        var was = new dev.concord.sim.process.Batches.State(new int[]{count(WHEAT)}, new int[]{count(FLOUR)}, 0, 0, progress);
        var now = dev.concord.sim.process.Batches.run(was, dev.concord.sim.process.Recipe.quern(dev.concord.settlement.Processes.baking()), HOLDS, ticks, 0);
        if (now.in()[0] != was.in()[0] || now.out()[0] != was.out()[0] || now.progress() != was.progress()) {
            hold(WHEAT, Items.WHEAT, now.in()[0]);
            hold(FLOUR, ConcordRegistry.FLOUR.get(), now.out()[0]);
            progress = now.progress();
            setChanged();
            if (level != null) turnedAt = level.getGameTime();
            BlockPos house = bakehouse();
            if (house != null && level instanceof ServerLevel sl) {
                dev.concord.settlement.Bakehouses.made(sl, house, ConcordRegistry.FLOUR.get(), now.out()[0] - was.out()[0], dev.concord.settlement.Processes.baking().millTicks());
            }
        }
        if (level != null) workedAt = level.getGameTime();
        name(who);
    }

    private void name(String who) {
        if (worker.equals(who)) return;
        worker = who;
        if (level != null) level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 2);
    }

    /** Who's milling at it right now, or nobody (empty). */
    public String worker() {
        return worker;
    }

    private void settle() {
        baking = Math.max(0, Math.min(baking, count(FLOUR)));
    }

    /** Flour the bakehouse's rules haven't shared out yet. */
    public int unsorted() {
        settle();
        return count(FLOUR) - baking;
    }

    /** So much of the flour not shared out yet stays to bake. */
    public void keep(int n) {
        baking += Math.max(0, Math.min(n, unsorted()));
        setChanged();
    }

    /** Flour waiting to go to an oven. */
    public int baking() {
        settle();
        return baking;
    }

    public ItemStack takeBaking(int n) {
        ItemStack out = take(FLOUR, Math.min(n, baking()));
        baking -= out.getCount();
        return out;
    }

    /** Takes flour that isn't kept to bake: it's leaving, by the rules that were just asked. */
    public ItemStack takeFresh(int n) {
        return take(FLOUR, Math.min(n, unsorted()));
    }

    @Override
    protected void moved() {
        baking = 0;
        progress = 0;
        name("");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putInt("baking", baking);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("progress")) progress = tag.getDouble("progress");
        if (tag.contains("baking")) baking = tag.getInt("baking");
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
