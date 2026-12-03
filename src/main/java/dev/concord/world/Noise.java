package dev.concord.world;

/** Seeded 2D gradient (Perlin-style) noise in roughly [-1, 1], plus a ridged variant. */
public final class Noise {
    private Noise() {
    }

    private static long hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (z * 0xC2B2AE3D27D4EB4FL);
        h = (h ^ (h >>> 31)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 29)) * 0x94D049BB133111EBL;
        return h ^ (h >>> 32);
    }

    private static double grad(long seed, int x, int z, double dx, double dz) {
        double a = (hash(seed, x, z) >>> 11) * 0x1.0p-53 * Math.PI * 2;
        return Math.cos(a) * dx + Math.sin(a) * dz;
    }

    private static double fade(double t) {
        return t * t * t * (t * (t * 6 - 15) + 10);
    }

    public static double perlin(long seed, double x, double z) {
        int x0 = (int) Math.floor(x), z0 = (int) Math.floor(z);
        double fx = x - x0, fz = z - z0;
        double n00 = grad(seed, x0, z0, fx, fz), n10 = grad(seed, x0 + 1, z0, fx - 1, fz);
        double n01 = grad(seed, x0, z0 + 1, fx, fz - 1), n11 = grad(seed, x0 + 1, z0 + 1, fx - 1, fz - 1);
        double u = fade(fx), v = fade(fz);
        double nx0 = n00 + u * (n10 - n00), nx1 = n01 + u * (n11 - n01);
        return (nx0 + v * (nx1 - nx0)) * 1.41;
    }

    /** Two octaves. */
    public static double fbm(long seed, double x, double z) {
        return (perlin(seed, x, z) + 0.5 * perlin(seed + 1, x * 2, z * 2)) / 1.5;
    }

    /** 1 along the noise's zero lines, falling off either side: thin wandering ridges. */
    public static double ridged(long seed, double x, double z) {
        return 1 - Math.abs(perlin(seed, x, z));
    }
}
