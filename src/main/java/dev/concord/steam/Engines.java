package dev.concord.steam;

import dev.concord.heat.Readings;
import dev.concord.sim.flows.Cells;
import dev.concord.sim.flows.Fluid;
import dev.concord.sim.kinetics.EngineShape;
import dev.concord.sim.kinetics.Kinetics;
import dev.concord.sim.kinetics.Network;
import dev.concord.sim.kinetics.SteamEngine;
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
 * The steam engines of each level (steam slice 5, sim/kinetics/SteamEngine and EngineShape): which
 * beds make which engine, and each engine's tick, after the liquids' and before the power's
 * (TickSchedule). Each cylinder's push at its crank's angle, from the steam at its inlet through its
 * governor's throttle and its ports (SteamEngine.meanTorque at speed), is the lead bed's drive. The
 * network steps it implicitly: each tick the push is put in as a line touching its curve at the
 * speed now (drive, and drag as how fast it falls with speed), with what the cylinders lose with
 * speed on the drag too. Each cylinder asks its pipe for the steam its strokes take (EnginePorts),
 * and puffs it out at each stroke's end.
 */
public final class Engines {
    private Engines() {
    }

    /** What a bed weighs in the network (kg·m²: its crank, rod and piston), holds (N·m), and rubs (N·m: a cylinder's packing and slides). */
    public static final double BED_INERTIA = 4, BED_RATING = 8000, BED_FRICTION = 15;
    private static final double DT = 0.05;
    /** The least an exhaust is taken to stand at (Pa, absolute): no condenser gets below this. */
    static final double MIN_BACK = 2000;

    /** One engine: its shape, its crank's angle, and what it did. */
    public static final class Engine {
        public final BlockPos lead;
        public final EngineShape.Found shape;
        double angle;
        double drive, drag;
        /** Over the last second: rpm, kW, mean torque (N·m), kg/s of steam, mean gauge at the inlets (Pa); and each cylinder's torque (N·m) and steam (kg/s). */
        public double rpm, kw, torque, steam, gauge;
        public double[] cylTorque = new double[0], cylSteam = new double[0];
        final Readings readings;
        private final dev.concord.sim.Mean mW = new dev.concord.sim.Mean(), mE = new dev.concord.sim.Mean(), mT = new dev.concord.sim.Mean(), mS = new dev.concord.sim.Mean(), mG = new dev.concord.sim.Mean();
        private double[] sumCT = new double[0], sumCS = new double[0];
        private int ticks;
        private int[] stroke = new int[0];

        Engine(BlockPos lead, EngineShape.Found shape, Readings readings) {
            this.lead = lead;
            this.shape = shape;
            this.readings = readings;
        }

        public float[][] history() {
            return readings.snapshot();
        }

        /** The governor's speed (rpm), or 0: none. */
        public double governed(ServerLevel level) {
            if (shape.governor() == null) return 0;
            BlockState s = level.getBlockState(pos(shape.governor()));
            return s.getBlock() instanceof GovernorBlock ? GovernorBlock.rpm(s) : 0;
        }
    }

    private static final class Grid {
        final Set<BlockPos> beds = new HashSet<>();
        final Map<BlockPos, Engine> engines = new HashMap<>();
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

    static void add(Level level, BlockPos bed) {
        if (level.isClientSide) return;
        Grid g = grid(level);
        g.beds.add(bed.immutable());
        g.dirty = true;
    }

    static void remove(Level level, BlockPos bed) {
        if (level.isClientSide) return;
        Grid g = grid(level);
        g.beds.remove(bed);
        g.dirty = true;
    }

    /** Something an engine's made of came or went: they're found again next tick. */
    public static void changed(Level level) {
        if (!level.isClientSide) grid(level).dirty = true;
    }

    /** The engine a bed belongs to, if it's in one. */
    public static Engine at(Level level, BlockPos bed) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return null;
        BlockPos lead = g.leadOf.get(bed);
        return lead == null ? null : g.engines.get(lead);
    }

    static BlockPos pos(long cell) {
        return new BlockPos(Cells.x(cell), Cells.y(cell), Cells.z(cell));
    }

    private static long cell(BlockPos p) {
        return Cells.pack(p.getX(), p.getY(), p.getZ());
    }

