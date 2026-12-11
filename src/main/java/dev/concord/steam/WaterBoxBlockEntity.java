package dev.concord.steam;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A water box in the liquid networks: after each step it notes the cooling water through its tubes
 * and how warm it came in; its condenser says what heat goes into it before the next.
 */
public class WaterBoxBlockEntity extends BlockEntity {
    /** Not yet told: long enough ago to be stale, and not so far back that "now less then" runs over (it read as fresh). */
    private static final long NEVER = Long.MIN_VALUE / 2;
    private double flow, kelvin = dev.concord.sim.flows.Fluid.AMBIENT, watts, out = dev.concord.sim.flows.Fluid.AMBIENT;
    private long at = NEVER, heated = NEVER;

    public WaterBoxBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.WATER_BOX_ENTITY.get(), pos, state);
    }

    /** After a water network's step: the flow through its tubes (kg/s) and its inlet's temperature (K). */
    public void read(double kgPerSecond, double inKelvin, long now) {
        flow = Math.max(0, kgPerSecond);
        kelvin = inKelvin;
        at = now;
    }

    /** Its water (kg/s, nothing unless a water network ran through it this tick or the last) and how warm it comes in (K). */
    double flow(long now) {
        return now - at <= 1 ? flow : 0;
    }

    double inKelvin() {
        return kelvin;
    }

    /** What its condenser's steam gives the water (W), and how warm that leaves it (K). */
    void heat(double w, double outKelvin, long now) {
        watts = Math.max(0, w);
        out = outKelvin;
        heated = now;
    }

    /** The heat put into its outlet (W): none unless its condenser stepped this tick or the last. */
    public double watts() {
        return level != null && level.getGameTime() - heated <= 1 ? watts : 0;
    }

    double outKelvin() {
        return out;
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
