package dev.concord.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A machine's fluid slot: a few litres of one fluid its recipes take, kept in the machine. It fills
 * from tanks of that fluid against the machine, or in its workshop's working space or against that
 * (water: fresh only), when it's short of what's asked and at most once a second; the tanks are looked
 * for again every ten seconds. A pipe run to the machine fills it too (liquid/MachinePorts: the machine
 * is a sink on the network while its slot has room). Liquids never come from stockpiles.
 */
public final class FluidSlot {
    /** The most a pipe run to a machine pours into its slot (kg/s). */
    public static final double PIPED = 0.5;
    private final String fluid;
    private final double holds;
    private double held;
    private List<BlockPos> tanks = List.of();
    private long tanksAt = -1, toppedAt = -1;

    /** A slot of a fluid (its id in Fluids) holding so many litres. */
    public FluidSlot(String fluid, double holds) {
        this.fluid = fluid;
        this.holds = holds;
    }

    public String fluid() {
        return fluid;
    }

    /** The litres it holds, and the most it does. */
    public double held() {
        return held;
    }

    public double holds() {
        return holds;
    }

    /** Short of so many litres, even after filling up: its machine can't start what wants them. */
    public boolean shortOf(MachineBlockEntity machine, double litres) {
        if (litres <= 0) return false;
        if (held < litres - 1e-9 && machine.getLevel() instanceof ServerLevel sl) {
            long now = sl.getGameTime();
            if (toppedAt < 0 || now < toppedAt || now - toppedAt >= 20) {
                toppedAt = now;
                topUp(sl, machine);
            }
        }
        return held < litres - 1e-9;
    }

    /** So many litres used. */
    public void use(double litres) {
        held = Math.max(0, held - Math.max(0, litres));
    }

    /** So many litres poured in (by a pipe), as far as it has room. */
    public void add(double litres) {
        held = Math.min(holds, held + Math.max(0, litres));
    }

    private void topUp(ServerLevel sl, MachineBlockEntity machine) {
        if (held >= holds - 0.01) return;
        long now = sl.getGameTime();
        BlockPos pos = machine.getBlockPos();
        if (tanksAt < 0 || now < tanksAt || now - tanksAt >= 200) {
            tanksAt = now;
            Set<BlockPos> found = new LinkedHashSet<>();
            for (Direction d : Direction.values()) {
                BlockPos q = pos.relative(d);
                if (sl.isLoaded(q) && sl.getBlockEntity(q) instanceof TankBlockEntity) found.add(q);
            }
            BlockPos shop = machine.workshop();
            if (shop != null) found.addAll(dev.concord.settlement.Workshops.tanks(sl, shop));
            tanks = List.copyOf(found);
        }
        if (tanks.isEmpty()) return;
        dev.concord.sim.flows.Fluid f = dev.concord.liquid.Fluids.get(fluid);
        double density = f == null ? 1000 : f.density();
        held += dev.concord.liquid.LiquidStores.draw(sl, tanks, fluid, dev.concord.sim.Thirst.FRESH, (holds - held) * density / 1000) * 1000 / density;
        machine.setChanged();
    }

    public void save(CompoundTag tag, String key) {
        tag.putDouble(key, held);
    }

    public void load(CompoundTag tag, String key) {
        held = Math.max(0, Math.min(holds, tag.getDouble(key)));
    }
}
