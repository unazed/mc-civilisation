package dev.concord.block;

import dev.concord.ConcordRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A pump's place in the liquid networks (it anchors one) and the pressure it makes, which its shaft
 * pays for: the network says it every tick, the shaft is loaded by its average over a second (a
 * tick's kick as the water starts or a network is built again isn't a load to shear a shaft by), put
 * on again once a second if it's moved.
 */
public class PumpBlockEntity extends dev.concord.power.KineticBlockEntity {
    private double pascals;
    /** The pressure averaged over a second (NaN until its network first says), and the load last put on its shaft. */
    private double steady = Double.NaN;
    private double charged = -1;
    /** Its inlet's pressure as its suction feels it (Pa gauge), NaN until its network first says. */
    private double felt = Double.NaN;

    public PumpBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.PUMP_ENTITY.get(), pos, state);
    }

    /** The pressure it makes now (Pa), from its network, over dt (s). */
    public void pushing(double pa, double dt) {
        pascals = pa;
        steady = dev.concord.sim.flows.Pumping.felt(steady, pa, dt);
    }

    public double pushing() {
        return pascals;
    }

    /** Takes its inlet's pressure now (Pa gauge) over dt (s), and hands back what its suction feels of it. */
    public double feel(double inletGauge, double dt) {
        felt = dev.concord.sim.flows.Pumping.felt(felt, inletGauge, dt);
        return felt;
    }

    /** The torque pumping takes off its shaft (N·m), by the pressure it's been making. */
    public double load() {
        return Double.isNaN(steady) ? 0 : dev.concord.sim.flows.Pumping.torque(steady);
    }

    /** Its load as it's put on the shaft now: remembered, so it's only put on again once it's moved from this. */
    public double charge() {
        charged = load();
        return charged;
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
        if (Math.abs(load() - charged) <= 0.05 * Math.max(1, charged)) return;
        dev.concord.power.Power.update(sl, worldPosition, ((PumpBlock) getBlockState().getBlock()).part(sl, worldPosition, getBlockState()));
    }
}
