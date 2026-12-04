package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.sim.flows.Feed;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A creative source's or sink's settings: its fluid (a source's: a liquid by id, or "air" or "flue"
 * gas), the most it moves (kg/s) and the most it pushes or pulls (Pa over the outside's), whichever
 * it comes to first (sim/flows/Feed), and a source's fluid's temperature (°C). A liquid one anchors a liquid network, a gas one a flue network.
 */
public class FeedBlockEntity extends BlockEntity {
    private String fluid;
    private double rate, pascals, celsius;

    public FeedBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.FEED_ENTITY.get(), pos, state);
        FeedBlock.Kind k = kind(state);
        fluid = k.liquid ? "water" : "flue";
        rate = k.liquid ? 0.5 : 0.01;
        pascals = pressure(k);
        celsius = k.liquid ? 15 : 300;
    }

    /** What it pushes or pulls up to, first set: 100 kPa for a liquid, 50 Pa (a strong draught) for a gas. */
    private static double pressure(FeedBlock.Kind k) {
        return k.liquid ? 100_000 : 50;
    }

    private static FeedBlock.Kind kind(BlockState state) {
        return state.getBlock() instanceof FeedBlock f ? f.kind() : FeedBlock.Kind.LIQUID_SOURCE;
    }

    public FeedBlock.Kind kind() {
        return kind(getBlockState());
    }

    public String fluid() {
        return fluid;
    }

    public double rate() {
        return rate;
    }

    public double pascals() {
        return pascals;
    }

    public double celsius() {
        return celsius;
    }

    /** New settings: its network is built again with them. */
    public void set(String fluid, double rate, double pascals, double celsius) {
        this.fluid = fluid;
        this.rate = rate;
        this.pascals = pascals;
        this.celsius = celsius;
        setChanged();
        if (level == null || level.isClientSide) return;
        if (kind().liquid) dev.concord.liquid.Liquids.changed(level, worldPosition);
        else dev.concord.heat.Flues.changed(level, worldPosition);
    }

    /** It, for the network: a liquid's shares none (fresh), a gas's its smoke (flue gas all smoke, air none). */
    public Feed feed() {
        FeedBlock.Kind k = kind();
        double[] shares = k.liquid ? null : new double[]{"flue".equals(fluid) ? 1 : 0};
        return new Feed(k.source, rate, pascals, celsius + 273.15, shares);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level == null) return;
        if (kind().liquid) dev.concord.liquid.Liquids.add(level, worldPosition);
        else dev.concord.heat.Flues.addFeed(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level == null) return;
        if (kind().liquid) dev.concord.liquid.Liquids.remove(level, worldPosition);
        else dev.concord.heat.Flues.removeFeed(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putString("fluid", fluid);
        tag.putDouble("rate", rate);
        tag.putDouble("pascals", pascals);
        tag.putDouble("celsius", celsius);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("fluid")) return;
        fluid = tag.getString("fluid");
        rate = tag.getDouble("rate");
        pascals = tag.getDouble("pascals");
        celsius = tag.getDouble("celsius");
        if (tag.contains("flow")) { // saved when it was one or the other: held to a pressure, its flow's unbounded; set to a flow, it pushes
            FeedBlock.Kind k = kind();
            if (!tag.getBoolean("flow")) rate = k.liquid ? TestSources.MAX_LIQUID_FLOW : TestSources.MAX_GAS_FLOW;
            else if (pascals <= 0) pascals = pressure(k);
        }
    }
}
