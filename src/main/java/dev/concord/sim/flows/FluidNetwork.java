package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.List;

/**
 * One fluid's network (agreed design, 2026-12-03): nodes that hold fluid joined by pipes, stepped a
 * tick at a time like a circuit. A node has a pressure that follows from what it holds: a closed
 * volume of gas by the ideal gas law, of liquid by its bulk modulus, an open tank by its depth; a
 * fixed node (open to the air, or a reservoir) keeps its pressure. A pipe has the fluid's momentum
 * (it takes time to start and stop: inertance L/A) and Darcy–Weisbach friction (laminar or
 * turbulent), and the weight of what's in it between its ends' heights: the upstream node's
 * density, so a pipe of hot gas weighs less than the air outside it and a chimney draws. A pump is
 * a pipe with a boost. Heat, and whatever the fluid carries (salt, smoke), move with the fluid.
 *
 * <p>Each step is implicit (backward Euler), with each pipe's friction linearised about its flow and
 * refined twice: so it's stable at any step and stiff liquids are no trouble. Masses are carried
 * exactly (what leaves one node enters the next), and pressures follow from them. Units are SI:
 * metres (a block is 1 m), Pa absolute, kg, kg/s, K, W.
 *
 * <p>A liquid can't be pulled under its vapour pressure: there its column breaks (it cavitates). A
 * closed volume of liquid holding less than fills it at that pressure reads that pressure, the rest
 * of it a gap that has to be filled again before its pressure climbs. So a pump on a dry tank pulls
 * its inlet no further down than that, and a siphon can't lift over a crest some 10 m of water high.
 * A gap closes softly: the water filling it is stopped without a hammer blow.
 */
public final class FluidNetwork {
    public enum Kind { JUNCTION, TANK, FIXED }

    private static final int PICARD = 2;
    /** Rounds past PICARD a step may take while one-way pipes are still shutting. */
    private static final int EXTRA = 3;
    /** The pressure a liquid's column breaks at (Pa absolute): about water's vapour pressure, cold. */
    public static final double VAPOUR = 2_000;

    private static final class Node {
        Kind kind;
        double z, volume, area, height, mass, mass0, pRef, gauge, temperature, heat, held = Double.NaN, spilled;
        /** A tank whose inlets shut as it fills (a float valve). */
        boolean floats;
        double source, sourceT;
        /** What it carries, as shares of its mass; a fixed node's are what it lets in; and its source's. */
        double[] shares, sourceShares;
    }

    private static final class Pipe {
        int a, b;
        double length, diameter, area, roughness = 4.5e-5, minor, open = 1, boost, flow, loss;
        /** A resistance that goes with the flow itself (Pa a kg/s), on top of its friction: water seeping through ground. */
        double linear;
        /** A positive-displacement pump's: the flow it's set to (kg/s) and how little it gives way to pressure (Pa a kg/s). */
        double pumpSet, pumpStiff, relief = Double.POSITIVE_INFINITY;
        /** The temperature its flow left the node it came from at, in the last step (K). */
        double leftAt = Double.NaN;
        /** Lets flow only from a to b (a check valve, or an open end that spills but can't draw). */
        boolean oneWay;
        /** Where it meets the tank at one of its ends (portAtA: at a, else at b): so far over the tank's floor (m). 0: at the floor. */
        double port;
        boolean portAtA;
    }

    private final Fluid fluid;
    private final List<Node> nodes = new ArrayList<>();
    private final List<Pipe> pipes = new ArrayList<>();
    private double ambient = Fluid.AMBIENT;

    public FluidNetwork(Fluid fluid) {
        this.fluid = fluid;
    }

    public Fluid fluid() {
        return fluid;
    }

    /** The outside air's temperature (K): what open nodes let in, and how heavy the air outside a chimney is. */
    /** The outside's temperature (K). */
    public double ambient() {
        return ambient;
    }

    public void ambient(double kelvin) {
        ambient = kelvin;
    }

    /** The outside air's pressure at a height: falling about 12 Pa a metre near the ground. */
    public double atmosphere(double z) {
        return Fluid.ATMOSPHERE - Fluid.ATMOSPHERE / (Fluid.AIR_R * ambient) * Fluid.G * z;
    }

    // ---- building ----

    /** A closed volume (m³) at a height, full, at the outside pressure there and the outside temperature. */
    public int junction(double volume, double z) {
        Node n = new Node();
        n.shares = new double[fluid.shares()];
        n.sourceShares = new double[fluid.shares()];
        n.kind = Kind.JUNCTION;
        n.z = z;
        n.volume = volume;
        n.temperature = ambient;
        n.pRef = atmosphere(z);
        n.mass0 = fluid.gas() ? n.pRef * volume / (fluid.gasConstant() * ambient) : fluid.density() * volume;
        n.mass = n.mass0;
        nodes.add(n);
        return nodes.size() - 1;
    }

