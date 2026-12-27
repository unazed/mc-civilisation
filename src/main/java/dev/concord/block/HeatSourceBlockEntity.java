package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.Heat;
import dev.concord.heat.HeatBody;
import dev.concord.heat.Readings;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The creative heat source: a heat body (an element in a small casing) putting a set power into
 * itself (W; negative cools), which it gives to its room and to any body it touches (an oven, a
 * firebox) as every body does. In a room a fan blows the room's air over it. As a thermostat it works out the
 * power that brings its room's air to a set temperature (°C) over the next second and holds it there, within
 * ±{@link #MOST} W; outdoors, with no room to warm, itself.
 */
public class HeatSourceBlockEntity extends BlockEntity implements HeatBody {
    /** J/K, W/K to the air about it (a small casing; in a room, with its fan), and the most it gives or takes (W). */
    public static final double CAPACITY = 5000, LOSS = 20, FAN = 1000, MOST = 100_000;

    private boolean thermostat;
    private double watts = 1000, celsius = 60;
    private double temperature = Double.NaN, giving;
    private final Readings readings = new Readings(1);

    public HeatSourceBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.HEAT_SOURCE_ENTITY.get(), pos, state);
    }

    public boolean thermostat() {
        return thermostat;
    }

    public double watts() {
        return watts;
    }

    public double celsius() {
        return celsius;
    }

    /** What it gave over the last second (W). */
    public double giving() {
        return giving;
    }

    public void set(boolean thermostat, double watts, double celsius) {
        this.thermostat = thermostat;
        this.watts = watts;
        this.celsius = celsius;
        setChanged();
    }

    @Override
    public double temperature() {
        if (Double.isNaN(temperature) && level != null) temperature = Heat.ambient(level, worldPosition);
        return Double.isNaN(temperature) ? 288.15 : temperature;
    }

    @Override
    public void temperature(double kelvin) {
        temperature = kelvin;
    }

    @Override
    public double capacity() {
        return CAPACITY;
    }

    @Override
    public double loss() {
        return level instanceof ServerLevel sl && Heat.indoors(sl, worldPosition) ? FAN : LOSS;
    }

    @Override
    public double heatIn() {
        if (!thermostat) {
            giving = Math.max(-MOST, Math.min(MOST, watts));
            return giving;
        }
        double wanted = level instanceof ServerLevel in ? Heat.toWarm(in, worldPosition, celsius + 273.15) : Double.NaN;
        if (!Double.isNaN(wanted)) {
            // What the room wants, and what brings it hot enough itself to blow that much in.
            double into = Math.max(-MOST, Math.min(MOST, wanted)), air = Heat.roomTemperature((ServerLevel) level, worldPosition);
            double soon = wanted == 0 ? air : air + (celsius + 273.15 - air) * into / wanted;
            giving = Math.max(-MOST, Math.min(MOST, into + (soon + into / FAN - temperature()) * CAPACITY));
            return giving;
        }
        double t = temperature(), room = level instanceof ServerLevel sl ? Heat.roomTemperature(sl, worldPosition) : t;
        // What it takes to reach the set temperature in a second, and to hold it there against its room.
        giving = Math.max(-MOST, Math.min(MOST, (celsius + 273.15 - t) * CAPACITY + LOSS * (t - room)));
        return giving;
    }

    @Override
    public void heated(double seconds) {
        if (level != null) readings.add(level.getGameTime() / 1000.0, temperature() - 273.15);
        setChanged();
    }

    @Override
    public float[][] history() {
        return readings.snapshot();
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) Heat.add(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null) Heat.remove(level, worldPosition);
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putBoolean("thermostat", thermostat);
        tag.putDouble("watts", watts);
        tag.putDouble("celsius", celsius);
        if (!Double.isNaN(temperature)) tag.putDouble("temperature", temperature);
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        if (tag.contains("watts")) {
            thermostat = tag.getBoolean("thermostat");
            watts = tag.getDouble("watts");
            celsius = tag.getDouble("celsius");
        }
        if (tag.contains("temperature")) temperature = tag.getDouble("temperature");
    }
}
