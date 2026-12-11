package dev.concord.sim.flows;

/**
 * Solves the systems both networks make each step: symmetric, positive definite, one row a node,
 * with the diagonal its own weight plus its links' and each link a negative off-diagonal (a graph
 * Laplacian plus a diagonal). Conjugate gradients with a Jacobi preconditioner: networks are small
 * once runs are collapsed. FluidNetwork starts each solve from nothing: what it solves for is how
 * far each pressure moves in the step.
 */
final class Spd {
    private int n;
    private double[] diag;
    private int[] start = new int[1], at = new int[1], to = new int[0];
    private double[] weight = new double[0];
    private double[] r = new double[0], z = r, p = r, q = r;

    /** One to be set and solved again and again (a network's, kept: its arrays grow to what's asked and stay). */
    Spd() {
    }

    /** diag: each row's diagonal, links included. a, b, w: the links (each a pair of off-diagonals −w). */
    Spd(int n, double[] diag, int[] a, int[] b, double[] w, int links) {
        set(n, diag, a, b, w, links);
    }

    /** The system to solve next (as the constructor's). */
    void set(int n, double[] diag, int[] a, int[] b, double[] w, int links) {
        this.n = n;
        this.diag = diag;
        if (start.length < n + 1) {
            start = new int[n + 1];
            at = new int[n + 1];
        }
        if (to.length < 2 * links) {
            to = new int[2 * links];
            weight = new double[2 * links];
        }
        if (r.length < n) {
            r = new double[n];
            z = new double[n];
            p = new double[n];
            q = new double[n];
        }
        int[] count = start;
        java.util.Arrays.fill(count, 0, n + 1, 0);
        for (int k = 0; k < links; k++) {
            count[a[k] + 1]++;
            count[b[k] + 1]++;
        }
        for (int i = 0; i < n; i++) count[i + 1] += count[i];
        System.arraycopy(count, 0, at, 0, n + 1);
        for (int k = 0; k < links; k++) {
            to[at[a[k]]] = b[k];
            weight[at[a[k]]++] = w[k];
            to[at[b[k]]] = a[k];
            weight[at[b[k]]++] = w[k];
        }
    }

    private void times(double[] x, double[] y) {
        for (int i = 0; i < n; i++) {
            double s = diag[i] * x[i];
            for (int k = start[i]; k < start[i + 1]; k++) s -= weight[k] * x[to[k]];
            y[i] = s;
        }
    }

    /** x: the first guess, overwritten with the answer. */
    void solve(double[] rhs, double[] x) {
        if (n == 0) return;
        times(x, q);
        double norm = 0;
        for (int i = 0; i < n; i++) {
            r[i] = rhs[i] - q[i];
            norm += rhs[i] * rhs[i];
        }
        double tol = Math.max(1e-30, 1e-24 * norm);
        double rz = 0;
        for (int i = 0; i < n; i++) {
            z[i] = diag[i] > 0 ? r[i] / diag[i] : r[i];
            p[i] = z[i];
            rz += r[i] * z[i];
        }
        for (int it = 0; it < 4 * n + 50; it++) {
            double rr = 0;
            for (int i = 0; i < n; i++) rr += r[i] * r[i];
            if (rr <= tol) return;
            times(p, q);
            double pq = 0;
            for (int i = 0; i < n; i++) pq += p[i] * q[i];
            if (!(pq > 0)) return;
            double alpha = rz / pq;
            for (int i = 0; i < n; i++) {
                x[i] += alpha * p[i];
                r[i] -= alpha * q[i];
            }
            double next = 0;
            for (int i = 0; i < n; i++) {
                z[i] = diag[i] > 0 ? r[i] / diag[i] : r[i];
                next += r[i] * z[i];
            }
            double beta = next / rz;
            rz = next;
            for (int i = 0; i < n; i++) p[i] = z[i] + beta * p[i];
        }
    }
}