    /** An open-topped tank of a liquid: its floor area (m²), the height of its floor, how deep it can be filled (m); empty. */
    public int tank(double area, double z, double height) {
        if (fluid.gas()) throw new IllegalArgumentException("a gas has no open tank");
        Node n = new Node();
        n.shares = new double[fluid.shares()];
        n.sourceShares = new double[fluid.shares()];
        n.kind = Kind.TANK;
        n.z = z;
        n.area = area;
        n.height = height;
        n.temperature = ambient;
        nodes.add(n);
        return nodes.size() - 1;
    }

    /** A node whose pressure is held: the outside pressure at its height plus gauge (Pa); open to the air at 0. */
    public int fixed(double z, double gauge) {
        Node n = new Node();
        n.shares = new double[fluid.shares()];
        n.sourceShares = new double[fluid.shares()];
        n.kind = Kind.FIXED;
        n.z = z;
        n.gauge = gauge;
        n.temperature = ambient;
        nodes.add(n);
        return nodes.size() - 1;
    }

    public int open(double z) {
        return fixed(z, 0);
    }

    /** A pipe between two nodes, so long and so wide (m). */
    public int pipe(int a, int b, double length, double diameter) {
        Pipe p = new Pipe();
        p.a = a;
        p.b = b;
        p.length = Math.max(0.01, length);
        p.diameter = diameter;
        p.area = Math.PI * diameter * diameter / 4;
        pipes.add(p);
        return pipes.size() - 1;
    }

    /** Its wall's roughness (m; commercial steel 4.5e-5, cast iron 2.6e-4). */
    public void roughness(int pipe, double metres) {
        pipes.get(pipe).roughness = metres;
    }

    /** Losses in its bends and fittings, as a sum of loss coefficients (a sharp elbow about 1). */
    public void minorLoss(int pipe, double k) {
        pipes.get(pipe).minor = k;
    }

    /** How far its valve is open, 0 to 1: closed, nothing passes; part open, the loss grows as 1 / open². */
    public void valve(int pipe, double open) {
        pipes.get(pipe).open = Math.max(0, Math.min(1, open));
    }

    /** A resistance that goes with the flow itself (Pa a kg/s), on top of the pipe's friction: seeping through ground. */
    public void resistance(int pipe, double pascalsPerKgPerSecond) {
        pipes.get(pipe).linear = Math.max(0, pascalsPerKgPerSecond);
    }

    /** A pump's push along the pipe, from a to b (Pa). */
    public void boost(int pipe, double pascals) {
        pipes.get(pipe).boost = pascals;
    }

    /**
     * A positive-displacement pump in the pipe, from a to b: it holds its flow at so much (kg/s),
     * giving way only stiff Pa a kg/s of slip, so against a shut valve its pressure climbs until
     * something gives. Stiffness 0 takes it out.
     */
    public void displacement(int pipe, double kgPerSecond, double stiffness) {
        displacement(pipe, kgPerSecond, stiffness, Double.POSITIVE_INFINITY);
    }

    /**
     * The same with a relief valve: once its push would pass so much (Pa) the valve lifts and lets
     * the rest of what it moves back round to its inlet, so it holds that pressure and no more,
     * whatever is shut ahead of it.
     */
    public void displacement(int pipe, double kgPerSecond, double stiffness, double relief) {
        Pipe p = pipes.get(pipe);
        p.pumpSet = kgPerSecond;
        p.pumpStiff = stiffness;
        p.relief = relief > 0 ? relief : Double.POSITIVE_INFINITY;
    }

    /**
     * The temperature a pipe's flow left the node it came from at in the last step (K): a gas leaves
     * mixed with what came into the node in the step, not as the node was before it.
     */
    public double leftAt(int pipe) {
        Pipe p = pipes.get(pipe);
        return Double.isNaN(p.leftAt) ? temperature(p.flow >= 0 ? p.a : p.b) : p.leftAt;
    }

    /** The pressure a pump puts across its pipe now (Pa): its boost, and a displacement pump's push at its last flow. */
    public double head(int pipe) {
        Pipe p = pipes.get(pipe);
        return p.boost + Math.min(p.relief, p.pumpStiff * (p.pumpSet - p.flow));
    }

    /** Sets a fixed node's pressure over the outside's at its height (Pa): a well's water rising and falling. */
    public void gauge(int node, double pascals) {
        nodes.get(node).gauge = pascals;
    }

    /** Heat put into a node's fluid (W; negative takes it out). */
    public void heat(int node, double watts) {
        nodes.get(node).heat = watts;
    }

    /** Fluid put into a node from outside the network (kg/s), at a temperature and with so much smoke in it (share 0, a mass fraction). */
    public void source(int node, double kgPerSecond, double temperature, double smoke) {
        double[] sh = new double[fluid.shares()];
        sh[0] = smoke;
        source(node, kgPerSecond, temperature, sh);
    }

    /** As above, with every carried share (in the fluid's order). */
    public void source(int node, double kgPerSecond, double temperature, double[] shares) {
        Node n = nodes.get(node);
        n.source = kgPerSecond;
        n.sourceT = temperature;
        for (int i = 0; i < n.sourceShares.length; i++) n.sourceShares[i] = i < shares.length ? shares[i] : 0;
    }

