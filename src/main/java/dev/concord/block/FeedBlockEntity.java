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
 * gas), whether it moves a set flow (kg/s) or holds a set pressure (Pa over the outside's), and a
 * source's fluid's temperature (°C). A liquid one anchors a liquid network, a gas one a flue network.
 */
public class FeedBlockEntity extends BlockEntity {
    private String fluid;
    private boolean flow;
    private double rate, pascals, celsius;

    public FeedBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.FEED_ENTITY.get(), pos, state);
        FeedBlock.Kind k = kind(state);
        fluid = k.liquid ? "water" : "flue";
        flow = k.source; // a source pushes a set flow; a sink takes whatever comes
        rate = k.liquid ? 0.5 : 0.01;
        pascals = k.source ? (k.liquid ? 100_000 : 50) : 0;
        celsius = k.liquid ? 15 : 300;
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

    public boolean flow() {
        return flow;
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
    public void set(String fluid, boolean flow, double rate, double pascals, double celsius) {
        this.fluid = fluid;
        this.flow = flow;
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
        return new Feed(k.source, flow, rate, pascals, celsius + 273.15, shares);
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
        tag.putBoolean("flow", flow);
        tag.putDouble("rate", rate);
        tag.putDouble("pascals", pascals);
        tag.putDouble("celsius", celsius);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("fluid")) return;
        fluid = tag.getString("fluid");
        flow = tag.getBoolean("flow");
        rate = tag.getDouble("rate");
        pascals = tag.getDouble("pascals");
        celsius = tag.getDouble("celsius");
    }
}
