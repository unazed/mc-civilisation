package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.FlueFire;
import dev.concord.heat.Heat;
import dev.concord.heat.Readings;
import dev.concord.sim.Coking;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Feed;
import dev.concord.sim.flows.PipeFlood;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A heating wall as a heat body and a fire in its flue network (sim/Coking's burner): its flame burns
 * the gas piped to it last second as far as its air goes, heats the oven's walls it's set in through
 * FLAME_LINK, and loses the rest up its flue. Its air register is set each second to the gas it
 * burns (a fifth over what it takes), as its heater would. In the pipes, a sink taking what the gas
 * main pushes in, up to what its air can burn.
 */
public class HeatingWallBlockEntity extends BlockEntity implements FlueFire, dev.concord.liquid.PipeFeed, dev.concord.liquid.FluidPort {
    private double temperature = Double.NaN;
    /** The flue's last reading: air through its register (kg/s; NaN: no flue), draught (Pa), what its gas takes (W/K). */
    private double flueAir = Double.NaN, draught, flueLoss;
    private boolean outlet;
    /** Gas piped to it since last second (kg), burnt last second (kg/s), and given its oven's walls (W). */
    private double fed, burnt, giving;
    /** Its air register's loss coefficient. */
    private double register = Coking.AIR_PORT_LOSS;
    private BlockPos oven;
    private final dev.concord.sim.Since ovenAt = new dev.concord.sim.Since();
    private final Readings readings = new Readings(2);

    public HeatingWallBlockEntity(BlockPos pos, BlockState state) {
        this(ConcordRegistry.HEATING_WALL_ENTITY.get(), pos, state);
    }

    protected HeatingWallBlockEntity(net.minecraft.world.level.block.entity.BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    /** Whether its flame gives straight to an oven's walls or a still on it (a heating wall), rather than by contact (a gas burner). */
    protected boolean gives() {
        return true;
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            Heat.add(level, worldPosition);
            dev.concord.heat.Flues.changed(level, worldPosition);
            dev.concord.liquid.Liquids.add(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) {
            Heat.remove(level, worldPosition);
            dev.concord.liquid.Liquids.remove(level, worldPosition);
        }
    }

    /** The oven whose wall it's in (looked for every two seconds at most), or null. */
    public BeehiveOvenBlockEntity oven() {
        if (!(level instanceof ServerLevel sl)) return null;
        long now = sl.getGameTime();
        // (Never `now - Long.MIN_VALUE`: it overflows to less than nothing, and no wall ever looked for its oven.)
        if (ovenAt.due(now, 40)) {
            oven = dev.concord.settlement.Beehives.heaterOf(sl, worldPosition);
            ovenAt.mark(now);
        }
        return oven == null ? null : dev.concord.settlement.Beehives.entity(sl, oven);
    }

    /** A tar still set on it (not in an oven's wall), or null. */
    public TarStillBlockEntity still() {
        if (level == null || oven() != null) return null;
        return level.getBlockEntity(worldPosition.above()) instanceof TarStillBlockEntity t ? t : null;
    }

    public boolean flued() {
        return !Double.isNaN(flueAir);
    }

    /** Air its flame gets (kg/s): what its flue draws, or what the flame pulls itself; none unless its flue lets the gas out. */
    public double air() {
        return flued() && outlet ? Math.max(flueAir, Coking.KINDLES) : 0;
    }

    /** Gas it takes from the pipes at most (kg/s): what its burner passes, as far as its air goes. */
    public double most() {
        TarStillBlockEntity t = still();
        if (t != null && !t.wantsHeat()) return 0; // under a still with nothing to run: its gas cock shut
        BeehiveOvenBlockEntity k = gives() ? oven() : null;
        if (k != null && k.burn().low && k.temperature() > dev.concord.sim.Coking.LOW_HOLD) return 0; // coking low: held at 600 °C
        return Math.min(Coking.BURNER, air() / Coking.GAS_AIR);
    }

    /** After a network's step: the gas piped in this tick. What burns of it is all but the water it carries. */
    public void fed(dev.concord.sim.flows.Parcel gas) {
        int water = dev.concord.sim.flows.Fluid.COAL_GAS.share("water");
        fed += gas.kg() * (1 - Math.max(0, Math.min(1, gas.share(water))));
    }

    public double burnt() {
        return burnt;
    }

    public double giving() {
        return giving;
    }

    public double draught() {
        return flued() ? draught : Double.NaN;
    }

    private double ambient() {
        return level == null ? 288.15 : Heat.ambient(level, worldPosition);
    }

    // ---- as a heat body ----

    @Override
    public double temperature() {
        if (Double.isNaN(temperature) && level != null) temperature = ambient();
        return Double.isNaN(temperature) ? 288.15 : temperature;
    }

    @Override
    public void temperature(double kelvin) {
        temperature = kelvin;
    }

    @Override
    public double capacity() {
        return Coking.FLAME_HEAT;
    }

    /** Set in a wall: little goes to the room but through its oven. */
    @Override
    public double loss() {
        return 2;
    }

    @Override
    public double exhaust() {
        return flued() ? flueLoss : 0;
    }

    /** Only through its oven's walls. */
    @Override
    public double contact() {
        return 0;
    }

    @Override
    public double heatIn() {
        burnt = Coking.burns(fed, air());
        if (!gives()) {
            giving = 0;
            return burnt * Coking.GAS_HEAT;
        }
        BeehiveOvenBlockEntity k = oven();
        TarStillBlockEntity t = k == null ? still() : null;
        giving = k != null ? Coking.FLAME_LINK * (temperature() - k.walls()) : t != null ? Math.max(0, Coking.FLAME_LINK * (temperature() - t.temperature())) : 0;
        if (k != null) k.give(giving);
        if (t != null) t.give(giving);
        return burnt * Coking.GAS_HEAT - giving;
    }

    @Override
    public void heated(double seconds) {
        fed = 0;
        // Its register set to the gas it burns: a fifth over what it takes, a breath when it burns none.
        double want = Math.max(burnt * Coking.GAS_AIR * 1.2, 0.003);
        if (flued() && flueAir > 0) register = Math.max(Coking.AIR_PORT_LOSS, Math.min(1e6, register * Math.max(0.5, Math.min(2, Math.pow(flueAir / want, 2)))));
        if (level != null) {
            readings.add(level.getGameTime() / 1000.0, temperature() - 273.15, burnt * 1000);
            BlockState st = getBlockState();
            boolean lit = burnt > 1e-5;
            if (st.hasProperty(HeatingWallBlock.LIT) && st.getValue(HeatingWallBlock.LIT) != lit) {
                level.setBlock(worldPosition, st.setValue(HeatingWallBlock.LIT, lit), Block.UPDATE_CLIENTS);
            }
        }
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    // ---- in its flue network ----

    @Override
    public double flueFuel() {
        return burnt;
    }

    @Override
    public double inletLoss() {
        return register;
    }

    @Override
    public double inletBlown() {
        return 0;
    }

    /** No mouth: its register is its only way in. */
    @Override
    public double mouthLoss() {
        return 1e9;
    }

    @Override
    public void flue(double air, double pascals, double kelvin, double exhaust) {
        flueAir = Math.max(0, air);
        draught = pascals;
        flueLoss = Math.max(0, exhaust);
    }

    @Override
    public void noFlue() {
        flueAir = Double.NaN;
        outlet = false;
    }

    @Override
    public void outlet(boolean any) {
        outlet = any;
    }

    // ---- in the pipes ----

    @Override
    public PipeFlood.At at() {
        return PipeFlood.At.feed(dev.concord.sim.flows.Fluid.COAL_GAS.name(), Cells.ALL);
    }

    @Override
    public Feed feed() {
        return new Feed(false, Coking.BURNER, 0, dev.concord.sim.flows.Fluid.AMBIENT, null);
    }

    // ---- saved ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
        tag.putDouble("register", register);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        if (tag.contains("register")) register = Math.max(Coking.AIR_PORT_LOSS, tag.getDouble("register"));
    }

    /** What the gas main gives it, up to what its air can burn. */
    @Override
    public Take takes(String fluid, java.util.function.Supplier<dev.concord.sim.flows.Parcel> line) {
        return Take.of(dev.concord.sim.flows.Fluid.COAL_GAS.name().equals(fluid) ? most() : 0);
    }

    @Override
    public void took(dev.concord.sim.flows.Parcel gas) {
        if (!gas.empty()) fed(gas);
    }
}
