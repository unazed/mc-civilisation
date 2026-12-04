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
 */
public final class FluidNetwork {
    public enum Kind { JUNCTION, TANK, FIXED }

    private static final int PICARD = 2;
    /** Rounds past PICARD a step may take while one-way pipes are still shutting. */
    private static final int EXTRA = 3;

    private static final class Node {
        Kind kind;
        double z, volume, area, height, mass, mass0, pRef, gauge, temperature, heat, held = Double.NaN, spilled;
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
        double pumpSet, pumpStiff;
        /** Lets flow only from a to b (a check valve, or an open end that spills but can't draw). */
        boolean oneWay;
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
        Pipe p = pipes.get(pipe);
        p.pumpSet = kgPerSecond;
        p.pumpStiff = stiffness;
    }

    /** The pressure a pump puts across its pipe now (Pa): its boost, and a displacement pump's push at its last flow. */
    public double head(int pipe) {
        Pipe p = pipes.get(pipe);
        return p.boost + p.pumpStiff * (p.pumpSet - p.flow);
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

    // ---- reading ----

    public int nodes() {
        return nodes.size();
    }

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
        return n.kind == Kind.FIXED ? ambient : n.temperature;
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
                    : n.pRef + fluid.bulkModulus() * (n.mass / n.mass0 - 1);
        };
    }

    private double density(Node n) {
        if (!fluid.gas()) return fluid.density();
        if (n.kind == Kind.FIXED) return fluid.density(pressure(n), ambient);
        return fluid.density(pressure(n), n.temperature);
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
     * The mass each closed gas volume would have to let out this step to stay at its pressure as its
     * gas warms (or take in as it cools): the hotter gas flowing in, heat put in, a held temperature.
     * Taken into the flow solve, so warming gas pushes out what it displaces in the same step rather
     * than leaving a pressure jump behind after it (which a steadily warming flue built up into tens
     * of Pa that shouldn't be there).
     */
    private double[] expansion(double[] est, double dt) {
        int n = nodes.size();
        double[] grow = new double[n];
        if (!fluid.gas()) return grow;
        double[] in = new double[n], out = new double[n], inHeat = new double[n];
        for (int j = 0; j < pipes.size(); j++) {
            Pipe q = pipes.get(j);
            if (est[j] == 0) continue;
            int from = est[j] > 0 ? q.a : q.b, to = est[j] > 0 ? q.b : q.a;
            double f = Math.abs(est[j]) * dt;
            out[from] += f;
            in[to] += f;
            inHeat[to] += f * temperature(from);
        }
        for (int i = 0; i < n; i++) {
            Node node = nodes.get(i);
            if (node.kind != Kind.JUNCTION || node.mass <= 0) continue;
            double s = node.source * dt;
            if (s > 0) {
                in[i] += s;
                inHeat[i] += s * node.sourceT;
            }
            double stays = Math.max(0, node.mass - out[i]), total = stays + in[i];
            double t = !Double.isNaN(node.held) ? node.held
                    : total > 1e-12 ? Math.max(1, (stays * node.temperature + inHeat[i] + node.heat * dt / fluid.specificHeat()) / total) : node.temperature;
            grow[i] = (node.mass + in[i] - out[i]) * (1 - node.temperature / t);
        }
        return grow;
    }

    public void step(double dt) {
        int n = nodes.size(), m = pipes.size();
        int[] row = new int[n];
        int free = 0;
        double[] p = new double[n], rho = new double[n];
        for (int i = 0; i < n; i++) {
            Node node = nodes.get(i);
            row[i] = node.kind == Kind.FIXED ? -1 : free++;
            p[i] = pressure(node);
            rho[i] = density(node);
        }
        double[] alpha = new double[m], beta = new double[m], est = new double[m], resist = new double[m];
        for (int j = 0; j < m; j++) est[j] = pipes.get(j).flow;
        double[] x = new double[free];
        // A one-way pipe found pushing backwards is shut: taken out of the solve, so the pressures
        // around it are a closed valve's, not those of a backflow that's then thrown away (which left
        // its node far under what it should be). Shut, it opens again if the pressures would push it
        // forwards; a pipe that shuts in the last round gets another round.
        boolean[] shut = new boolean[m];
        double[] openAlpha = new double[m], openBeta = new double[m];
        boolean changed = false;
        for (int round = 0; round <= PICARD || changed && round <= PICARD + EXTRA; round++) {
            changed = false;
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (q.open <= 0) {
                    alpha[j] = beta[j] = resist[j] = openAlpha[j] = openBeta[j] = 0;
                    continue;
                }
                double dens = Math.abs(est[j]) < 1e-12 ? (rho[q.a] + rho[q.b]) / 2 : rho[est[j] >= 0 ? q.a : q.b];
                double inert = q.length / q.area;
                double fm = Friction.timesFlow(est[j], q.area, q.diameter, fluid.viscosity(), q.roughness / q.diameter);
                double k = q.minor + (q.open < 1 ? 1 / (q.open * q.open) - 1 : 0);
                double r = (fm * q.length / q.diameter + k * Math.abs(est[j])) / (2 * dens * q.area * q.area) + q.linear;
                double weight = dens * Fluid.G * (nodes.get(q.b).z - nodes.get(q.a).z);
                // A displacement pump's push, k(set − Q), is linear in the flow: its k goes in with the resistance.
                openBeta[j] = 1 / (inert / dt + r + q.pumpStiff);
                openAlpha[j] = openBeta[j] * (inert / dt * q.flow + p[q.a] - p[q.b] - weight + q.boost + q.pumpStiff * q.pumpSet);
                beta[j] = shut[j] ? 0 : openBeta[j];
                alpha[j] = shut[j] ? 0 : openAlpha[j];
                resist[j] = r;
            }
            double[] diag = new double[free], rhs = new double[free];
            int[] la = new int[m], lb = new int[m];
            double[] lw = new double[m];
            int links = 0;
            double[] grow = expansion(est, dt);
            for (int i = 0; i < n; i++) {
                Node node = nodes.get(i);
                if (row[i] < 0) continue;
                diag[row[i]] += compliance(node) / dt;
                rhs[row[i]] += node.source + grow[i] / dt; // warming acts as mass put in: its pressure pushes the gas on
            }
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                if (beta[j] == 0) continue;
                int ra = row[q.a], rb = row[q.b];
                if (ra >= 0) {
                    diag[ra] += beta[j];
                    rhs[ra] -= alpha[j];
                }
                if (rb >= 0) {
                    diag[rb] += beta[j];
                    rhs[rb] += alpha[j];
                }
                if (ra >= 0 && rb >= 0) {
                    la[links] = ra;
                    lb[links] = rb;
                    lw[links++] = beta[j];
                }
            }
            java.util.Arrays.fill(x, 0);
            new Spd(free, diag, la, lb, lw, links).solve(rhs, x);
            for (int j = 0; j < m; j++) {
                Pipe q = pipes.get(j);
                double xa = row[q.a] >= 0 ? x[row[q.a]] : 0, xb = row[q.b] >= 0 ? x[row[q.b]] : 0;
                est[j] = alpha[j] + beta[j] * (xa - xb);
                if (!q.oneWay) continue;
                if (shut[j]) {
                    if (round < PICARD && openAlpha[j] + openBeta[j] * (xa - xb) > 0) {
                        shut[j] = false;
                        changed = true;
                    }
                } else if (est[j] < 0) {
                    est[j] = 0;
                    shut[j] = true;
                    changed = true;
                }
            }
        }
        // A node can't give more than it has: an emptied tank stops feeding its pipes (their flows
        // are cut to what it holds, so nothing is made from nothing). Twice, as one cut can starve the next.
        for (int pass = 0; pass < 2; pass++) {
            double[] give = new double[n], have = new double[n];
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
        double[] in = new double[n], out = new double[n], inHeat = new double[n];
        double[][] inShares = new double[n][k];
        for (int j = 0; j < m; j++) {
            Pipe q = pipes.get(j);
            q.flow = est[j];
            q.loss = resist[j] * est[j];
            if (est[j] == 0) continue;
            int from = est[j] > 0 ? q.a : q.b, to = est[j] > 0 ? q.b : q.a;
            double f = Math.abs(est[j]) * dt;
            out[from] += f;
            in[to] += f;
            inHeat[to] += f * temperature(from);
            for (int c = 0; c < k; c++) inShares[to][c] += f * nodes.get(from).shares[c];
        }
        for (int i = 0; i < n; i++) {
            Node node = nodes.get(i);
            if (node.kind == Kind.FIXED) continue;
            double s = node.source * dt;
            if (s > 0) {
                in[i] += s;
                inHeat[i] += s * node.sourceT;
                for (int c = 0; c < k; c++) inShares[i][c] += s * node.sourceShares[c];
            } else {
                out[i] -= s;
            }
            double stays = Math.max(0, node.mass - out[i]);
            double total = stays + in[i];
            if (total > 1e-12) {
                double t = (stays * node.temperature + inHeat[i] + node.heat * dt / fluid.specificHeat()) / total;
                node.temperature = Math.max(1, t);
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