    /** Sets a node's carried shares now (a fixed node: what it lets in; a tank: what it held before a rebuild). */
    public void shares(int node, double[] shares) {
        Node n = nodes.get(node);
        for (int i = 0; i < n.shares.length; i++) n.shares[i] = i < shares.length ? Math.max(0, Math.min(1, shares[i])) : 0;
    }

    /** The last of a tank's depth over which its float valve closes, as a share of it. */
    public static final double FLOAT = 0.02;

    /**
     * Gives a tank a float valve (a cistern's ball-cock) on every pipe into it: as the water nears
     * its top the valve closes, over the last {@link #FLOAT} of its depth, and full it takes nothing
     * more, so what's behind it backs up and goes elsewhere (up to a tank higher still) and nothing
     * runs over. Water still leaves by the same pipes. Without one a full tank spills what it's fed.
     */
    public void floatValve(int tank) {
        if (nodes.get(tank).kind != Kind.TANK) throw new IllegalArgumentException("not a tank");
        nodes.get(tank).floats = true;
    }

    /** How far a tank's float valve is open (1: wide, or it has none; 0: shut). */
    private double floatOpen(Node n) {
        if (n.kind != Kind.TANK || !n.floats) return 1;
        double max = fluid.density() * n.area * n.height;
        return max <= 0 ? 0 : Math.max(0, Math.min(1, (max - n.mass) / (FLOAT * max)));
    }

    /**
     * Where a pipe meets the open tank (a node) at one of its ends: so far over the tank's floor (m). While the
     * tank's water stands over it, nothing changes (the depth over the port is what pushes). Once the
     * water's under it the port is in the air: the tank can still be filled through it, against the
     * outside's pressure there and no less, and nothing can be drawn out of it. As the water falls
     * across the port's own width it's throttled, like a weir, so an overflow settles at its pipe.
     */
    public void port(int pipe, int tank, double height) {
        Pipe p = pipes.get(pipe);
        if (nodes.get(tank).kind != Kind.TANK || p.a != tank && p.b != tank) throw new IllegalArgumentException("not a tank at this pipe's end");
        p.port = Math.max(0, height);
        p.portAtA = p.a == tank;
    }

    /** A pipe that lets flow only from a to b. */
    public void oneWay(int pipe, boolean only) {
        pipes.get(pipe).oneWay = only;
    }

    /** Holds a node's fluid at a temperature (NaN lets it go): a fire, for a test. */
    public void holdTemperature(int node, double kelvin) {
        Node n = nodes.get(node);
        n.held = kelvin;
        if (!Double.isNaN(kelvin)) n.temperature = kelvin;
    }

    /** Sets a node's fluid temperature now (a closed gas volume keeps its mass, so its pressure follows). */
    public void temperature(int node, double kelvin) {
        nodes.get(node).temperature = kelvin;
    }

    /** Sets a closed gas volume's temperature at the outside pressure for its height (what it held before a rebuild). */
    public void warm(int node, double kelvin) {
        Node n = nodes.get(node);
        n.temperature = kelvin;
        if (n.kind == Kind.JUNCTION && fluid.gas()) n.mass = n.pRef * n.volume / (fluid.gasConstant() * kelvin);
    }

    /** Sets how much fluid a node holds (kg): to fill a tank, or pressurise a vessel. */
    public void mass(int node, double kg) {
        nodes.get(node).mass = Math.max(0, kg);
    }

    /**
     * Sets a closed volume's pressure now (Pa absolute), by what it holds: what a junction read before a
     * rebuild. Carry this, not the mass: a liquid junction's pressure goes with mass over its own full
     * mass, so the same kilograms in a smaller volume would read gigapascals.
     */
    public void pressure(int node, double pascals) {
        Node n = nodes.get(node);
        if (n.kind != Kind.JUNCTION) return;
        n.mass = Math.max(0, fluid.gas() ? pascals * n.volume / (fluid.gasConstant() * n.temperature)
                : n.mass0 * (1 + (pascals - n.pRef) / fluid.bulkModulus()));
    }

    /**
     * How full a closed volume is: what it holds over what fills it at the outside's pressure (1: just
     * full; a liquid's pressure goes with this, and under 1 by more than a hair its column has broken).
     * This is what a rebuild carries for a junction: it keeps its pressure whatever its new volume, and
     * a gap stays a gap.
     */
    public double filled(int node) {
        Node n = nodes.get(node);
        return n.kind == Kind.JUNCTION && n.mass0 > 0 ? n.mass / n.mass0 : 1;
    }

    public void filled(int node, double share) {
        Node n = nodes.get(node);
        if (n.kind == Kind.JUNCTION) n.mass = Math.max(0, n.mass0 * share);
    }

    // ---- reading ----

    public int nodes() {
        return nodes.size();
    }

    /**
     * Heat the gas steps' keeping of a node's temperature between what it held and took in has made or
     * lost so far (kg K, the size of it either way): nothing while a step's flows are the ones its
     * leaving temperatures were reckoned by, which a test can hold it to.
     */
    public double trimmed() {
        return trimmed;
    }

