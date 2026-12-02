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
 * bakehouse's rules as it's taken: so much of what's in the slot has had that done already, and
 * so much of that is to bake.
 */
public class QuernBlockEntity extends MachineBlockEntity {
    public static final int WHEAT = 0, FLOUR = 1;
    /** How long a baker's name stays up after their last turn of the stone (ticks). */
    private static final long IDLE = 20;

    private double progress;
    private int sorted, baking;
    private String worker = "";
    private long workedAt;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(int index) {
            return (int) Math.round(1000 * progress / Baking.STANDARD.millTicks());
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
    }

    /** Whether there's milling to do: wheat in it, and room for the flour. */
    public boolean milling() {
        return count(WHEAT) > 0 && count(FLOUR) < HOLDS;
    }

    /** Worked for so many ticks: by a baker stood at it (who), or by itself. */
    public void work(double ticks, String who) {
        Baking.Quern was = new Baking.Quern(count(WHEAT), count(FLOUR), progress);
        Baking.Quern now = Baking.mill(was, HOLDS, ticks, Baking.STANDARD);
        if (!now.equals(was)) {
            hold(WHEAT, Items.WHEAT, now.wheat());
            hold(FLOUR, ConcordRegistry.FLOUR.get(), now.flour());
            progress = now.progress();
            setChanged();
            BlockPos house = bakehouse();
            if (house != null && level instanceof ServerLevel sl) {
                dev.concord.settlement.Bakehouses.made(sl, house, ConcordRegistry.FLOUR.get(), now.flour() - was.flour(), Baking.STANDARD.millTicks());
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
        sorted = Math.max(0, Math.min(sorted, count(FLOUR)));
        baking = Math.max(0, Math.min(baking, sorted));
    }

    /** Flour the bakehouse's rules haven't shared out yet. */
    public int unsorted() {
        settle();
        return count(FLOUR) - sorted;
    }

    /** So much more of the flour has been shared out: toBake of it stays to bake, the rest leaves. */
    public void sort(int n, int toBake) {
        settle();
        n = Math.max(0, Math.min(n, count(FLOUR) - sorted));
        sorted += n;
        baking += Math.max(0, Math.min(toBake, n));
        setChanged();
    }

    /** Flour waiting to go to an oven. */
    public int baking() {
        settle();
        return baking;
    }

    /** Flour waiting to be carried out of the bakehouse. */
    public int leaving() {
        settle();
        return sorted - baking;
    }

    public ItemStack takeBaking(int n) {
        ItemStack out = take(FLOUR, Math.min(n, baking()));
        baking -= out.getCount();
        sorted -= out.getCount();
        return out;
    }

    public ItemStack takeLeaving(int n) {
        ItemStack out = take(FLOUR, Math.min(n, leaving()));
        sorted -= out.getCount();
        return out;
    }

    @Override
    protected void moved() {
        sorted = 0;
        baking = 0;
        progress = 0;
        name("");
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("progress", progress);
        tag.putInt("sorted", sorted);
        tag.putInt("baking", baking);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("progress")) progress = tag.getDouble("progress");
        if (tag.contains("sorted")) sorted = tag.getInt("sorted");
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
