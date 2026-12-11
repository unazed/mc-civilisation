package dev.concord.steam;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A cylinder in the liquid networks: joined as a pump is, by its valve chest's inlet and its exhaust
 * (LiquidGraphs.ports). Each tick its engine says how much its strokes want (demand) and EnginePorts
 * lets that much through before the step; after it, it notes the steam's pressure and temperature at
 * the inlet, the pressure at the exhaust, and what went through. Nothing's kept: an engine starts
 * from what's there.
 */
public class CylinderBlockEntity extends BlockEntity {
    /** Not yet told: long enough ago to be stale, and not so far back that "now less then" runs over (it read as fresh). */
    private static final long NEVER = Long.MIN_VALUE / 2;
    private double demand, gauge, kelvin = dev.concord.sim.flows.Fluid.AMBIENT, back, taken;
    private long seen = NEVER, asked = NEVER;

    public CylinderBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.CYLINDER_ENTITY.get(), pos, state);
    }

    /** What its strokes want (kg/s): nothing unless an engine asked this tick or the last (one it's left lets nothing through). */
    public double demand() {
        return level != null && level.getGameTime() - asked <= 1 ? demand : 0;
    }

    void demand(double kgPerSecond) {
        demand = Math.max(0, kgPerSecond);
        if (level != null) asked = level.getGameTime();
    }

    /** After a steam network's step: the inlet's gauge pressure (Pa) and temperature (K), the exhaust's gauge pressure (Pa), and what went through (kg/s). */
    public void read(double gauge, double kelvin, double back, double taken, long now) {
        this.gauge = gauge;
        this.kelvin = kelvin;
        this.back = back;
        this.taken = Math.max(0, taken);
        this.seen = now;
    }

    /** The work its strokes take from the steam (W), as its engine last said; and how its steam left it: how warm (K) and how much of it water. */
    private double work, exhaustK = dev.concord.sim.flows.Fluid.AMBIENT, wet;

    void work(double watts) {
        work = Math.max(0, watts);
    }

    /**
     * The steam that went through it last tick as it came in (a tick's worth, carrying this share of
     * ammonia), or null with none; {@link #work} is what its strokes take from that a second, and
     * {@link #exhaust} the pressure it's pushed out against (Pa, absolute).
     */
    public dev.concord.sim.flows.Parcel admitted(double seconds, double ammonia) {
        if (level == null || level.getGameTime() - seen > 1 || taken <= 1e-9) return null;
        return new dev.concord.sim.flows.Parcel("steam", taken * seconds, kelvin, Math.max(0, gauge) + dev.concord.sim.flows.Fluid.ATMOSPHERE, new double[]{ammonia});
    }

    public double work() {
        return level != null && level.getGameTime() - asked <= 1 ? work : 0;
    }

    public double exhaust() {
        return Math.max(Engines.MIN_BACK, back + dev.concord.sim.flows.Fluid.ATMOSPHERE); // the one floor its torque is worked out against
    }

    /** How its steam left it (EnginePorts, from the parcel's sums): how warm (K), and the share that came out as water. */
    public void exhausted(double kelvin, double wet) {
        exhaustK = kelvin;
        this.wet = wet;
    }

    public double exhaustKelvin() {
        return exhaustK;
    }

    public double wet() {
        return wet;
    }

    /** Whether a steam pipe fed it this tick (or the last). */
    boolean fed(long now) {
        return now - seen <= 1;
    }

    double gauge() {
        return gauge;
    }

    double kelvin() {
        return kelvin;
    }

    /** The exhaust's gauge pressure (Pa): what the steam's pushed out against. */
    double back() {
        return back;
    }

    double taken() {
        return seen == NEVER ? 0 : taken;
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
