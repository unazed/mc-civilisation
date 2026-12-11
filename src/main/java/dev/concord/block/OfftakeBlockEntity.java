package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * An offtake in the liquid networks: a source of coal gas (sim/flows/Feed), given each tick its share of the raw gas its oven makes (FluidPorts).
 */
public class OfftakeBlockEntity extends BlockEntity implements dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    /** The most it passes (kg/s), and how hard it pushes before the rest flares off its bleeder (Pa over the outside). */
    public static final double MOST = 0.2, BLEEDS = 3000;

    public OfftakeBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.OFFTAKE_ENTITY.get(), pos, state);
    }

    /** A pipe joins it on its opening only. */
    @Override
    public PipeFlood.At at() {
        BlockState st = getBlockState();
        int open = st.hasProperty(OfftakeBlock.FACING) ? 1 << st.getValue(OfftakeBlock.FACING).ordinal() : Cells.ALL;
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.COAL_GAS.name(), open);
    }

    @Override
    public Feed feed() {
        return new Feed(true, MOST, BLEEDS, 873.15, null);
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

    private BeehiveOvenBlockEntity oven() {
        return level instanceof net.minecraft.server.level.ServerLevel sl ? dev.concord.settlement.Beehives.offtakeOf(sl, worldPosition) : null;
    }

    /** Its share of its sealed oven's raw gas, at the chamber's temperature with what it carries, pushed up to its bleeder's pressure. */
    @Override
    public Offer offers(String fluid) {
        dev.concord.sim.flows.Fluid gas = dev.concord.sim.flows.Fluid.COAL_GAS;
        BeehiveOvenBlockEntity k = gas.name().equals(fluid) ? oven() : null;
        double[] raw = k == null ? null : k.raw();
        if (raw == null || raw[0] <= 0) return null;
        double[] shares = new double[gas.shares()];
        shares[gas.share("tar")] = raw[1];
        shares[gas.share("ammonia")] = raw[2];
        shares[gas.share("water")] = raw[3];
        double most = Math.min(MOST, raw[0] / Math.max(1, k.offtakes())) * dev.concord.liquid.FluidPort.TICK;
        return Offer.pushed(new dev.concord.sim.flows.Parcel(gas.name(), most, k.temperature(), shares), dev.concord.sim.flows.Feed.STIFFNESS, BLEEDS);
    }

    @Override
    public void gave(dev.concord.sim.flows.Parcel gas) {
        BeehiveOvenBlockEntity k = dev.concord.sim.flows.Fluid.COAL_GAS.name().equals(gas.fluid()) ? oven() : null;
        if (k != null) k.offtook(gas.kg() / dev.concord.liquid.FluidPort.TICK);
    }
}