    private double trimmed;

    public int pipes() {
        return pipes.size();
    }

    public double pressure(int node) {
        return pressure(nodes.get(node));
    }

    /** Above the outside pressure at its height (Pa). */
    public double gauge(int node) {
        Node n = nodes.get(node);
        return pressure(n) - atmosphere(n.z);
    }

    public double temperature(int node) {
        Node n = nodes.get(node);
        return n.kind == Kind.FIXED ? fixedT(n) : n.temperature;
    }

    /** A fixed node's fluid: the outside's temperature, unless it's held at its own (a creative source). */
    private double fixedT(Node n) {
        return Double.isNaN(n.held) ? ambient : n.held;
    }

    /** Share 0 (smoke, for a gas). */
    public double smoke(int node) {
        return share(node, 0);
    }

    /** A carried share at a node (a mass fraction). */
    public double share(int node, int which) {
        Node n = nodes.get(node);
        return which < n.shares.length ? n.shares[which] : 0;
    }

    public double mass(int node) {
        return nodes.get(node).mass;
    }

    public double density(int node) {
        return density(nodes.get(node));
    }

    /** A tank's depth (m). */
    public double level(int node) {
        Node n = nodes.get(node);
        return n.kind == Kind.TANK ? n.mass / (fluid.density() * n.area) : 0;
    }

    /** What a tank has spilled over its top, all told (kg). */
    public double spilled(int node) {
        return nodes.get(node).spilled;
    }

    /** A pipe's ends. */
    public int from(int pipe) {
        return pipes.get(pipe).a;
    }

    public int to(int pipe) {
        return pipes.get(pipe).b;
    }

    /** Sets a pipe's flow now (kg/s, a to b): what it carried before a rebuild. */
    public void flow(int pipe, double kgPerSecond) {
        pipes.get(pipe).flow = kgPerSecond;
    }

    /** Mass flow from a to b (kg/s). */
    public double flow(int pipe) {
        return pipes.get(pipe).flow;
    }

    /** Pressure lost to friction along it at its last flow (Pa). */
    public double loss(int pipe) {
        return pipes.get(pipe).loss;
    }

    /** Power a pump's boost puts in (W): pressure × volume flow. */
    public double pumpPower(int pipe) {
        Pipe p = pipes.get(pipe);
        Node up = nodes.get(p.flow >= 0 ? p.a : p.b);
        return head(pipe) * p.flow / density(up);
    }

    private double pressure(Node n) {
        return switch (n.kind) {
            case FIXED -> atmosphere(n.z) + n.gauge;
            case TANK -> atmosphere(n.z) + Fluid.G * n.mass / n.area;
            case JUNCTION -> fluid.gas() ? n.mass * fluid.gasConstant() * n.temperature / n.volume
                    : Math.max(VAPOUR, n.pRef + fluid.bulkModulus() * (n.mass / n.mass0 - 1));
        };
    }

    /** What a closed volume of liquid holds when it's just full at the pressure its column breaks at (kg). */
    private double brimful(Node n) {
        return n.mass0 * (1 + (VAPOUR - n.pRef) / fluid.bulkModulus());
    }

    /** What comes into each node less what leaves it at these flows, its source too (kg/s). */
    // ---- a step's working arrays, kept from step to step ----
    // (Made afresh they were a hundred and more arrays a step, a step a tick for every network and
    // hundreds a second for a flue: most of what the garbage collector had to clear, and its pauses
    // were the slow ticks. Each place that wants one has its own, handed back clean.)

    private final double[][] dScratch = new double[31][];
    private final int[][] iScratch = new int[5][];
    private final boolean[][] bScratch = new boolean[4][];
    private double[] leftA, leftB;
    private double[][] shares2;
    private final Spd spd = new Spd();

    private double[] ds(int slot, int size) {
        double[] a = dScratch[slot];
        if (a == null || a.length != size) return dScratch[slot] = new double[size];
        java.util.Arrays.fill(a, 0);
        return a;
    }

    private int[] is(int slot, int size) {
        int[] a = iScratch[slot];
        if (a == null || a.length != size) return iScratch[slot] = new int[size];
        java.util.Arrays.fill(a, 0);
        return a;
    }

    private boolean[] bs(int slot, int size) {
        boolean[] a = bScratch[slot];
        if (a == null || a.length != size) return bScratch[slot] = new boolean[size];
        java.util.Arrays.fill(a, false);
        return a;
    }

    private double[] leftA(int n) {
        return leftA == null || leftA.length != n ? leftA = new double[n] : leftA;
    }

    private double[] leftB(int n) {
        return leftB == null || leftB.length != n ? leftB = new double[n] : leftB;
    }

    private double[][] shares2(int n, int k) {
        if (shares2 == null || shares2.length != n || (n > 0 && shares2[0].length != k)) return shares2 = new double[n][k];
        for (double[] row : shares2) java.util.Arrays.fill(row, 0);
        return shares2;
    }

