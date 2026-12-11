package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.liquid.Gasholders;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.flows.Parcel;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * One block of a gasholder: its share of the gas its holder has (a parcel: how warm it is and what
 * it carries with its mass; the holder's is spread evenly over its blocks, so one broken loses only its own), and which way its holder's turned, taking gas
 * or giving it. In the pipes it's a feed of coal gas, a sink while it takes and a source while it
 * gives (GasholderPorts sets it each tick and turns it).
 */
public class GasholderBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed {
    private Parcel lot = Parcel.none(Fluid.COAL_GAS.name());
    private boolean giving;

    public GasholderBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.GASHOLDER_ENTITY.get(), pos, state);
    }

    public double kg() {
        return lot.kg();
    }

    public Parcel lot() {
        return lot;
    }

    public void lot(Parcel held) {
        lot = held.part(Gasholders.KG);
        setChanged();
    }

    public boolean giving() {
        return giving;
    }

    /** Turned to give or to take: the pipes build it afresh. */
    public void giving(boolean gives) {
        if (giving == gives) return;
        giving = gives;
        setChanged();
        if (level != null && !level.isClientSide) dev.concord.liquid.Liquids.changed(level, worldPosition);
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(Fluid.COAL_GAS.name(), Cells.ALL);
    }

    @Override
    public Feed feed() {
        return new Feed(giving, Gasholders.MOST, 0, Fluid.AMBIENT, null);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            dev.concord.liquid.Liquids.add(level, worldPosition);
            Gasholders.touched(level);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) {
            dev.concord.liquid.Liquids.remove(level, worldPosition);
            Gasholders.touched(level);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("kg", lot.kg());
        long[] bits = new long[lot.kept().length];
        for (int i = 0; i < bits.length; i++) bits[i] = Double.doubleToLongBits(lot.kept()[i]);
        tag.putLongArray("lot", bits);
        tag.putBoolean("giving", giving);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        long[] bits = tag.getLongArray("lot");
        double[] kept = new double[bits.length];
        for (int i = 0; i < bits.length; i++) kept[i] = Double.longBitsToDouble(bits[i]);
        // Before it kept a parcel it kept kilograms: clean gas, as warm as outside.
        lot = bits.length >= 2 ? Parcel.kept(Fluid.COAL_GAS.name(), kept) : Parcel.of(Fluid.COAL_GAS.name(), Math.max(0, tag.getDouble("kg")), Fluid.AMBIENT);
        giving = tag.getBoolean("giving");
    }
}
