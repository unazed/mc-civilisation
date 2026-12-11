package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A beehive oven's door in the liquid networks: a sink of water (sim/flows/Feed) with no pull of its
 * own, joined on its sides (BeehiveDoorBlock.sides), taking what the pipes on it push in until its
 * spray's tank is full (liquid/FluidPorts). The oven's collier quenches the coke with it.
 */
public class BeehiveDoorBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("water", sides());
    }

    /** What its spray holds at most (kg of water), and the most it takes (kg/s). */
    public static final double HOLDS = 200, MOST = 2;
    private double water, kelvin = dev.concord.sim.flows.Fluid.AMBIENT;

    public BeehiveDoorBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BEEHIVE_DOOR_ENTITY.get(), pos, state);
    }

    @Override
    public Feed feed() {
        return new Feed(false, MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    public int sides() {
        return BeehiveDoorBlock.sides(getBlockState());
    }

    public double water() {
        return water;
    }

    /** Room for more. */
    public boolean wants() {
        return water < HOLDS - 0.01;
    }

    /** Water in from its pipes (kg). */
    public void filled(dev.concord.sim.flows.Parcel in) {
        double kg = Math.min(HOLDS - water, in.kg());
        if (kg <= 0) return;
        kelvin = (kelvin * water + in.kelvin() * kg) / (water + kg);
        water += kg;
        setChanged();
    }

    /** How warm its water is (K): what it came in at. */
    public double kelvin() {
        return kelvin;
    }

    /** Water sprayed into the oven (kg asked): what it had of it. */
    public double spray(double kg) {
        double used = Math.min(water, Math.max(0, kg));
        water -= used;
        setChanged();
        return used;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) dev.concord.liquid.Liquids.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) dev.concord.liquid.Liquids.remove(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putDouble("water", water);
        tag.putDouble("kelvin", kelvin);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        water = tag.getDouble("water");
        if (tag.contains("kelvin")) kelvin = tag.getDouble("kelvin");
    }

    /** Open while its spray has room, on water only. */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        return "water".equals(fluid) && wants() ? Take.open() : Take.SHUT;
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel water) {
        if (!water.empty()) filled(water);
    }
}
