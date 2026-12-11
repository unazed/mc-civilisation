package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.PipeFlood;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A worm tub in the liquid networks: a sink of cooling water on every face, taking up to what its
 * still asks while it's distilling (StillPorts). What came in is told back each tick; its still reads
 * it once a second.
 */
public class StillWormBlockEntity extends BlockEntity {
    /** Water it takes at most (kg/s). */
    public static final double MOST = 1.0;
    /** Water it's to let through this second (kg/s), what ran through since its still last read it, and the heat that takes off (W). */
    private double want, watts;
    private dev.concord.sim.flows.Parcel came = dev.concord.sim.flows.Parcel.none("water");
    private final dev.concord.sim.Since heated = new dev.concord.sim.Since();

    public StillWormBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.STILL_WORM_ENTITY.get(), pos, state);
    }

    /** None once its still's stopped asking (broken, or unloaded): its cock isn't left open. */
    public double want() {
        return level != null && asked.within(level.getGameTime(), STALE) ? want : 0;
    }

    public void want(double kgPerSecond) {
        want = Math.max(0, Math.min(MOST, kgPerSecond));
        if (level != null) asked.mark(level.getGameTime());
    }

    /** When its still last asked (game time), and how long that stands (ticks; a still asks every second). */
    private final dev.concord.sim.Since asked = new dev.concord.sim.Since();
    private static final long STALE = 60;

    /** After a network's step: the water that ran through its coil this tick, as it came in. */
    public void fed(dev.concord.sim.flows.Parcel water) {
        came = came.plus(water);
    }

    /** The water that ran through since last asked, and none after. */
    public dev.concord.sim.flows.Parcel take() {
        dev.concord.sim.flows.Parcel c = came;
        came = dev.concord.sim.flows.Parcel.none("water");
        return c;
    }

    /** The heat its vapour gives the water leaving it (W), told by its still each second. */
    public void heat(double w) {
        watts = Math.max(0, w);
        if (level != null) heated.mark(level.getGameTime());
    }

    /** None once its still's stopped saying (as its cock). */
    public double watts() {
        return level != null && heated.within(level.getGameTime(), STALE) ? watts : 0;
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
}