    /** What stands at a place, as EngineShape asks it: beds only of this axis. */
    private static EngineShape.Part part(ServerLevel level, long c, Direction.Axis axis) {
        BlockPos p = pos(c);
        if (!level.isLoaded(p)) return EngineShape.Part.NONE;
        BlockState s = level.getBlockState(p);
        if (s.getBlock() instanceof EngineBedBlock) return s.getValue(EngineBedBlock.AXIS) == axis ? EngineShape.Part.BED : EngineShape.Part.NONE;
        if (s.getBlock() instanceof CylinderBlock cy) return cy.size() == SteamEngine.Size.LARGE ? EngineShape.Part.LARGE : EngineShape.Part.SMALL;
        if (s.getBlock() instanceof CrossheadGuideBlock) return EngineShape.Part.GUIDE;
        if (s.getBlock() instanceof dev.concord.power.FlywheelBlock f && f.axis(s) == axis) return EngineShape.Part.FLYWHEEL;
        if (s.getBlock() instanceof GovernorBlock) return EngineShape.Part.GOVERNOR;
        return EngineShape.Part.NONE;
    }

    private static void find(ServerLevel level, Grid g) {
        g.dirty = false;
        Map<BlockPos, Engine> was = new HashMap<>(g.engines);
        Map<BlockPos, BlockPos> leadWas = new HashMap<>(g.leadOf);
        g.engines.clear();
        g.leadOf.clear();
        for (BlockPos bed : new ArrayList<>(g.beds)) {
            if (g.leadOf.containsKey(bed) || !level.isLoaded(bed)) continue;
            BlockState s = level.getBlockState(bed);
            if (!(s.getBlock() instanceof EngineBedBlock)) continue;
            Direction.Axis axis = s.getValue(EngineBedBlock.AXIS);
            EngineShape.Found f = EngineShape.find(cell(bed), axis == Direction.Axis.X ? 0 : 2, c -> part(level, c, axis));
            BlockPos lead = pos(f.lead());
            Engine old = was.get(lead);
            Engine e = new Engine(lead, f, old != null ? old.readings : new Readings(2));
            if (old != null) e.angle = old.angle;
            g.engines.put(lead, e);
            for (long b : f.beds()) g.leadOf.put(pos(b), lead);
        }
        // A bed's part is asked again only where its lead, or whether its engine's whole, changed.
        for (BlockPos bed : g.beds) {
            BlockPos lead = g.leadOf.get(bed), before = leadWas.get(bed);
            Engine now = lead == null ? null : g.engines.get(lead), then = before == null ? null : was.get(before);
            boolean same = java.util.Objects.equals(lead, before) && (now == null) == (then == null)
                    && (now == null || now.shape.formed() == then.shape.formed());
            if (!same) dev.concord.power.Power.changed(level, bed);
        }
    }

    /** A bed's part: the lead of a whole engine carries its drive. */
    static Kinetics.Part part(ServerLevel level, BlockPos pos) {
        Kinetics.Part base = new Kinetics.Part(pos.asLong(), BED_INERTIA, BED_RATING, 0, 0, BED_FRICTION);
        Engine e = at(level, pos);
        if (e == null || !e.lead.equals(pos) || !e.shape.formed()) return base;
        return base.with(e.drive, e.drag, BED_FRICTION);
    }

    /** Every tick, after the liquids (what each inlet has) and before the power (the drive it gives). */
    public static void step(ServerLevel level) {
        Grid g = GRIDS.get(level.dimension());
        if (g == null) return;
        if (g.dirty) dev.concord.TickSchedule.timed("engines: found", () -> find(level, g));
        long now = level.getGameTime();
        for (Engine e : g.engines.values()) {
            if (!level.isLoaded(e.lead)) continue;
            tick(level, e, now);
        }
    }

