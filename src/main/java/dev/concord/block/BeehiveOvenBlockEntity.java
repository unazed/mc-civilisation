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
    /** How far its air goes toward what its flue draws each second (a flue's gas takes a few seconds to change). */
    private static final double EASE = 0.4;
    private boolean outlet;
    private int smothered;
    /** Burning this long with its flue capped or gone, it goes out (s). */
    private static final int SMOTHERS = 30;
    /** Steam its charge (or its quench) gave off last second (kg/s). */
    private double steam;
    /** Its chamber as last looked at: wall faces, doors, height, cells; and whether a door's open. */
    private int faces, doors, height, cells;
    private boolean opened;
    /** A by-product oven's: its offtakes and heating walls; heat its heating walls gave its walls this second (W); raw gas its offtakes let out this second (kg/s, summed over ticks) and the second before's. */
    private int offtakes, heaters;
    private double given, offtook, offtaken;
    /** What its offtakes have let out this burn (kg): tar, liquor (ammonia and water) and gas, for the labour books when it's drawn. */
    private final double[] piped = new double[3];
    private final Readings readings = new Readings(4);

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
        offtakes = Beehives.offtakes(sl, worldPosition).size();
        heaters = Beehives.heaters(sl, worldPosition).size();
    }

    /** An offtake in its roof makes it a by-product oven. */
    public boolean byProduct() {
        return offtakes > 0;
    }

    public int offtakes() {
        return offtakes;
    }

    public int heaters() {
        return heaters;
    }

    /** A by-product oven with its doors shut: no air at its charge, its volatiles out by its offtakes. */
    public boolean sealed() {
        return offtakes > 0 && !opened;
    }

    /** Heat a heating wall gives its walls this second (W). */
    public void give(double watts) {
        given += watts;
    }

    /** The raw gas it's letting out by its offtakes (Coking.raw: kg/s, then shares of tar, ammonia and water), or null unsealed. */
    public double[] raw() {
        if (!sealed()) return null;
        return Coking.raw(burn.unburnt, steam, burn.low);
    }

    /** After a network's step: raw gas an offtake let out this tick (kg/s). */
    public void offtook(double kgPerSecond) {
        double kg = Math.max(0, kgPerSecond) * 0.05;
        offtook += kg;
        double[] r = kg > 0 ? raw() : null;
        if (r == null) return;
        piped[0] += kg * r[1];
        piped[1] += kg * (r[2] + r[3]);
        piped[2] += kg * Math.max(0, 1 - r[1] - r[2] - r[3]);
    }

    /** What its offtakes have let out so far this burn (kg of tar, liquor, gas). */
    public double[] piped() {
        return piped.clone();
    }

    /** What its offtakes let out since this was last asked (kg of tar, liquor, gas), forgotten once asked. */
    public double[] takePiped() {
        double[] out = piped.clone();
        java.util.Arrays.fill(piped, 0);
        setChanged();
        return out;
    }

    /** Raw gas its offtakes let out last second (kg/s): what's made and what's flared is raw()'s less this. */
    public double offtaken() {
        return offtaken;
    }

    /** Heat its heating walls gave its walls last second (W). */
    public double heated() {
        return lastGiven;
    }

    private double lastGiven;

    public boolean flued() {
        return !Double.isNaN(flueAir);
    }

    public boolean outlet() {
        return flued() && outlet;
    }

    /** Its doors' gap as the flue sees it: a door opened right up is wide open whatever the charge is doing; a sealed oven's luted shut. */
    private double gap() {
        return opened ? 1 : sealed() ? 0 : burn.gap();
    }

    /** Air its charge gets (kg/s): none unless its flue lets the gas out, and none sealed (its doors luted, its top lidded). */
    public double air() {
        return outlet() && !sealed() ? Coking.air(flueAir, doors, gap()) : 0;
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
        double need = Coking.quench(temperature(), capacity(), door.kelvin());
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
        burn.pace = sealed() ? Coking.SEALED_PACE : 1;
        burn.step(temperature(), air(), 1);
        double[] raw = raw();
        double out = raw == null ? 0 : raw[0] * Coking.RAW_CP * (temperature() - ambient());
        return burn.heat + Coking.fromWalls(faces, walls(), temperature()) - out;
    }

    @Override
    public void heated(double seconds) {
        double[] r = burn.phase == Coking.Phase.BURNING ? burn.boil(temperature(), capacity(), seconds) : new double[]{temperature(), 0};
        temperature = r[0];
        steam = r[1] / seconds;
        walls = Coking.walls(faces, walls(), temperature, ambient(), given, seconds);
        lastGiven = given;
        given = 0;
        offtaken = offtook / seconds;
        offtook = 0;
        flare();
        // A sealed oven's gas goes by its offtakes (or flares): its flue capped smothers nothing.
        smothered = burn.phase == Coking.Phase.BURNING && !outlet() && !sealed() ? smothered + 1 : 0;
        if (smothered > SMOTHERS) {
            burn.out();
            smothered = 0;
        }
        burn.settle();
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature - 273.15, walls - 273.15, air() * 1000, offtaken * 1000);
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    // ---- in its flue network ----

    /** Raw gas its offtakes couldn't let out flares off their bleeders: a flame over each. */
    private void flare() {
        double[] raw = raw();
        if (raw == null || raw[0] - offtaken < 1e-4 || !(level instanceof ServerLevel sl)) return;
        for (BlockPos o : Beehives.offtakes(sl, worldPosition)) {
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.FLAME, o.getX() + 0.5, o.getY() + 1.1, o.getZ() + 0.5, 3, 0.1, 0.2, 0.1, 0.01);
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, o.getX() + 0.5, o.getY() + 1.4, o.getZ() + 0.5, 1, 0.1, 0.2, 0.1, 0.01);
        }
    }

    /** Up its flue: what burnt and, but sealed, what didn't and its steam (sealed, those go by its offtakes). */
    @Override
    public double flueFuel() {
        return sealed() ? Math.max(0, burn.gas - burn.unburnt) : burn.gas + steam;
    }

    /** Sealed, nothing comes in: its gas leaves by its offtakes, and its top's flue draws none of its heat away. */
    @Override
    public double inletLoss() {
        return sealed() ? 1e9 : Coking.doorLoss(doors, gap(), opened);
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
        // Eased toward what the flue draws, not taken outright: drying at 100 °C, its air burns the
        // charge, the burning boils off steam, and the steam up the flue chokes the next second's air;
        // taken outright that swung between 130 and 50 g/s a second, the swing growing.
        double drawn = Math.max(0, air);
        flueAir = Double.isNaN(flueAir) ? drawn : flueAir + EASE * (drawn - flueAir);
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
        tag.putBoolean("low", burn.low);
        tag.putBoolean("quenched", burn.quenched);
        tag.put("piped", new net.minecraft.nbt.LongArrayTag(java.util.Arrays.stream(piped).mapToLong(Double::doubleToRawLongBits).toArray()));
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
        burn.low = tag.getBoolean("low");
        burn.quenched = tag.getBoolean("quenched");
        long[] p = tag.getLongArray("piped");
        for (int i = 0; i < Math.min(p.length, piped.length); i++) piped[i] = Double.longBitsToDouble(p[i]);
    }
}
