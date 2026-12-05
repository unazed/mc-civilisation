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
 * it comes to first (sim/flows/Feed), and a source's fluid's temperature (°C) and what it carries
 * (each thing its fluid can carry, as a share of its mass: salt in water, smoke in flue gas; set
 * back to the fluid's own when the fluid changes). A liquid one anchors a liquid network, a gas one a flue network.
 */
public class FeedBlockEntity extends BlockEntity {
    private String fluid;
    private double rate, pascals, celsius;
    /** What it carries that's been set, by name (a share of its mass, 0 to 1); the rest are its fluid's own. */
    private final java.util.Map<String, Double> carried = new java.util.HashMap<>();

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

    /** Its fluid as the networks know it. */
    private dev.concord.sim.flows.Fluid fluidOf() {
        if (!kind().liquid) return "air".equals(fluid) ? dev.concord.sim.flows.Fluid.AIR : dev.concord.sim.flows.Fluid.FLUE;
        var f = dev.concord.liquid.Fluids.get(fluid);
        return f == null ? dev.concord.sim.flows.Fluid.WATER : f;
    }

    /** What its fluid can carry, in its order. */
    public java.util.List<String> carries() {
        return fluidOf().carries();
    }

    /** How much of a thing it carries (a share of its mass): as set, or its fluid's own (flue gas is all smoke; the rest nothing). */
    public double carried(String what) {
        Double set = carried.get(what);
        if (set != null) return set;
        return "flue".equals(fluid) && "smoke".equals(what) ? 1 : 0;
    }

    /** Sets how much of a thing it carries (0 to 1); its network is built again. */
    public void carry(String what, double share) {
        carried.put(what, Math.max(0, Math.min(1, share)));
        set(fluid, rate, pascals, celsius);
    }

    /** New settings: its network is built again with them. A new fluid carries its own again. */
    public void set(String fluid, double rate, double pascals, double celsius) {
        if (!fluid.equals(this.fluid)) carried.clear();
        this.fluid = fluid;
        this.rate = rate;
        this.pascals = pascals;
        this.celsius = celsius;
        setChanged();
        if (level == null || level.isClientSide) return;
        if (kind().liquid) dev.concord.liquid.Liquids.changed(level, worldPosition);
        else dev.concord.heat.Flues.changed(level, worldPosition);
    }

    /** It, for the network: its shares, each thing its fluid carries in order (none at all: null). */
    public Feed feed() {
        FeedBlock.Kind k = kind();
        var f = fluidOf();
        double[] shares = new double[f.shares()];
        boolean any = false;
        for (int i = 0; i < f.carries().size(); i++) {
            shares[i] = carried(f.carries().get(i));
            any |= shares[i] > 0;
        }
        return new Feed(k.source, rate, pascals, celsius + 273.15, any || !k.liquid ? shares : null);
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
        CompoundTag c = new CompoundTag();
        carried.forEach(c::putDouble);
        tag.put("carried", c);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (!tag.contains("fluid")) return;
        fluid = tag.getString("fluid");
        rate = tag.getDouble("rate");
        pascals = tag.getDouble("pascals");
        celsius = tag.getDouble("celsius");
        carried.clear();
        CompoundTag c = tag.getCompound("carried");
        for (String k : c.getAllKeys()) carried.put(k, c.getDouble(k));
        if (tag.contains("flow")) { // saved when it was one or the other: held to a pressure, its flow's unbounded; set to a flow, it pushes
            FeedBlock.Kind k = kind();
            if (!tag.getBoolean("flow")) rate = k.liquid ? TestSources.MAX_LIQUID_FLOW : TestSources.MAX_GAS_FLOW;
            else if (pascals <= 0) pascals = pressure(k);
        }
    }
}
