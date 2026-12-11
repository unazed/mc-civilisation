package dev.concord.block;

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
    private double held;
    private List<BlockPos> tanks = List.of();
    private long tanksAt = -1, toppedAt = -1;
    private boolean piped;
    /** A pail: the most a worker carries to it at once (L). */
    public static final double PAIL = 10;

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
            if (sl.getBlockEntity(q) instanceof TankBlockEntity) found.add(q);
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
        return plumbed(machine) || held > holds / 2 ? 0 : holds - held;
    }

    private void topUp(ServerLevel sl, MachineBlockEntity machine) {
        if (held >= holds - 0.01) return;
        look(sl, machine);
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
