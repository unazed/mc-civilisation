package dev.concord.steam;

import dev.concord.heat.Readings;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.CondenserShape;
import dev.concord.sim.flows.Fluid;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The condensers of each level (steam slice 6, sim/flows/Condenser and CondenserShape): which shells
 * make which condenser, and each condenser's tick, after the liquids' (TickSchedule): the steam its
 * shells took, its water boxes' water and what its hotwells gave, stepped on; the heat goes to its
 * water boxes' outlets and the pressure to its shells and hotwells for the next tick
 * (liquid/CondenserPorts). Also the level's steam traps, which share their main's condensate.
 */
public final class Condensers {
    private Condensers() {
    }

    private static final double DT = 0.05;

    /** One condenser: its shape, its state, and what it did over the last second. */
    public static final class Unit {
        public final BlockPos lead;
        public final CondenserShape.Found shape;
        public final Condenser.State state;
        final Readings readings;
        /** Over the last second: steam in, condensed and vented (kg/s), cooling water (kg/s), its mean inlet and outlet temperature (K). */
        public double steam, condensed, vented, water, waterIn = Fluid.AMBIENT, waterOut = Fluid.AMBIENT;
        private double sumS, sumC, sumV, sumW, sumWI, sumWO;
        private int ticks;

        Unit(BlockPos lead, CondenserShape.Found shape, Condenser.State state, Readings readings) {
            this.lead = lead;
            this.shape = shape;
            this.state = state;
            this.readings = readings;
        }

        public float[][] history() {
            return readings.snapshot();
        }

        public int shells() {
            return shape.shells().size();
        }

        public int hotwells() {
            return shape.hotwells().size();
        }
    }

    private static final class Grid {
        final Set<BlockPos> shells = new HashSet<>(), traps = new HashSet<>();
        final Map<BlockPos, Unit> units = new HashMap<>();
        /** Every block of a condenser (shells, boxes, hotwells) to its lead. */
        final Map<BlockPos, BlockPos> leadOf = new HashMap<>();
        boolean dirty = true;
    }

    private static final Map<ResourceKey<Level>, Grid> GRIDS = new HashMap<>();

