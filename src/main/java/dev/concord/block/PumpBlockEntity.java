package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pump's place in the liquid networks (it anchors one) and the pressure it last made, which its
 * shaft pays for: the network sets it, and once a second the load is put on the shaft again if it's moved.
 */
public class PumpBlockEntity extends dev.concord.power.KineticBlockEntity {
    private double pascals;
    private double charged = -1;
    /** Its inlet's pressure as its suction feels it (Pa gauge), NaN until its network first says. */
    private double felt = Double.NaN;

    public PumpBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.PUMP_ENTITY.get(), pos, state);
    }

    /** The pressure it makes now (Pa), from its network. */
    public void pushing(double pa) {
        pascals = pa;
    }

    public double pushing() {
        return pascals;
    }

    /** Takes its inlet's pressure now (Pa gauge) over dt (s), and hands back what its suction feels of it. */
    public double feel(double inletGauge, double dt) {
        felt = dev.concord.sim.flows.Pumping.felt(felt, inletGauge, dt);
        return felt;
    }

    /** The torque pumping takes off its shaft (N·m). */
    public double load() {
        return dev.concord.sim.flows.Pumping.torque(pascals);
    }

    /** Its shaft's speed (rad/s), 0 off a network. */
    public double turning() {
        if (level == null || level.isClientSide) return 0;
        var n = dev.concord.power.Power.networkAt(level, worldPosition);
        return n == null ? 0 : n.speed(worldPosition.asLong());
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

    void serverTick() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || sl.getGameTime() % 20 != 7) return;
        double now = load();
        if (Math.abs(now - charged) <= 0.05 * Math.max(1, charged)) return;
        charged = now;
        dev.concord.power.Power.update(sl, worldPosition, ((PumpBlock) getBlockState().getBlock()).part(sl, worldPosition, getBlockState()));
    }
}
