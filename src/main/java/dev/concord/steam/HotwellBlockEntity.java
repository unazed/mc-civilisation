package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A hotwell in the liquid networks: a source of water (sim/flows/Feed) with no push of its own, its
 * reservoir held each tick at the pressure at its foot and its water's temperature (CondenserPorts),
 * so water comes out only as the pipes on it draw. It notes what was drawn.
 */
public class HotwellBlockEntity extends BlockEntity {
    /** Not yet told: long enough ago to be stale, and not so far back that "now less then" runs over (it read as fresh). */
    private static final long NEVER = Long.MIN_VALUE / 2;
    private double drawn;
    private long at = NEVER;

    public HotwellBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.HOTWELL_ENTITY.get(), pos, state);
    }

    public Feed feed() {
        return new Feed(true, BoilerPortBlockEntity.MOST, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    /** After a network's step: the water drawn off this tick (kg/s). */
    public void drew(double kgPerSecond, long now) {
        drawn = Math.max(0, kgPerSecond);
        at = now;
    }

    double drawn(long now) {
        return now - at <= 1 ? drawn : 0;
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
}
