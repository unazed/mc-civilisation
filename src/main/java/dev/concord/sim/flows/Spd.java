package dev.concord.sim.flows;

/**
 * Solves the systems both networks make each step: symmetric, positive definite, one row a node,
 * with the diagonal its own weight plus its links' and each link a negative off-diagonal (a graph
 * Laplacian plus a diagonal). Conjugate gradients with a Jacobi preconditioner: networks are small
 * once runs are collapsed. FluidNetwork starts each solve from nothing: what it solves for is how
 * far each pressure moves in the step.
 */
final class Spd {
    private final int n;
    private final double[] diag;
    private final int[] start, to;
    private final double[] weight;

    /** diag: each row's diagonal, links included. a, b, w: the links (each a pair of off-diagonals −w). */
    Spd(int n, double[] diag, int[] a, int[] b, double[] w, int links) {
        this.n = n;
        this.diag = diag;
        int[] count = new int[n + 1];
        for (int k = 0; k < links; k++) {
            count[a[k] + 1]++;
            count[b[k] + 1]++;
        }
        for (int i = 0; i < n; i++) count[i + 1] += count[i];
        start = count.clone();
        to = new int[2 * links];
        weight = new double[2 * links];
        int[] at = count.clone();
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
        double[] r = new double[n], z = new double[n], p = new double[n], q = new double[n];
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