    private double[] gains(double[] est) {
        double[] net = ds(0, nodes.size());
        for (int i = 0; i < net.length; i++) net[i] = nodes.get(i).source;
        for (int j = 0; j < est.length; j++) {
            net[pipes.get(j).a] -= est[j];
            net[pipes.get(j).b] += est[j];
        }
        return net;
    }

    private double density(Node n) {
        if (!fluid.gas()) return fluid.density();
        if (n.kind == Kind.FIXED) return fluid.density(pressure(n), fixedT(n));
        return fluid.density(pressure(n), n.temperature);
    }

    /** A gas's density for its weight in a pipe: at the outside's ground pressure and its own temperature, as the outside air's is taken. */
    private double weighs(Node n) {
        return fluid.density(Fluid.ATMOSPHERE, n.kind == Kind.FIXED ? fixedT(n) : n.temperature);
    }

    /** A gas node whose temperature is its own to find: a closed volume not held at one. */
    private static boolean mixes(Node n) {
        return n.kind == Kind.JUNCTION && Double.isNaN(n.held);
    }

    /** Mass taken in a Pa more pressure (kg/Pa); 0 for a fixed node. */
    private double compliance(Node n) {
        return switch (n.kind) {
            case FIXED -> 0;
            case TANK -> n.area / Fluid.G;
            case JUNCTION -> fluid.gas() ? n.volume / (fluid.gasConstant() * n.temperature) : n.mass0 / fluid.bulkModulus();
        };
    }

    // ---- stepping ----

    /**
     * The temperature a gas leaves each node at over a step with these flows (K): what the node holds
     * mixed with all that comes in, heat put in too (a fixed or held node: its own). The step is
     * solved in heat as well as mass with these: a closed volume's pressure goes as its mass times its
     * temperature, so what each pipe carries is weighed by the temperature it carries it at, leaving
     * one node and reaching the next alike. Hot gas let into a cold main is then pushed against by
     * the pressure it makes there in the same step. (Weighed by mass alone, with the warming put in a
     * round late, a 5 kPa gas cooler's outlet opening into a cold 100 mm main read 900 kPa for a tick
     * and burst it, 2026-12-11.)
     */
    private double[] leaving(double[] est, double dt) {
        int n = nodes.size();
        double[] th = ds(1, n);
        for (int i = 0; i < n; i++) th[i] = temperature(i);
        for (int sweep = 0; sweep < 3; sweep++) {
            double[] in = ds(2, n), inHeat = ds(3, n);
            for (int j = 0; j < pipes.size(); j++) {
                Pipe q = pipes.get(j);
                if (est[j] == 0) continue;
                int from = est[j] > 0 ? q.a : q.b, to = est[j] > 0 ? q.b : q.a;
                double f = Math.abs(est[j]) * dt;
                in[to] += f;
                inHeat[to] += f * th[from];
            }
            double[] next = sweep % 2 == 0 ? leftA(n) : leftB(n);
            System.arraycopy(th, 0, next, 0, n);
            for (int i = 0; i < n; i++) {
                Node node = nodes.get(i);
                if (node.kind != Kind.JUNCTION || !Double.isNaN(node.held)) continue;
                double s = Math.max(0, node.source) * dt, total = node.mass + in[i] + s;
                if (total > 1e-12) next[i] = Math.max(1, (node.mass * node.temperature + inHeat[i] + s * node.sourceT + node.heat * dt / fluid.specificHeat()) / total);
            }
            th = next;
        }
        return th;
    }

    /**
     * The fastest a node's contents were turned over in the last step: what left it a second over
     * what it held (1/s). Heat is carried exactly only while a step moves less out of a node than it
     * holds (dt × this under 1); past that its mixing clamps, so a caller with fast gas splits its step.
     */
    public double turnover() {
        return turnover;
    }

    private double turnover;