    public static void register(net.neoforged.bus.api.IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.server.ServerStoppedEvent.class, e -> GRIDS.clear());
    }

    private static Grid grid(Level level) {
        return GRIDS.computeIfAbsent(level.dimension(), k -> new Grid());
    }

    static void add(Level level, BlockPos shell) {
        if (level.isClientSide) return;
        Grid g = grid(level);
        g.shells.add(shell.immutable());
        g.dirty = true;
    }

    static void remove(Level level, BlockPos shell) {
        if (level.isClientSide) return;
        Grid g = grid(level);
        g.shells.remove(shell);
        g.dirty = true;
    }

    static void addTrap(Level level, BlockPos trap) {
        if (!level.isClientSide) grid(level).traps.add(trap.immutable());
    }

    static void removeTrap(Level level, BlockPos trap) {
        if (!level.isClientSide) grid(level).traps.remove(trap);
    }

    /** A level's steam traps. */
    public static Set<BlockPos> traps(Level level) {
        Grid g = GRIDS.get(level.dimension());
        return g == null ? Set.of() : g.traps;
    }

    /** Something a condenser's made of came or went: they're found again next tick. */
    public static void changed(Level level) {
        if (!level.isClientSide) grid(level).dirty = true;
    }

    /** The condenser a block (a shell, water box or hotwell) is part of, if any. */
    public static Unit at(Level level, BlockPos pos) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return null;
        BlockPos lead = g.leadOf.get(pos);
        return lead == null ? null : g.units.get(lead);
    }

    /** The state to save at a shell: its condenser's, if it's the lead. */
    static Condenser.State state(Level level, BlockPos shell) {
        Unit u = at(level, shell);
        return u != null && u.lead.equals(shell) ? u.state : null;
    }

    static BlockPos pos(long cell) {
        return new BlockPos(Cells.x(cell), Cells.y(cell), Cells.z(cell));
    }

    private static long cell(BlockPos p) {
        return Cells.pack(p.getX(), p.getY(), p.getZ());
    }

    private static CondenserShape.Part part(ServerLevel level, long c, Direction.Axis axis) {
        BlockPos p = pos(c);
        if (!level.isLoaded(p)) return CondenserShape.Part.NONE;
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof CondenserBlock) return s.getValue(CondenserBlock.AXIS) == axis ? CondenserShape.Part.SHELL : CondenserShape.Part.NONE;
        if (s.getBlock() instanceof WaterBoxBlock) return s.getValue(WaterBoxBlock.AXIS) == axis ? CondenserShape.Part.BOX : CondenserShape.Part.NONE;
        if (s.getBlock() instanceof HotwellBlock) return CondenserShape.Part.HOTWELL;
        return CondenserShape.Part.NONE;
    }

    private static void find(ServerLevel level, Grid g) {
        g.dirty = false;
        Map<BlockPos, Unit> was = new HashMap<>();
        g.leadOf.forEach((p, lead) -> {
            Unit u = g.units.get(lead);
            if (u != null) was.put(p, u);
        });
        g.units.clear();
        g.leadOf.clear();
        for (BlockPos shell : new ArrayList<>(g.shells)) {
            if (g.leadOf.containsKey(shell) || !level.isLoaded(shell)) continue;
            BlockState s = level.getBlockState(shell);
            if (!(s.getBlock() instanceof CondenserBlock)) continue;
            Direction.Axis axis = s.getValue(CondenserBlock.AXIS);
            CondenserShape.Found f = CondenserShape.find(cell(shell), axis == Direction.Axis.X ? 0 : 2, c -> part(level, c, axis));
            BlockPos lead = pos(f.lead());
            // Its state carries on from the condenser any of its shells was in, else what its lead saved.
            Unit old = null;
            for (long c : f.shells()) if (old == null) old = was.get(pos(c));
            Condenser.State state = old != null ? old.state : null;
            if (state == null && level.getBlockEntity(lead) instanceof CondenserBlockEntity be && be.kept != null) state = be.kept;
            if (state == null) state = new Condenser.State();
            state.water = Math.min(state.water, Condenser.capacity(f.shells().size(), f.hotwells().size()));
            Unit u = new Unit(lead, f, state, old != null ? old.readings : new Readings(2));
            g.units.put(lead, u);
            for (long c : f.shells()) g.leadOf.put(pos(c), lead);
            for (long c : f.boxes()) g.leadOf.put(pos(c), lead);
            for (long c : f.hotwells()) g.leadOf.put(pos(c), lead);
        }
    }

    /** Every tick, after the liquids. */
    public static void step(ServerLevel level) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        if (g.dirty) find(level, g);
        long now = level.getGameTime();
        for (Unit u : g.units.values()) {
            if (level.isLoaded(u.lead)) tick(level, u, now);
        }
    }

    private static void tick(ServerLevel level, Unit u, long now) {
        double steam = 0, drained = 0;
        for (long c : u.shape.shells()) {
            if (level.getBlockEntity(pos(c)) instanceof CondenserBlockEntity be) steam += be.took(now);
        }
        for (long c : u.shape.hotwells()) {
            if (level.getBlockEntity(pos(c)) instanceof HotwellBlockEntity be) drained += be.drawn(now);
        }
        List<WaterBoxBlockEntity> boxes = new ArrayList<>();
        for (long c : u.shape.boxes()) {
            if (level.getBlockEntity(pos(c)) instanceof WaterBoxBlockEntity be) boxes.add(be);
        }
        Condenser.Box[] in = new Condenser.Box[boxes.size()];
        double water = 0, wi = 0;
        for (int i = 0; i < in.length; i++) {
            in[i] = new Condenser.Box(boxes.get(i).flow(now), boxes.get(i).inKelvin());
            water += in[i].kgPerSecond();
            wi += in[i].kgPerSecond() * in[i].kelvin();
        }
        Condenser.Step st = Condenser.step(u.shells(), u.hotwells(), u.state, steam, in, drained, DT);
        double wo = 0;
        for (int i = 0; i < in.length; i++) {
            boxes.get(i).heat(st.watts()[i], st.outKelvin()[i], now);
            wo += in[i].kgPerSecond() * st.outKelvin()[i];
        }
        // Its relief valve blowing: a wisp off the top of its lead.
        if (st.vented() > 0 && now % 10 == 0) {
            BlockPos p = u.lead;
            level.sendParticles(ParticleTypes.CLOUD, p.getX() + 0.5, p.getY() + 1.05, p.getZ() + 0.5, 2, 0.1, 0.05, 0.1, 0.02);
        }
        u.sumS += steam;
        u.sumC += st.condensed();
        u.sumV += st.vented();
        u.sumW += water;
        u.sumWI += wi;
        u.sumWO += wo;
        if (++u.ticks >= 20) {
            u.steam = u.sumS / u.ticks;
            u.condensed = u.sumC / u.ticks;
            u.vented = u.sumV / u.ticks;
            u.water = u.sumW / u.ticks;
            u.waterIn = u.sumW > 0 ? u.sumWI / u.sumW : Fluid.AMBIENT;
            u.waterOut = u.sumW > 0 ? u.sumWO / u.sumW : Fluid.AMBIENT;
            u.sumS = u.sumC = u.sumV = u.sumW = u.sumWI = u.sumWO = 0;
            u.ticks = 0;
            u.readings.add(now / 1000.0, (Fluid.ATMOSPHERE - u.state.pascals) / 1000, u.condensed * 3600);
        }
    }
}
