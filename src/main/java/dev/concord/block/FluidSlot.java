package dev.concord.block;

import dev.concord.sim.flows.Parcel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * A machine's fluid slot: a few litres of one fluid its recipes take, kept in the machine. Plumbed, it
 * fills itself: from a tank of that fluid against the machine (water: fresh only), when it's short of
 * what's asked and at most once a second, or by a pipe run to the machine (liquid/MachinePorts: the
 * machine is a sink on the network while its slot has room). Whether it's plumbed (a tank against it,
 * or a pipe open toward it) is looked at again every ten seconds. Not plumbed, its water has to be
 * carried to it: a workshop's workers bring it by the pail from the workshop's tanks
 * (WorkshopWork), as they'd turn a machine no shaft does. Liquids never come from stockpiles.
 */
public final class FluidSlot {
    /** The most a pipe run to a machine pours into its slot (kg/s). */
    public static final double PIPED = 0.5;
    private final String fluid;
    private final double holds;
    /** What it holds: one parcel, so what's poured in keeps its warmth and what it carries, and what's taken has them. */
    private Parcel lot;
    private List<BlockPos> tanks = List.of();
    private long tanksAt = -1, toppedAt = -1, stoodAt = -1;
    private boolean piped;
    /** A pail: the most a worker carries to it at once (L). */
    public static final double PAIL = 10;
    /** The time over which what it holds comes to within 1/e of its surroundings (s): an open trough's ten minutes. */
    private static final double COOLS = 600;

    /** A slot of a fluid (its id in Fluids) holding so many litres. */
    public FluidSlot(String fluid, double holds) {
        this.fluid = fluid;
        this.holds = holds;
        this.lot = Parcel.none(fluid);
    }

    public String fluid() {
        return fluid;
    }

    private double density() {
        dev.concord.sim.flows.Fluid f = dev.concord.liquid.Fluids.get(fluid);
        return f == null ? 1000 : f.density();
    }

    /** The litres it holds, and the most it does. */
    public double held() {
        return lot.litres(density());
    }

    public double holds() {
        return holds;
    }

    /** What it holds, as a parcel. */
    public Parcel lot() {
        return lot;
    }

    /** Pours a parcel in, as far as it has room (the rest runs over and is lost): the litres that went in. */
    public double add(Parcel p) {
        if (!p.fluid().equals(fluid)) return 0;
        Parcel in = p.part(Math.max(0, holds - held()) * density() / 1000);
        lot = lot.plus(in);
        return in.litres(density());
    }

    /** Takes so many litres out (all it has, asked for more): what came, as warm as it was and carrying what it did. */
    public Parcel take(double litres) {
        Parcel out = lot.part(Math.max(0, litres) * density() / 1000);
        lot = lot.less(out.kg());
        return out;
    }

    /** An output slot runs into the tank column a block is part of, as far as that has room (its fluid's only); the litres that went. */
    public double drain(ServerLevel sl, BlockPos tank) {
        if (lot.empty()) return 0;
        double went = dev.concord.liquid.LiquidStores.pour(sl, tank, lot);
        lot = lot.less(went);
        return went * 1000 / density();
    }

    /** Stood where its machine is: called as often as liked, it comes toward the outside's temperature once a second by the time since. */
    public void settle(ServerLevel sl, BlockPos pos) {
        long now = sl.getGameTime();
        if (stoodAt >= 0 && now >= stoodAt && now - stoodAt < 20) return;
        if (stoodAt >= 0 && now > stoodAt && !lot.empty()) {
            lot = lot.stood(dev.concord.heat.Heat.ambient(sl, pos), Math.min(now - stoodAt, 12000) / 20.0, COOLS);
        }
        stoodAt = now;
    }

    /** Short of so many litres, even after filling up: its machine can't start what wants them. */
    public boolean shortOf(MachineBlockEntity machine, double litres) {
        if (litres <= 0) return false;
        if (held() < litres - 1e-9 && machine.getLevel() instanceof ServerLevel sl) {
            long now = sl.getGameTime();
            if (toppedAt < 0 || now < toppedAt || now - toppedAt >= 20) {
                toppedAt = now;
                topUp(sl, machine);
            }
        }
        return held() < litres - 1e-9;
    }

    /** Looks at what's against the machine, at most every ten seconds: tanks, and pipes open toward it. */
    private void look(ServerLevel sl, MachineBlockEntity machine) {
        long now = sl.getGameTime();
        if (tanksAt >= 0 && now >= tanksAt && now - tanksAt < 200) return;
        tanksAt = now;
        BlockPos pos = machine.getBlockPos();
        Set<BlockPos> found = new LinkedHashSet<>();
        boolean pipe = false;
        boolean feed = machine instanceof dev.concord.liquid.PipeFeed;
        int sides = feed ? ((dev.concord.liquid.PipeFeed) machine).at().sides() : 0;
        for (Direction d : Direction.values()) {
            BlockPos q = pos.relative(d);
            if (!sl.isLoaded(q)) continue;
            // A machine that joins pipes takes water on those sides only (a washing table's low end is its outlet).
            if (sl.getBlockEntity(q) instanceof TankBlockEntity && (!feed || dev.concord.sim.flows.Cells.open(sides, d.ordinal()))) found.add(q);
            var state = sl.getBlockState(q);
            if (feed && dev.concord.sim.flows.Cells.open(sides, d.ordinal()) && (state.getBlock() instanceof PipePortBlock
                    || state.getBlock() instanceof PipeBlock && dev.concord.sim.flows.Cells.open(PipeBlock.sides(sl, q, state), d.getOpposite().ordinal()))) pipe = true;
        }
        tanks = List.copyOf(found);
        piped = pipe;
    }

    /** Whether it fills itself: a tank against its machine, or a pipe open toward it. Otherwise its water's carried to it. */
    public boolean plumbed(MachineBlockEntity machine) {
        if (machine.getLevel() instanceof ServerLevel sl) look(sl, machine);
        return piped || !tanks.isEmpty();
    }

    /** The litres it wants carried to it now: none while it's plumbed, or still over half full. */
    public double thirst(MachineBlockEntity machine) {
        return plumbed(machine) || held() > holds / 2 ? 0 : holds - held();
    }

    private void topUp(ServerLevel sl, MachineBlockEntity machine) {
        if (held() >= holds - 0.01) return;
        look(sl, machine);
        if (tanks.isEmpty()) return;
        add(dev.concord.liquid.LiquidStores.draw(sl, tanks, fluid, dev.concord.sim.Thirst.FRESH, (holds - held()) * density() / 1000));
        machine.setChanged();
    }

    public void save(CompoundTag tag, String key) {
        tag.putDouble(key, held());
        tag.putDouble(key + "_k", lot.kelvin());
        double[] shares = lot.shares();
        if (shares.length > 0) {
            long[] bits = new long[shares.length];
            for (int i = 0; i < bits.length; i++) bits[i] = Double.doubleToLongBits(shares[i]);
            tag.putLongArray(key + "_shares", bits);
        }
    }

    public void load(CompoundTag tag, String key) {
        long[] bits = tag.getLongArray(key + "_shares");
        double[] shares = new double[bits.length];
        for (int i = 0; i < bits.length; i++) shares[i] = Double.longBitsToDouble(bits[i]);
        lot = new Parcel(fluid, Math.max(0, Math.min(holds, tag.getDouble(key))) * density() / 1000,
                tag.contains(key + "_k") ? tag.getDouble(key + "_k") : dev.concord.sim.flows.Fluid.AMBIENT, shares);
    }
}
