package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.FlueFire;
import dev.concord.heat.Heat;
import dev.concord.heat.Readings;
import dev.concord.settlement.Kilns;
import dev.concord.sim.Kiln;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A charcoal kiln's crown, and the kiln as a heat body (the owner's design, 2026-12-06): the charge,
 * the chamber's air and the inner skin of its walls at one temperature, losing heat through the
 * walls to the air round the crown and with the gas up its flue. In the flue network it sits where
 * a firebox would: its node held at its temperature, its vents the inlet, the hot chamber under the
 * crown a push of its own. The burn's rules are sim/Kiln's; its place in the world, Kilns.
 */
public class KilnBlockEntity extends BlockEntity implements FlueFire {
    private final Kiln.Burn burn = new Kiln.Burn();
    private double temperature = Double.NaN;
    /** The flue's last reading: air through the vents (kg/s; NaN: no flue), draught (Pa), what its gas takes (W/K). */
    private double flueAir = Double.NaN, draught, flueLoss;
    /** Its flue lets the gas out somewhere (false: capped, or none); and the seconds it's burnt with nowhere for its gas to go. */
    private boolean outlet;
    private int smothered;
    /** Burning this long with its flue capped or gone, it goes out (s). */
    private static final int SMOTHERS = 30;
    /** Steam the charge gave off last second (kg/s). */
    private double steam;
    /** Its burner tends it until this game time. */
    private long tendedUntil;
    /** Charcoal its charred stacks still owe (what the burn gave, less what's been opened). */
    private int owed;
    /** Its chamber as last looked at: wall faces, vents, height, cells. */
    private int faces, vents, height, cells;
    private final Readings readings = new Readings(3);

    public KilnBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.KILN_ENTITY.get(), pos, state);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) {
            Heat.add(level, worldPosition);
            dev.concord.heat.Flues.changed(level, worldPosition);
        }
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) Heat.remove(level, worldPosition);
    }

    public Kiln.Burn burn() {
        return burn;
    }

    /** Its chamber as the scan found it (called each second, from the cached scan). */
    private void look() {
        if (!(level instanceof ServerLevel sl)) return;
        Kiln.Scan s = Kilns.scan(sl, worldPosition);
        faces = s.faces();
        vents = s.vents();
        height = s.height();
        cells = s.cells();
    }

    public boolean flued() {
        return !Double.isNaN(flueAir);
    }

    /** Its flue has somewhere to let the gas out. */
    public boolean outlet() {
        return flued() && outlet;
    }

    /** Air its charge gets (kg/s): none unless its flue lets the gas out. */
    public double air() {
        return outlet() ? Kiln.air(flueAir, vents, burn.vents()) : 0;
    }

    public double draught() {
        return flued() ? draught : Double.NaN;
    }

    public int vents() {
        return vents;
    }

    public int owed() {
        return owed;
    }

    public void owed(int n) {
        owed = Math.max(0, n);
        setChanged();
    }

    /** Its burner's at it for a while. */
    public void tend(long ticks) {
        if (level != null) tendedUntil = Math.max(tendedUntil, level.getGameTime() + ticks);
    }

    public boolean tended() {
        return level != null && level.getGameTime() < tendedUntil;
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
        return Math.max(1e4, burn.capacity() + faces * Kiln.WALL_HEAT + cells * 1206.0);
    }

    @Override
    public double loss() {
        return Math.max(1, faces * Kiln.WALL_LOSS);
    }

    @Override
    public double exhaust() {
        return flued() ? flueLoss : 0;
    }

    @Override
    public double heatIn() {
        look();
        burn.step(temperature(), air(), 1);
        return burn.heat;
    }

    @Override
    public void heated(double seconds) {
        double[] r = burn.phase == Kiln.Phase.BURNING ? burn.boil(temperature(), capacity()) : new double[]{temperature(), 0};
        temperature = r[0];
        steam = r[1] / seconds;
        smothered = burn.phase == Kiln.Phase.BURNING && !outlet() ? smothered + 1 : 0;
        if (smothered > SMOTHERS) {
            burn.opened(temperature);
            smothered = 0;
        }
        if (level instanceof ServerLevel sl) {
            burn.tend(temperature, Kilns.setting(sl, worldPosition).burnAtC() + 273.15, tended());
            burn.cooled(temperature);
            readings.add(level.getGameTime() / 1000.0, temperature - 273.15, burn.vents() * 100, air() * 1000);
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
        return burn.gas + steam;
    }

    @Override
    public double inletLoss() {
        return Kiln.ventLoss(vents, burn.vents());
    }

    @Override
    public double inletBlown() {
        return Kiln.draught(height, temperature(), ambient());
    }

    /** No door: the vents are its only way in. */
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

    // ---- saved ----

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
        tag.putString("phase", burn.phase.name());
        tag.putDouble("wood", burn.wood);
        tag.putDouble("water", burn.water);
        tag.putDouble("charcoal", burn.charcoal);
        tag.putDouble("wood0", burn.wood0);
        tag.putDouble("water0", burn.water0);
        tag.putDouble("open", burn.open);
        tag.putInt("owed", owed);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        try {
            burn.phase = Kiln.Phase.valueOf(tag.getString("phase"));
        } catch (IllegalArgumentException e) {
            burn.phase = Kiln.Phase.UNLIT;
        }
        burn.wood = tag.getDouble("wood");
        burn.water = tag.getDouble("water");
        burn.charcoal = tag.getDouble("charcoal");
        burn.wood0 = tag.getDouble("wood0");
        burn.water0 = tag.getDouble("water0");
        burn.open = tag.contains("open") ? tag.getDouble("open") : 1;
        owed = tag.getInt("owed");
    }
}
