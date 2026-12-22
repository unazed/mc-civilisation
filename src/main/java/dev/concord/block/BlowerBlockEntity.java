package dev.concord.block;

import dev.concord.ConcordRegistry;
import dev.concord.heat.HeatBody;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A blower's push (Pa) on the firebox it faces: by hand, a crank's push fading over a few seconds; off
 * a shaft, SHAFT_PA × rpm². As a workshop's machine it wants a worker while the firebox it blows
 * heats something short of its heat (a little over the least its work needs). Numbers are
 * placeholders until balancing.
 */
public class BlowerBlockEntity extends BlockEntity implements dev.concord.structure.Machine {
    /** A full crank's push (Pa), how long a push lasts (s, to 1/e), and what one right-click gives. */
    public static final double HAND_PA = 80, FADE = 4, CRANK = 0.5;
    /** Off a shaft: Pa an rpm² (120 Pa at 60 rpm). No cap: what it costs the shaft limits it. */
    public static final double SHAFT_PA = 120.0 / 3600;
    /** How much of the shaft's work ends up as the air's (a small fan wastes much of it), and its nozzle (m²) when it blows into nothing. */
    public static final double EFFICIENCY = 0.5, NOZZLE = 0.01, AIR_DENSITY = 1.2;
    /** Wanted until what's heated is this far over the least its work needs (°C). */
    private static final double MARGIN = 20;

    private double blow;
    private long blowAt;

    public BlowerBlockEntity(BlockPos pos, BlockState state) {
        super(ConcordRegistry.BLOWER_ENTITY.get(), pos, state);
    }

    /** A kinetic part: Power learns when it loads or goes, so a network is cut at an unloaded edge. */
    @Override
    public void onLoad() {
        super.onLoad();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    @Override
    public void setRemoved() {
        super.setRemoved();
        if (level != null && !level.isClientSide) dev.concord.power.Power.changed(level, worldPosition);
    }

    public boolean powered() {
        if (level == null || level.isClientSide) return false;
        var n = dev.concord.power.Power.networkAt(level, worldPosition);
        return n != null && n.size() > 1;
    }

    /** How hard a hand's push still is (0 to 1). */
    private double blowNow() {
        if (level == null) return 0;
        return blow * Math.exp(-(level.getGameTime() - blowAt) / 20.0 / FADE);
    }

    /** Cranked by so much (a full crank is 1). */
    public void crank(double amount) {
        if (level == null) return;
        blow = Math.min(1, blowNow() + amount);
        blowAt = level.getGameTime();
    }

    /** Its push now (Pa). */
    public double pascals() {
        if (powered()) {
            var n = dev.concord.power.Power.networkAt(level, worldPosition);
            double rpm = n == null ? 0 : Math.abs(n.speed(worldPosition.asLong())) * 60 / (2 * Math.PI);
            return SHAFT_PA * rpm * rpm;
        }
        return HAND_PA * blowNow();
    }

    /**
     * The torque its blowing takes off the shaft at a speed (N·m): its push × the air it moves ÷
     * (efficiency × speed). The air is what its firebox draws (kg/s, last second's), or, blowing into
     * nothing, what its push sends through its nozzle.
     */
    public double load(double radPerSecond) {
        double w = Math.abs(radPerSecond);
        if (w < 0.1) return 0;
        double rpm = w * 60 / (2 * Math.PI), push = SHAFT_PA * rpm * rpm;
        FireboxBlockEntity f = firebox();
        ShaftFurnaceBlockEntity furnace = f != null ? null : furnace();
        double volume = f != null ? f.air() / AIR_DENSITY : furnace != null ? furnace.air() / Math.max(1, furnace.tuyeres()) / AIR_DENSITY
                : NOZZLE * Math.sqrt(2 * push / AIR_DENSITY);
        return push * volume / (EFFICIENCY * w);
    }

    private double charged = -1;

    /**
     * What its blowing takes as last put on its network (N·m per rad/s): a steady number for a
     * rebuild, which asks with the old network already gone (it read no speed there, and built the
     * blower in with no load until its speed had moved a twentieth).
     */
    public double charge() {
        return Math.max(0, charged);
    }

    /** Once a second off a shaft: what its blowing takes is put on the network again, if it's moved. */
    void serverTick() {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || sl.getGameTime() % 20 != 3 || !powered()) return;
        var n = dev.concord.power.Power.networkAt(level, worldPosition);
        double now = n == null ? 0 : load(n.speed(worldPosition.asLong()));
        if (Math.abs(now - charged) <= 0.05 * Math.max(1, charged)) return;
        charged = now;
        dev.concord.power.Power.update(sl, worldPosition, ((BlowerBlock) getBlockState().getBlock()).part(sl, worldPosition, getBlockState()));
    }

    /** The firebox it blows into (one whose mouth it faces), or null. */
    public FireboxBlockEntity firebox() {
        if (level == null) return null;
        var facing = getBlockState().getValue(BlowerBlock.FACING);
        BlockPos at = worldPosition.relative(facing);
        BlockState s = level.getBlockState(at);
        if (!s.hasProperty(FireboxBlock.FACING) || s.getValue(FireboxBlock.FACING) != facing.getOpposite()) return null;
        return level.getBlockEntity(at) instanceof FireboxBlockEntity f ? f : null;
    }

    /** The shaft furnace whose tuyere it's set against, or null. */
    public ShaftFurnaceBlockEntity furnace() {
        if (level == null) return null;
        BlockPos at = worldPosition.relative(getBlockState().getValue(BlowerBlock.FACING));
        return TuyereBlock.blower(level, at) == this ? TuyereBlock.furnace(level, at) : null;
    }

    /** Whether a hand's cranking is wanted: its firebox heats something short of its heat. */
    public boolean wanted() {
        FireboxBlockEntity f = firebox();
        if (f == null || !f.lit()) return false;
        HeatBody h = f.heatedBody();
        if (h == null || Double.isNaN(h.minimum())) return false;
        return h.temperature() - 273.15 < h.minimum() + MARGIN;
    }

    // ---- as a workshop machine: a hand machine holding nothing ----

    @Override
    public java.util.Map<String, Integer> holds() {
        return java.util.Map.of();
    }

    @Override
    public int room(String item) {
        return 0;
    }

    @Override
    public int put(ItemStack stack) {
        return 0;
    }

    @Override
    public ItemStack take(String item, int n) {
        return ItemStack.EMPTY;
    }

    @Override
    public int size() {
        return 0;
    }

    @Override
    public boolean hand() {
        return !powered() && wanted();
    }

    @Override
    public boolean ready() {
        return hand();
    }

    /** A worker cranks: a full crank a second. */
    @Override
    public void work(double ticks, String who) {
        crank(ticks / 20.0);
    }
}