    public void step(double dt) {
        int n = nodes.size(), m = pipes.size();
        int[] row = is(0, n);
        double[] p = ds(4, n), rho = ds(5, n);
        // A closed volume of liquid whose column has broken is held at that pressure, out of the solve
        // like a fixed node, while the gap in it lasts; one being filled past its gap goes back in, with
        // the gap as mass it has to take first. Each is short of full by so much (kg; under 0: over full).
        boolean[] breaks = bs(0, n), held = bs(1, n);
        double[] whole = ds(6, n), shortOf = ds(7, n);
        for (int i = 0; i < n; i++) {
            Node node = nodes.get(i);
            p[i] = whole[i] = pressure(node);
            rho[i] = density(node);
            if (fluid.gas() || node.kind != Kind.JUNCTION) continue;
            breaks[i] = true;
            shortOf[i] = brimful(node) - node.mass;
            held[i] = shortOf[i] > 1e-12 * node.mass0;
        }
        double[] alpha = ds(8, m), beta = ds(9, m), est = ds(10, m), resist = ds(11, m);
        for (int j = 0; j < m; j++) est[j] = pipes.get(j).flow;
        // A one-way pipe found pushing backwards is shut: taken out of the solve, so the pressures
        // around it are a closed valve's, not those of a backflow that's then thrown away (which left
        // its node far under what it should be). Shut, it opens again if the pressures would push it
        // forwards; a pipe that shuts in the last round gets another round.
        boolean[] shut = bs(2, m);
        double[] openAlpha = ds(12, m), openBeta = ds(13, m);
        // Ports over a tank's floor: how much of each the water covers (1: all), the pressure the air
        // there holds over what the tank's water gives at its floor, and which way flow leaves the tank.
        double[] cover = ds(14, m), lift = ds(15, m);
        int[] leaves = is(1, m), only = is(2, m);
        for (int j = 0; j < m; j++) {
            Pipe q = pipes.get(j);
            cover[j] = 1;
            only[j] = q.oneWay ? 1 : 0;
            if (!(q.port > 0)) continue;
            boolean atA = q.portAtA;
            Node tank = nodes.get(atA ? q.a : q.b);
            double depth = tank.mass / (fluid.density() * tank.area);
            leaves[j] = atA ? 1 : -1;
            cover[j] = Math.max(0, Math.min(1, (depth - q.port) / q.diameter + 0.5));
            lift[j] = fluid.density() * Fluid.G * Math.max(0, q.port - depth);
            if (cover[j] <= 0 && only[j] == 0) only[j] = -leaves[j]; // in the air: it only pours in
        }
        // Float valves: how far the one at each end is open to what comes in; shut, the pipe only lets
        // out of that tank, and with nothing it may then do (shut both ways) it's closed for the step.
        double[] openA = ds(16, m), openB = ds(17, m);
        boolean[] closed = bs(3, m);
        for (int j = 0; j < m; j++) {
            Pipe q = pipes.get(j);
            openA[j] = floatOpen(nodes.get(q.a));
            openB[j] = floatOpen(nodes.get(q.b));
            for (int end = 0; end < 2; end++) {
                if ((end == 0 ? openA[j] : openB[j]) > 0) continue;
                int out = end == 0 ? 1 : -1; // the way flow leaves that tank
                if (only[j] == 0) only[j] = out;
                else if (only[j] != out) closed[j] = true;
            }
        }
        boolean changed = false, last = false;
        // A gas: the temperature each node's gas leaves at, and each pipe carries its flow at (leaving).
        boolean gas = fluid.gas();
        double[] theta = null, carried = ds(18, m);
        for (int round = 0; ; round++) {
            changed = false;
            int free = 0;
            for (int i = 0; i < n; i++) {
                row[i] = nodes.get(i).kind == Kind.FIXED || held[i] ? -1 : free++;
                if (breaks[i]) p[i] = held[i] ? VAPOUR : whole[i];
            }
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (q.open <= 0 || closed[j]) {
                    alpha[j] = beta[j] = resist[j] = openAlpha[j] = openBeta[j] = 0;
                    if (closed[j]) est[j] = 0;
                    continue;
                }
                double dens = Math.abs(est[j]) < 1e-12 ? (rho[q.a] + rho[q.b]) / 2 : rho[est[j] >= 0 ? q.a : q.b];
                double inert = q.length / q.area;
                double fm = Friction.timesFlow(est[j], q.area, q.diameter, fluid.viscosity(), q.roughness / q.diameter);
                double k = q.minor + (q.open < 1 ? 1 / (q.open * q.open) - 1 : 0);
                // A port the water only part covers lets less out, as a valve part open would.
                if (cover[j] > 0 && cover[j] < 1 && est[j] * leaves[j] > 0) k += 1 / (cover[j] * cover[j]) - 1;
                // A float valve part shut throttles what comes in through it.
                double valve = est[j] > 0 ? openB[j] : est[j] < 0 ? openA[j] : 1;
                if (valve > 0 && valve < 1) k += 1 / (valve * valve) - 1;
                double r = (fm * q.length / q.diameter + k * Math.abs(est[j])) / (2 * dens * q.area * q.area) + q.linear;
                // What's in it weighs by its temperature alone (a gas): against the outside's pressure, which
                // falls with height as air of one density, a gas weighed by its own pressure too came out
                // 1% light 70 m up, and a cold chimney drew a gram a second by that alone.
                double heavy = !fluid.gas() ? dens
                        : Math.abs(est[j]) < 1e-12 ? (weighs(nodes.get(q.a)) + weighs(nodes.get(q.b))) / 2 : weighs(nodes.get(est[j] >= 0 ? q.a : q.b));
                double weight = heavy * Fluid.G * (nodes.get(q.b).z - nodes.get(q.a).z);
                // A displacement pump's push, k(set − Q), is linear in the flow: its k goes in with the resistance.
                // Past its relief valve's pressure it pushes with that and no more, however little flows.
                double stiff = q.pumpStiff, push = q.pumpStiff * q.pumpSet;
                if (stiff > 0 && stiff * (q.pumpSet - est[j]) > q.relief) {
                    stiff = 0;
                    push = q.relief;
                }
                openBeta[j] = 1 / (inert / dt + r + stiff);
                // Water rushing in to close a gap is stopped by it: its momentum is spent in the gap's collapse,
                // not kept for a hammer blow of a megapascal on the pipe being filled again (softened on purpose).
                int into = q.flow >= 0 ? q.b : q.a;
                double moving = breaks[into] && !held[into] && shortOf[into] > 0 ? 0 : q.flow;
                openAlpha[j] = openBeta[j] * (inert / dt * moving + p[q.a] - p[q.b] + leaves[j] * lift[j] - weight + q.boost + push);
                beta[j] = shut[j] ? 0 : openBeta[j];
                alpha[j] = shut[j] ? 0 : openAlpha[j];
                resist[j] = r;
            }
            double[] diag = ds(19, free), rhs = ds(20, free);
            int[] la = is(3, m), lb = is(4, m);
            double[] lw = ds(21, m);
            int links = 0;
            if (gas) {
                theta = leaving(est, dt);
                for (int j = 0; j < m; j++) {
                    Pipe q = pipes.get(j);
                    double way = est[j] != 0 ? est[j] : alpha[j];
                    carried[j] = way > 0 ? theta[q.a] : way < 0 ? theta[q.b] : (theta[q.a] + theta[q.b]) / 2;
                    // Into a node held at a temperature (a fire) it's weighed by that: there it's worth as much.
                    Node into = way > 0 ? nodes.get(q.b) : way < 0 ? nodes.get(q.a) : null;
                    if (into != null && into.kind != Kind.FIXED && !mixes(into)) carried[j] = into.temperature;
                }
            } else {
                java.util.Arrays.fill(carried, 1);
            }
            for (int i = 0; i < n; i++) {
                Node node = nodes.get(i);
                if (row[i] < 0) continue;
                if (!gas) {
                    diag[row[i]] += compliance(node) / dt;
                    rhs[row[i]] += node.source;
                    if (breaks[i] && shortOf[i] > 0) rhs[row[i]] -= shortOf[i] / dt; // its gap fills before its pressure climbs
                } else if (mixes(node)) {
                    // Its heat: what comes in at its temperature, what's drawn off at the node's.
                    diag[row[i]] += compliance(node) * node.temperature / dt;
                    rhs[row[i]] += (node.source > 0 ? node.source * node.sourceT : node.source * theta[i]) + node.heat / fluid.specificHeat();
                } else {
                    // Held at its temperature (a fire): its mass, weighed by that.
                    diag[row[i]] += compliance(node) * node.temperature / dt;
                    rhs[row[i]] += node.source * node.temperature;
                }
            }
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (beta[j] == 0) continue;
                int ra = row[q.a], rb = row[q.b];
                double w = carried[j];
                if (ra >= 0) {
                    diag[ra] += beta[j] * w;
                    rhs[ra] -= alpha[j] * w;
                    // Leaving for a held node it still goes at this one's temperature: the difference, at the flow last found.
                    if (gas && est[j] > 0) rhs[ra] += (w - theta[q.a]) * est[j];
                }
                if (rb >= 0) {
                    diag[rb] += beta[j] * w;
                    rhs[rb] += alpha[j] * w;
                    if (gas && est[j] < 0) rhs[rb] -= (w - theta[q.b]) * est[j];
                }
                if (ra >= 0 && rb >= 0) {
                    la[links] = ra;
                    lb[links] = rb;
                    lw[links++] = beta[j] * w;
                }
            }
            double[] x = ds(22, free);
            spd.set(free, diag, la, lb, lw, links);
            spd.solve(rhs, x);
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                double xa = row[q.a] >= 0 ? x[row[q.a]] : 0, xb = row[q.b] >= 0 ? x[row[q.b]] : 0;
                est[j] = alpha[j] + beta[j] * (xa - xb);
                if (only[j] == 0) continue;
                if (shut[j]) {
                    if (round < PICARD && (openAlpha[j] + openBeta[j] * (xa - xb)) * only[j] > 0) {
                        shut[j] = false;
                        changed = true;
                    }
                } else if (est[j] * only[j] < 0) {
                    est[j] = 0;
                    shut[j] = true;
                    changed = true;
                }
            }
            if (last) break;
            // A volume pulled under the pressure its column breaks at is held there; a held one that would
            // be filled past its gap is let go (only in the first rounds, as a one-way pipe opens, so the two
            // can't take turns for ever).
            double[] net = null;
            for (int i = 0; i < n; i++) {
                if (!breaks[i]) continue;
                if (!held[i]) {
                    if (p[i] + x[row[i]] < VAPOUR - 1e-3) {
                        held[i] = true;
                        changed = true;
                    }
                } else if (round < PICARD) {
                    if (net == null) net = gains(est);
                    if (net[i] * dt > shortOf[i] + 1e-12) {
                        held[i] = false;
                        changed = true;
                    }
                }
            }
            if (round < PICARD || changed && round < PICARD + EXTRA) continue;
            // Out of rounds. A volume still held that would be filled past its gap gets one more round, let
            // go: left held, what's over would read as a kick of many MPa in a stiff liquid.
            if (!fluid.gas()) {
                net = gains(est);
                for (int i = 0; i < n; i++) {
                    if (!held[i] || net[i] * dt <= shortOf[i] + 1e-12) continue;
                    held[i] = false;
                    last = true;
                }
            }
            if (!last) break;
        }
        // A node can't give more than it has: an emptied tank stops feeding its pipes (their flows
        // are cut to what it holds, so nothing is made from nothing). Twice, as one cut can starve the next.
        for (int pass = 0; pass < 2; pass++) {
            double[] give = ds(23, n), have = ds(24, n);
            for (int i = 0; i < n; i++) {
                Node node = nodes.get(i);
                have[i] = node.mass + Math.max(0, node.source) * dt;
                give[i] = Math.max(0, -node.source) * dt;
            }
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (est[j] == 0) continue;
                int from = est[j] > 0 ? q.a : q.b, to = est[j] > 0 ? q.b : q.a;
                give[from] += Math.abs(est[j]) * dt;
                have[to] += Math.abs(est[j]) * dt;
            }
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (est[j] == 0) continue;
                int from = est[j] > 0 ? q.a : q.b;
                if (nodes.get(from).kind != Kind.FIXED && give[from] > have[from] && give[from] > 0) est[j] *= have[from] / give[from];
            }
        }
        // What came in and went out of each node this step, and what it brought with it.
        int k = fluid.shares();
        double[] in = ds(25, n), out = ds(26, n), inHeat = ds(27, n), outHeat = ds(28, n);
        // A gas: the coolest and hottest of what a node holds and takes in, to keep what it's left at between.
        double[] coolest = ds(29, n), hottest = ds(30, n);
        for (int i = 0; i < n; i++) coolest[i] = hottest[i] = nodes.get(i).temperature;
        double[][] inShares = shares2(n, k);
        for (int j = 0; j < m; j++) {
            Pipe q = pipes.get(j);
            q.flow = est[j];
            q.loss = resist[j] * est[j];
            if (est[j] == 0) continue;
            int from = est[j] > 0 ? q.a : q.b, to = est[j] > 0 ? q.b : q.a;
            double f = Math.abs(est[j]) * dt;
            out[from] += f;
            in[to] += f;
            // What it's worth where it arrives, by the way it went in the end (the solve may have turned it
            // from the way its weight was chosen by: taken at that weight it came in at the receiver's own
            // temperature, heat from nothing). Into a node held at a temperature, by that.
            Node into = nodes.get(to);
            double at = !gas ? temperature(from) : into.kind != Kind.FIXED && !mixes(into) ? into.temperature : theta[from];
            q.leftAt = gas ? theta[from] : at;
            inHeat[to] += f * at;
            outHeat[from] += f * (gas ? theta[from] : at);
            coolest[to] = Math.min(coolest[to], at);
            hottest[to] = Math.max(hottest[to], at);
            for (int c = 0; c < k; c++) inShares[to][c] += f * nodes.get(from).shares[c];
        }
        turnover = 0;
        for (int i = 0; i < n; i++) {
            Node node = nodes.get(i);
            if (node.kind == Kind.FIXED) continue;
            if (node.mass > 1e-12) turnover = Math.max(turnover, out[i] / dt / node.mass);
            double s = node.source * dt;
            if (s > 0) {
                in[i] += s;
                inHeat[i] += s * node.sourceT;
                coolest[i] = Math.min(coolest[i], node.sourceT);
                hottest[i] = Math.max(hottest[i], node.sourceT);
                for (int c = 0; c < k; c++) inShares[i][c] += s * node.sourceShares[c];
            } else {
                out[i] -= s;
                if (gas) outHeat[i] -= s * theta[i];
            }
            double stays = Math.max(0, node.mass - out[i]);
            double total = stays + in[i];
            if (total > 1e-12) {
                if (gas) {
                    // Its heat as the step was solved, so its pressure is the one found; between what it had and
                    // what came in (the flows may have turned out other than the ones its leaving was reckoned by).
                    double left = node.mass + in[i] - out[i], warmed = node.heat * dt / fluid.specificHeat();
                    if (left > 1e-12) {
                        double t = (node.mass * node.temperature + inHeat[i] - outHeat[i] + warmed) / left;
                        double lo = coolest[i] + Math.min(0, warmed / left), hi = hottest[i] + Math.max(0, warmed / left);
                        node.temperature = Math.max(1, Math.max(lo, Math.min(hi, t)));
                        trimmed += Math.abs(left * (node.temperature - t));
                    }
                } else {
                    double t = (stays * node.temperature + inHeat[i] + node.heat * dt / fluid.specificHeat()) / total;
                    node.temperature = Math.max(1, t);
                }
                for (int c = 0; c < k; c++) node.shares[c] = Math.max(0, Math.min(1, (stays * node.shares[c] + inShares[i][c]) / total));
            }
            if (!Double.isNaN(node.held)) node.temperature = node.held;
            node.mass += in[i] - out[i];
            if (node.kind == Kind.TANK) {
                double max = fluid.density() * node.area * node.height;
                if (node.mass > max) {
                    node.spilled += node.mass - max;
                    node.mass = max;
                }
            }
            if (node.mass < 0) node.mass = 0;
        }
    }
}
