package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.FlueFire;
import dev.concord.heat.Heat;
import dev.concord.heat.Readings;
import dev.concord.settlement.Beehives;
import dev.concord.sim.Coking;
import dev.concord.sim.Kiln;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A beehive coke oven's top, and the oven as a heat body (the owner's design, 2026-12-10): the
 * charge and the chamber's air at one temperature, its walls a body of their own beside it (they
 * take the heat of a charge and give it back to the next: sim/Coking), losing heat only through them
 * and with the gas up its flue. In the flue network it sits where a firebox would, as a kiln's crown
 * does: its doors the inlet, the hot chamber a push of its own. The rules are sim/Coking's; its
 * place in the world, Beehives.
 */
public class BeehiveOvenBlockEntity extends BlockEntity implements FlueFire {
    private final Coking.Burn burn = new Coking.Burn();
    private double temperature = Double.NaN, walls = Double.NaN;
    /** The flue's last reading: air through the doors (kg/s; NaN: no flue), draught (Pa), what its gas takes (W/K). */
    private double flueAir = Double.NaN, draught, flueLoss;
    private boolean outlet;
    private int smothered;
    /** Burning this long with its flue capped or gone, it goes out (s). */
    private static final int SMOTHERS = 30;
    /** Steam its charge (or its quench) gave off last second (kg/s). */
    private double steam;
    /** Its chamber as last looked at: wall faces, doors, height, cells; and whether a door's open. */
    private int faces, doors, height, cells;
    private boolean opened;
    private final Readings readings = new Readings(3);

    public BeehiveOvenBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BEEHIVE_OVEN_ENTITY.get(), pos, state);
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

    public Coking.Burn burn() {
        return burn;
    }

    private void look() {
        if (!(level instanceof ServerLevel sl)) return;
        Kiln.Scan s = Beehives.scan(sl, worldPosition);
        faces = s.faces();
        doors = s.vents();
        height = s.height();
        cells = s.cells();
        opened = Beehives.opened(sl, worldPosition);
    }

    public boolean flued() {
        return !Double.isNaN(flueAir);
    }

    public boolean outlet() {
        return flued() && outlet;
    }

    /** Its doors' gap as the flue sees it: a door opened right up is wide open whatever the charge is doing. */
    private double gap() {
        return opened ? 1 : burn.gap();
    }

    /** Air its charge gets (kg/s): none unless its flue lets the gas out. */
    public double air() {
        return outlet() ? Coking.air(flueAir, doors, gap()) : 0;
    }

    public double draught() {
        return flued() ? draught : Double.NaN;
    }

    public int doors() {
        return doors;
    }

    private double ambient() {
        return level == null ? 288.15 : Heat.ambient(level, worldPosition);
    }

    /** Its walls' temperature (K). */
    public double walls() {
        if (Double.isNaN(walls)) walls = ambient();
        return walls;
    }

    /** Its walls (and chamber) set to a temperature, as a running battery's are from the last charge (game tests). */
    public void warm(double kelvin) {
        walls = temperature = kelvin;
        setChanged();
    }

    /**
     * Sprays its coke with water from its doors: as much as cools it to the boil (the walls stay hot),
     * or what they have. True once it's quenched.
     */
    public boolean quench(BeehiveDoorBlockEntity door) {
        if (burn.phase != Coking.Phase.DONE || burn.quenched) return burn.quenched;
        double need = Coking.quench(temperature(), capacity());
        double used = door.spray(need);
        if (need <= 0 || used >= need - 1e-6) {
            temperature = Math.min(temperature(), Coking.BOILS);
            burn.quenched = true;
        } else {
            temperature = temperature() - (temperature() - Coking.BOILS) * used / need;
        }
        steam += used;
        setChanged();
        return burn.quenched;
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
        return Math.max(1e4, burn.capacity() + cells * 1206.0);
    }

    /** Its walls carry its heat out (heatIn's exchange with them): the chamber itself barely loses any. */
    @Override
    public double loss() {
        return 1;
    }

    @Override
    public double exhaust() {
        return flued() ? flueLoss : 0;
    }

    @Override
    public double heatIn() {
        look();
        burn.step(temperature(), air(), 1);
        return burn.heat + Coking.fromWalls(faces, walls(), temperature());
    }

    @Override
    public void heated(double seconds) {
        double[] r = burn.phase == Coking.Phase.BURNING ? burn.boil(temperature(), capacity()) : new double[]{temperature(), 0};
        temperature = r[0];
        steam = r[1] / seconds;
        walls = Coking.walls(faces, walls(), temperature, ambient(), seconds);
        smothered = burn.phase == Coking.Phase.BURNING && !outlet() ? smothered + 1 : 0;
        if (smothered > SMOTHERS) {
            burn.out();
            smothered = 0;
        }
        burn.settle();
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature - 273.15, walls - 273.15, air() * 1000);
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
        return Coking.doorLoss(doors, gap(), opened);
    }

    @Override
    public double inletBlown() {
        return Kiln.draught(height, temperature(), ambient());
    }

    /** No mouth: its doors are its only way in. */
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
        if (!Double.isNaN(walls)) tag.putDouble("walls", walls);
        tag.putString("phase", burn.phase.name());
        tag.putDouble("coal0", burn.coal0);
        tag.putDouble("water", burn.water);
        tag.putDouble("water0", burn.water0);
        tag.putDouble("volatiles", burn.volatiles);
        tag.putDouble("solid", burn.solid);
        tag.putDouble("depth", burn.depth);
        tag.putDouble("coked", burn.coked);
        tag.putBoolean("quenched", burn.quenched);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
        if (tag.contains("walls")) walls = tag.getDouble("walls");
        try {
            burn.phase = Coking.Phase.valueOf(tag.getString("phase"));
        } catch (IllegalArgumentException e) {
            burn.phase = Coking.Phase.UNLIT;
        }
        burn.coal0 = tag.getDouble("coal0");
        burn.water = tag.getDouble("water");
        burn.water0 = tag.getDouble("water0");
        burn.volatiles = tag.getDouble("volatiles");
        burn.solid = tag.getDouble("solid");
        burn.depth = tag.contains("depth") ? tag.getDouble("depth") : 1;
        burn.coked = tag.getDouble("coked");
        burn.quenched = tag.getBoolean("quenched");
    }
}