    private static void tick(ServerLevel level, Engine e, long now) {
        List<EngineShape.Cylinder> cyls = e.shape.cylinders();
        int n = cyls.size();
        if (e.cylTorque.length != n) {
            e.cylTorque = new double[n];
            e.cylSteam = new double[n];
            e.sumCT = new double[n];
            e.sumCS = new double[n];
            e.stroke = new int[n];
        }
        Network net = dev.concord.power.Power.networkAt(level, e.lead);
        double w = net == null ? 0 : net.speed(e.lead.asLong());
        e.angle = (e.angle + w * DT) % (2 * Math.PI);
        if (e.angle < 0) e.angle += 2 * Math.PI;
        double set = e.governed(level) * 2 * Math.PI / 60;
        double ahead = Math.max(0, w); // it only pushes one way: run backward, it pushes as from rest
        double push = 0, slope = 0, losses = 0, mean = 0, steam = 0, gauge = 0;
        boolean formed = e.shape.formed();
        for (int i = 0; i < n; i++) {
            EngineShape.Cylinder c = cyls.get(i);
            BlockPos at = pos(c.cell());
            if (!(level.getBlockEntity(at) instanceof CylinderBlockEntity cy)) continue;
            double cutoff = CylinderBlock.cutoff(level.getBlockState(at));
            boolean fed = formed && cy.fed(now);
            double pipe = fed ? Math.max(0, cy.gauge()) + Fluid.ATMOSPHERE : Fluid.ATMOSPHERE;
            // Into a condenser the exhaust can be well under the air's pressure: that's its point.
            double back = fed ? Math.max(MIN_BACK - Fluid.ATMOSPHERE, cy.back()) + Fluid.ATMOSPHERE : Fluid.ATMOSPHERE;
            double m = SteamEngine.meanTorque(c.size(), pipe, back, cutoff, ahead, set);
            double phase = e.angle + SteamEngine.phase(i, n);
            double share = SteamEngine.at(1, phase); // the crank's share of the mean at this angle
            push += share * m;
            slope += share * SteamEngine.slope(c.size(), pipe, back, cutoff, ahead, set);
            losses += SteamEngine.viscous(c.size());
            mean += m;
            cy.demand(fed ? SteamEngine.perSecond(c.size(), pipe, back, cy.kelvin(), cutoff, ahead, set) : 0);
            cy.work(fed ? m * ahead : 0); // what its strokes take from the steam: it leaves colder by that (EnginePorts)
            double taken = fed ? cy.taken() : 0;
            steam += taken;
            gauge += fed ? cy.gauge() : 0;
            e.sumCT[i] += m;
            e.sumCS[i] += taken;
            // A puff at each stroke's end, out of an exhaust open to the air (a piped one's goes on down its pipe).
            int stroke = (int) Math.floor(phase / Math.PI);
            Direction out = CylinderBlock.exhaust(level.getBlockState(at));
            BlockPos mouth = at.relative(out);
            if (stroke != e.stroke[i] && taken > 0 && level.getBlockState(mouth).isAir()) {
                level.sendParticles(ParticleTypes.CLOUD, at.getX() + 0.5 + out.getStepX() * 0.6, at.getY() + 0.5 + out.getStepY() * 0.6,
                        at.getZ() + 0.5 + out.getStepZ() * 0.6, 2, 0.08, 0.08, 0.08, 0.02);
            }
            e.stroke[i] = stroke;
        }
        // The push as a line touching its curve here (slope ≤ 0), and the losses with speed on the drag.
        double drive = formed ? push - slope * ahead : 0, drag = formed ? -slope + losses : 0;
        if (drive != e.drive || drag != e.drag) {
            e.drive = drive;
            e.drag = drag;
            dev.concord.power.Power.update(level, e.lead, part(level, e.lead));
        }
        e.mW.add(Math.abs(w));
        e.mE.add(Math.max(0, (drive - drag * Math.abs(w)) * Math.abs(w))); // W
        e.mT.add(formed ? Math.max(0, mean - losses * ahead) : 0); // what reaches the shaft
        e.mS.add(steam);
        e.mG.add(n == 0 ? 0 : gauge / n);
        if (++e.ticks >= 20) {
            e.rpm = e.mW.take() * 60 / (2 * Math.PI);
            e.kw = e.mE.take() / 1000;
            e.torque = e.mT.take();
            e.steam = e.mS.take();
            e.gauge = e.mG.take();
            for (int i = 0; i < n; i++) {
                e.cylTorque[i] = e.sumCT[i] / e.ticks;
                e.cylSteam[i] = e.sumCS[i] / e.ticks;
                e.sumCT[i] = 0;
                e.sumCS[i] = 0;
            }
            e.ticks = 0;
            e.readings.add(now / 1000.0, e.rpm, e.kw);
        }
    }
}
