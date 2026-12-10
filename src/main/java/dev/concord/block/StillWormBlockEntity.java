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
public class StillWormBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed {
    /** Water it takes at most (kg/s). */
    public static final double MOST = 1.0;
    /** Water it's to take this second (kg/s), and what came in since its still last read it (kg). */
    private double want, came;

    public StillWormBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.STILL_WORM_ENTITY.get(), pos, state);
    }

    public double want() {
        return want;
    }

    public void want(double kgPerSecond) {
        want = Math.max(0, Math.min(MOST, kgPerSecond));
    }

    /** After a network's step: water piped in this tick (kg/s). */
    public void fed(double kgPerSecond) {
        came += Math.max(0, kgPerSecond) * 0.05;
    }

    /** The water that came in since last asked (kg), and none after. */
    public double take() {
        double c = came;
        came = 0;
        return c;
    }

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed("water", Cells.ALL);
    }

    @Override
    public Feed feed() {
        return new Feed(false, MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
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
