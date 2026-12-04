package dev.concord.sim.flows;

import java.util.ArrayList;
import java.util.List;

/**
 * Heat as a circuit (agreed design, 2026-12-03): bodies with a heat capacity (J/K) at a temperature,
 * joined by conductances (W/K: a contact, a wall), and fixed temperatures (the outside air). Heat
 * put into a body (W) raises it; each step is implicit, so it's stable at any step and stepping
 * once a second loses nothing. A room's walls are one conductance to outside, not a node a block.
 */
public final class ThermalNetwork {
    /**
     * The coldest a body gets (K). Heat taken at a set rate (W) takes no notice of how little the
     * body has left, so on its own it would run a small body through absolute zero; nothing gets
     * there, and a body held at the floor has simply given all it had. 1 K rather than 0, as
     * FluidNetwork keeps its gas, so nothing downstream divides by a temperature of nothing.
     */
    public static final double FLOOR = 1;

    private final List<double[]> bodies = new ArrayList<>(); // capacity (0: fixed), temperature, heat in
    private final List<double[]> links = new ArrayList<>(); // a, b, conductance

    /** A body of so much heat capacity (J/K) at a temperature (K). */
    public int body(double capacity, double kelvin) {
        bodies.add(new double[]{Math.max(1e-9, capacity), kelvin, 0});
        return bodies.size() - 1;
    }

    /** A temperature that doesn't change (the outside air, the ground). */
    public int fixed(double kelvin) {
        bodies.add(new double[]{0, kelvin, 0});
        return bodies.size() - 1;
    }

    /** Heat flows between a and b at so many W a kelvin of difference. */
    public int link(int a, int b, double conductance) {
        links.add(new double[]{a, b, conductance});
        return links.size() - 1;
    }

    public void conductance(int link, double wattsPerKelvin) {
        links.get(link)[2] = wattsPerKelvin;
    }

    public void heat(int body, double watts) {
        bodies.get(body)[2] = watts;
    }

    public void temperature(int body, double kelvin) {
        bodies.get(body)[1] = kelvin;
    }

    public double temperature(int body) {
        return bodies.get(body)[1];
    }

    /** Heat flowing from a to b along a link now (W). */
    public double flow(int link) {
        double[] l = links.get(link);
        return l[2] * (temperature((int) l[0]) - temperature((int) l[1]));
    }

    /** Heat held above absolute zero by the bodies that aren't fixed (J): conserved but for what's put in or reaches a fixed one (or was asked of a body at the floor). */
    public double energy() {
        double e = 0;
        for (double[] b : bodies) if (b[0] > 0) e += b[0] * b[1];
        return e;
    }

    public void step(double dt) {
        int n = bodies.size();
        int[] row = new int[n];
        int free = 0;
        for (int i = 0; i < n; i++) row[i] = bodies.get(i)[0] > 0 ? free++ : -1;
        double[] diag = new double[free], rhs = new double[free], x = new double[free];
        int[] la = new int[links.size()], lb = new int[links.size()];
        double[] lw = new double[links.size()];
        int count = 0;
        for (int i = 0; i < n; i++) {
            double[] b = bodies.get(i);
            if (row[i] < 0) continue;
            diag[row[i]] += b[0] / dt;
            rhs[row[i]] += b[2];
        }
        // Solved for the change: each link's flow at the temperatures now goes on the right.
        for (double[] l : links) {
            int a = (int) l[0], b = (int) l[1];
            double g = l[2], now = g * (bodies.get(a)[1] - bodies.get(b)[1]);
            if (row[a] >= 0) {
                diag[row[a]] += g;
                rhs[row[a]] -= now;
            }
            if (row[b] >= 0) {
                diag[row[b]] += g;
                rhs[row[b]] += now;
            }
            if (row[a] >= 0 && row[b] >= 0) {
                la[count] = row[a];
                lb[count] = row[b];
                lw[count++] = g;
            }
        }
        new Spd(free, diag, la, lb, lw, count).solve(rhs, x);
        for (int i = 0; i < n; i++) if (row[i] >= 0) bodies.get(i)[1] = Math.max(FLOOR, bodies.get(i)[1] + x[row[i]]);
    }
}
