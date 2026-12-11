package dev.concord.steam;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A condenser shell in the liquid networks: a sink of steam (sim/flows/Feed) whose reservoir is held
 * each tick at the shell's pressure (CondenserPorts), so the exhaust pipes on it run into its vacuum.
 * It notes what came in. The lead's also keeps its condenser's state through saving.
 */
public class CondenserBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    private double took, seen;
    private final dev.concord.sim.Since at = new dev.concord.sim.Since();
    /** A condenser's state as saved here (its lead), until Condensers takes it up. */
    Condenser.State kept;

    public CondenserBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.CONDENSER_ENTITY.get(), pos, state);
    }

    @Override
    public dev.concord.sim.flows.PipeFlood.At at() {
        return dev.concord.sim.flows.PipeFlood.At.feed("");
    }

    /** The feed the steam network builds it as: no push of its own, its pressure set each tick. */
    @Override
    public Feed feed() {
        return new Feed(false, BoilerPortBlockEntity.MOST, 0, Boilers.STEAM_FALLBACK, null);
    }

    /** After a network's step: the steam that came in this tick (kg/s), and the share of it that's ammonia. */
    public void took(double kgPerSecond, double ammonia, long now) {
        took = Math.max(0, kgPerSecond);
        steamAmmonia = Math.max(0, Math.min(1, ammonia));
        at.mark(now);
    }

    private double steamAmmonia;

    /** The ammonia in that steam (kg/s). */
    double tookAmmonia(long now) {
        return took(now) * steamAmmonia;
    }

    /** The steam in this tick or the last (kg/s). */
    double took(long now) {
        return at.within(now, 1) ? took : 0;
    }

    private double gasTook, gasKelvin;
    private final double[] gasShares = new double[3];
    private final dev.concord.sim.Since gasAt = new dev.concord.sim.Since();

    /** After a coal gas network's step: the raw gas that came in this tick (kg/s), its temperature (K) and shares of tar, ammonia and water. */
    public void tookGas(double kgPerSecond, double kelvin, double tar, double ammonia, double water, long now) {
        gasTook = Math.max(0, kgPerSecond);
        gasKelvin = kelvin;
        gasShares[0] = tar;
        gasShares[1] = ammonia;
        gasShares[2] = water;
        gasAt.mark(now);
    }

    /** The raw gas in this tick or the last (kg/s). */
    double tookGas(long now) {
        return gasAt.within(now, 1) ? gasTook : 0;
    }

    double gasKelvin() {
        return gasKelvin;
    }

    double gasShare(int i) {
        return gasShares[i];
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null) {
            dev.concord.liquid.Liquids.add(level, worldPosition);
            Condensers.add(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) {
            dev.concord.liquid.Liquids.remove(level, worldPosition);
            Condensers.remove(level, worldPosition);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        Condenser.State s = level == null ? kept : Condensers.state(level, worldPosition);
        if (s == null) return;
        tag.putDouble("pascals", s.pascals);
        tag.putDouble("water", s.water);
        tag.putDouble("kelvin", s.kelvin);
        tag.putDouble("gas", s.gas);
        tag.putDouble("gas_kelvin", s.gasKelvin);
        tag.putDouble("tar", s.tar);
        tag.putDouble("ammonia", s.ammonia);
        // What the gas it holds carries (it was left out: a cooler's gas came back clean).
        dev.concord.liquid.ParcelTags.doubles(tag, "clean", s.clean);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("water")) return;
        kept = new Condenser.State();
        kept.pascals = tag.getDouble("pascals");
        kept.water = tag.getDouble("water");
        kept.kelvin = tag.getDouble("kelvin");
        kept.gas = tag.getDouble("gas");
        if (tag.contains("gas_kelvin")) kept.gasKelvin = tag.getDouble("gas_kelvin");
        kept.tar = tag.getDouble("tar");
        kept.ammonia = tag.getDouble("ammonia");
        double[] clean = dev.concord.liquid.ParcelTags.doubles(tag, "clean");
        System.arraycopy(clean, 0, kept.clean, 0, Math.min(clean.length, kept.clean.length));
    }

    /** A shell takes steam or raw coal gas, into its own pressure (a vacuum the exhaust runs into). */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        Condensers.Unit u = level == null ? null : Condensers.at(level, worldPosition);
        if (u == null) return null;
        boolean ours = "steam".equals(fluid) || dev.concord.sim.flows.Fluid.COAL_GAS.name().equals(fluid);
        return (ours ? Take.open() : Take.SHUT).against(u.state.pascals - dev.concord.sim.flows.Fluid.ATMOSPHERE);
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel came) {
        if (level == null) return;
        long now = level.getGameTime();
        double flow = came.kg() / dev.concord.liquid.FluidPort.TICK;
        if ("steam".equals(came.fluid())) took(flow, came.share(Math.max(0, dev.concord.sim.flows.Fluid.STEAM.share("ammonia"))), now);
        else if (dev.concord.sim.flows.Fluid.COAL_GAS.name().equals(came.fluid())) tookGas(flow, came.kelvin(), came.share(0), came.share(1), came.share(2), now);
    }
}
