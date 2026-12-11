package dev.concord.steam;

import dev.concord.heat.Readings;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Condenser;
import dev.concord.sim.flows.GasCooler;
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
        private final dev.concord.sim.Mean mS = new dev.concord.sim.Mean(), mC = new dev.concord.sim.Mean(), mV = new dev.concord.sim.Mean(), mW = new dev.concord.sim.Mean(), mWI = new dev.concord.sim.Mean(), mWO = new dev.concord.sim.Mean();
        private int ticks;
        /**
         * Cooling coal gas: over the last second, raw gas in (kg/s) and its temperature (K), gas let out
         * (kg/s) and its temperature, tar and liquor fallen out (kg/s); and when raw gas last came in.
         */
        public double gasIn, gasInK = Fluid.AMBIENT, gasOut, gasOutK = Fluid.AMBIENT, tarMade, liquorMade;
        private final dev.concord.sim.Mean mGI = new dev.concord.sim.Mean(), mGIK = new dev.concord.sim.Mean(), mGO = new dev.concord.sim.Mean(), mT = new dev.concord.sim.Mean(), mL = new dev.concord.sim.Mean();
        private final dev.concord.sim.Since lastGas = new dev.concord.sim.Since();
        /** What its gas outlets and tar taps let out this tick (kg/s), told by their ports after the liquids' step. */
        public double gasDrawn, tarDrawn;

        /** Cooling coal gas (some came in within the last two minutes, or it still holds some), not condensing steam. */
        public boolean gas(long now) {
            return lastGas.within(now, 2399) || state.gas > 1e-6;
        }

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
        double steam = 0, steamNh3 = 0, drained = 0, gas = 0, gasK = 0, tar = 0, nh3 = 0, wv = 0;
        for (long c : u.shape.shells()) {
            if (level.getBlockEntity(pos(c)) instanceof CondenserBlockEntity be) {
                steam += be.took(now);
                steamNh3 += be.tookAmmonia(now);
                double g = be.tookGas(now);
                gas += g;
                gasK += g * be.gasKelvin();
                tar += g * be.gasShare(0);
                nh3 += g * be.gasShare(1);
                wv += g * be.gasShare(2);
            }
        }
        if (gas > 0) u.lastGas.mark(now);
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
        if (u.gas(now)) {
            gasTick(level, u, now, gas, gas > 0 ? gasK / gas : Fluid.AMBIENT,
                    gas > 0 ? new double[]{tar / gas, nh3 / gas, wv / gas} : new double[3], drained, in, boxes, water, wi);
            return;
        }
        // What its hotwells gave took its share of the ammonia in the water; what the steam brought comes down into it.
        double had = u.state.water > 1e-9 ? u.state.ammonia / u.state.water : 0;
        u.state.ammonia = Math.max(0, u.state.ammonia - Math.min(u.state.water, Math.max(0, drained) * DT) * had);
        Condenser.Step st = Condenser.step(u.shells(), u.hotwells(), u.state, steam, in, drained, DT);
        u.state.ammonia = Math.min(u.state.water, u.state.ammonia + steamNh3 * DT);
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
        u.mS.add(steam);
        u.mC.add(st.condensed());
        u.mV.add(st.vented());
        u.mW.add(water);
        u.mWI.addProduct(wi, water); // each box's flow times its temperature, summed
        u.mWO.addProduct(wo, water);
        if (++u.ticks >= 20) {
            u.steam = u.mS.take();
            u.condensed = u.mC.take();
            u.vented = u.mV.take();
            u.water = u.mW.take();
            u.waterIn = u.mWI.take(Fluid.AMBIENT);
            u.waterOut = u.mWO.take(Fluid.AMBIENT);
            u.ticks = 0;
            u.readings.add(now / 1000.0, (Fluid.ATMOSPHERE - u.state.pascals) / 1000, u.condensed * 3600);
        }
    }

    /**
     * A tick cooling coal gas (GasCooler): what its outlets, taps and hotwells let out since the last
     * taken off; the raw gas cooled; its tar and liquor down into its hotwells; the clean gas held at
     * the shell's pressure for its outlets, past its relief valve's let go.
     */
    private static void gasTick(ServerLevel level, Unit u, long now, double gasIn, double gasK, double[] sh, double drained,
                                Condenser.Box[] in, List<WaterBoxBlockEntity> boxes, double water, double wi) {
        Condenser.State s = u.state;
        double ammoniaShare = s.water > 1e-9 ? s.ammonia / s.water : 0, dw = Math.min(s.water, Math.max(0, drained) * DT);
        s.water -= dw;
        s.ammonia = Math.max(0, s.ammonia - dw * ammoniaShare);
        s.tar = Math.max(0, s.tar - u.tarDrawn * DT);
        s.gas = Math.max(0, s.gas - u.gasDrawn * DT);
        double out = u.gasDrawn;
        u.tarDrawn = u.gasDrawn = 0;
        double fl = Condenser.flooded(u.shells(), u.hotwells(), s.water + s.tar);
        GasCooler.Out o = GasCooler.step(u.shells(), fl, new GasCooler.In(gasIn, gasK, sh[0], sh[1], sh[2]), in, s.pascals);
        double wo = 0;
        for (int i = 0; i < in.length; i++) {
            boxes.get(i).heat(o.watts()[i], o.outKelvin()[i], now);
            wo += in[i].kgPerSecond() * o.outKelvin()[i];
        }
        double cap = Condenser.capacity(u.shells(), u.hotwells()), liq = o.liquorOut() * DT;
        if (s.water + liq > 0) s.kelvin = (s.kelvin * s.water + o.kelvin() * liq) / (s.water + liq);
        // All of what fell is kept (a shell drowned to its top cools nothing, so no more falls: it was cut off at the brim, and lost).
        s.water += liq;
        s.ammonia = Math.min(s.water, s.ammonia + o.liquorOut() * o.liquorAmmonia() * DT);
        s.tar += o.tarOut() * DT;
        if (o.gas() > 0) {
            // Mixed into the gas it holds (it took the new gas's temperature and shares whole).
            dev.concord.sim.flows.Parcel held = new dev.concord.sim.flows.Parcel("coal_gas", s.gas, s.gasKelvin, s.clean)
                    .plus(new dev.concord.sim.flows.Parcel("coal_gas", o.gas() * DT, o.kelvin(), new double[]{o.tar(), o.ammonia(), o.water()}));
            s.gasKelvin = held.kelvin();
            s.clean = held.shares();
        }
        s.gas += o.gas() * DT;
        s.pascals = Condenser.gasPascals(u.shells(), s);
        double vented = Condenser.relieved(u.shells(), s, DT) / DT;
        if (vented > 0) {
            s.gas = Math.max(0, s.gas - vented * DT);
            s.pascals = Condenser.gasPascals(u.shells(), s);
            if (now % 10 == 0) {
                BlockPos p = u.lead;
                level.sendParticles(ParticleTypes.LARGE_SMOKE, p.getX() + 0.5, p.getY() + 1.05, p.getZ() + 0.5, 2, 0.1, 0.05, 0.1, 0.02);
            }
        }
        u.mGI.add(gasIn);
        u.mGIK.add(gasK, gasIn);
        u.mGO.add(out);
        u.mT.add(o.tarOut());
        u.mL.add(o.liquorOut());
        u.mV.add(vented);
        u.mW.add(water);
        u.mWI.addProduct(wi, water);
        u.mWO.addProduct(wo, water);
        if (++u.ticks >= 20) {
            u.gasIn = u.mGI.take();
            u.gasInK = u.mGIK.take(Fluid.AMBIENT);
            u.gasOut = u.mGO.take();
            u.gasOutK = s.gasKelvin;
            u.tarMade = u.mT.take();
            u.liquorMade = u.mL.take();
            u.vented = u.mV.take();
            u.water = u.mW.take();
            u.waterIn = u.mWI.take(Fluid.AMBIENT);
            u.waterOut = u.mWO.take(Fluid.AMBIENT);
            u.mS.take(); // steam's, left from before it turned to gas
            u.mC.take();
            u.steam = u.condensed = 0;
            u.ticks = 0;
            u.readings.add(now / 1000.0, u.gasOutK - 273.15, (u.tarMade + u.liquorMade) * 3600);
        }
    }
}
