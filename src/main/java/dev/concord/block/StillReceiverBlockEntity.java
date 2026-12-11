package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.PipeFlood;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A receiver: what its still ran into it (kg, at a temperature), let out as a source of its cut's
 * liquid on every face, its reservoir held at the foot of what it holds (StillPorts) so it drains only
 * as the pipes draw.
 */
public class StillReceiverBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /** What it holds at most (kg). */
    public static final double HOLDS = 120;
    private double held, kelvin = 288.15, drawn;

    public StillReceiverBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.STILL_RECEIVER_ENTITY.get(), pos, state);
    }

    public String fluid() {
        return StillReceiverBlock.fluid(getBlockState());
    }

    public double held() {
        return held;
    }

    public double kelvin() {
        return kelvin;
    }

    public double room() {
        return Math.max(0, HOLDS - held);
    }

    /** Distillate run in (kg) at a temperature (K); returns what it took. */
    public double fill(double kg, double k) {
        double took = Math.min(room(), Math.max(0, kg));
        if (took <= 0) return 0;
        kelvin = (held * kelvin + took * k) / (held + took);
        held += took;
        setChanged();
        return took;
    }

    /** After a network's step: what the pipes drew this tick (kg/s). */
    public void drew(double kgPerSecond) {
        double kg = Math.min(held, Math.max(0, kgPerSecond) * 0.05);
        held -= kg;
        drawn += kg;
        if (kg > 0) setChanged();
    }

    /** What's been drawn since last asked (kg). */
    public double takeDrawn() {
        double d = drawn;
        drawn = 0;
        return d;
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(fluid(), Cells.ALL);
    }

    @Override
    public Feed feed() {
        return new Feed(true, dev.concord.steam.BoilerPortBlockEntity.MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("held", held);
        tag.putDouble("kelvin", kelvin);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        held = tag.getDouble("held");
        kelvin = tag.contains("kelvin") ? tag.getDouble("kelvin") : 288.15;
    }

    /** Its cut at the foot of what it holds (a receiver's a metre square), no more than there is. */
    @Override
    public Offer offers(String netFluid) {
        if (!fluid().equals(netFluid) || held() <= 0.01) return null;
        double most = Math.min(dev.concord.steam.BoilerPortBlockEntity.MOST * dev.concord.liquid.FluidPort.TICK, held());
        return Offer.at(dev.concord.sim.flows.Parcel.of(netFluid, most, kelvin()), held() * dev.concord.sim.flows.Fluid.G);
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel cut) {
        drew(cut.kg() / dev.concord.liquid.FluidPort.TICK);
    }
}
