package dev.concord.world;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Where each family's deposits are, worked out from the world seed alone (nothing is saved).
 * <p>
 * The world is cut into regions of {@link #REGION} × {@link #REGION} chunks. In each region a
 * family gets a number of deposits within its density range, centred at random; biome rules can
 * reject a centre. Each deposit is a stretched, rotated blob: a flat-topped core (80–100%) over the
 * inner third, a smooth fall to the edge, noisy outline, and thin low-grade streaks (5–15%) a little
 * way beyond. Abundance at a chunk is the richest deposit of that family covering it, 0..1.
 * Plain Java, unit tested.
 */
public final class DepositField {
    public static final int REGION = 64;
    static final double CORE = 1 / 3.0, STREAK_REACH = 1.6, WARP = 0.22;
    private static final int CACHE = 4096;

    /** One deposit: its family, centre (chunk coordinates), half-axes in chunks, rotation, and noise seed. */
    public record Deposit(Family family, double cx, double cz, double a, double b, double cos, double sin, long seed) {
        /** Furthest a deposit (streaks and warp included) can reach from its centre, in chunks. */
        double reach() {
            return Math.max(a, b) * STREAK_REACH * (1 + 3 * WARP) + 2;
        }

        /** Abundance this deposit gives the chunk whose centre is at x, z (chunk coordinates). */
        public double at(double x, double z) {
            double dx = x - cx, dz = z - cz;
            if (dx * dx + dz * dz > reach() * reach()) return 0;
            // Domain warp, scaled to the deposit's size: bends the outline into lobes and bays.
            double scale = Math.max(2, b);
            double wx = dx + WARP * 2 * a * Noise.fbm(seed, x / scale, z / scale);
            double wz = dz + WARP * 2 * a * Noise.fbm(seed + 3, x / scale, z / scale);
            double u = wx * cos + wz * sin, v = -wx * sin + wz * cos;
            double d = Math.sqrt((u / a) * (u / a) + (v / b) * (v / b));
            d *= 1 + 0.35 * WARP * Noise.perlin(seed + 5, x / 2.5, z / 2.5); // fine ragged edge
            double core = 0.8 + 0.2 * (0.5 + 0.5 * Noise.perlin(seed + 7, x / 4, z / 4));
            double value = 0;
            if (d < CORE) {
                value = core;
            } else if (d < 1) {
                double t = (d - CORE) / (1 - CORE);
                value = core * (1 - t * t * (3 - 2 * t));
            }
            if (d < STREAK_REACH) {
                // Streaks: ridges of warped noise, long and thin, running out from the deposit.
                double sx = x + 4 * Noise.perlin(seed + 17, x / 9, z / 9), sz = z + 4 * Noise.perlin(seed + 19, x / 9, z / 9);
                double r = (Noise.ridged(seed + 13, sx / 11, sz / 11) - 0.9) / 0.1;
                if (r > 0) {
                    double s = (0.05 + 0.10 * Math.min(1, r)) * Math.min(1, (STREAK_REACH - d) / (STREAK_REACH - 1));
                    value = Math.max(value, s);
                }
            }
            return Math.max(0, Math.min(1, value));
        }
    }

    private record Key(String family, int rx, int rz) {
    }

    private final long seed;
    private final BiomeProbe biomes;
    private final Map<Key, List<Deposit>> cache = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, List<Deposit>> e) {
            return size() > CACHE;
        }
    };

    public DepositField(long seed, BiomeProbe biomes) {
        this.seed = seed;
        this.biomes = biomes;
    }

    private long regionSeed(Family f, int rx, int rz) {
        long h = seed ^ (f.id().hashCode() * 0x9E3779B97F4A7C15L);
        h ^= rx * 0xC2B2AE3D27D4EB4FL + rz * 0x165667B19E3779F9L;
        return h;
    }

    /** A family's deposits centred in region rx, rz. */
    public synchronized List<Deposit> deposits(Family f, int rx, int rz) {
        return cache.computeIfAbsent(new Key(f.id(), rx, rz), k -> place(f, rx, rz));
    }

    private List<Deposit> place(Family f, int rx, int rz) {
        SplittableRandom r = new SplittableRandom(regionSeed(f, rx, rz));
        double x = f.density()[0] + r.nextDouble() * (f.density()[1] - f.density()[0]);
        int n = (int) x + (r.nextDouble() < x - (int) x ? 1 : 0);
        double maxW = f.maxWeight();
        List<Deposit> out = new ArrayList<>();
        for (int attempt = 0; attempt < n * 3 && out.size() < n; attempt++) {
            double cx = rx * REGION + r.nextDouble() * REGION, cz = rz * REGION + r.nextDouble() * REGION;
            double area = f.size()[0] + r.nextDouble() * (f.size()[1] - f.size()[0]);
            double stretch = 1 + r.nextDouble(), angle = r.nextDouble() * Math.PI;
            long noiseSeed = r.nextLong();
            double accept = r.nextDouble();
            double w = f.weight(biomes.tagsAt((int) Math.floor(cx * 16 + 8), (int) Math.floor(cz * 16 + 8)));
            if (accept >= w / maxW) continue;
            double base = Math.sqrt(area / Math.PI);
            out.add(new Deposit(f, cx, cz, base * Math.sqrt(stretch), base / Math.sqrt(stretch),
                    Math.cos(angle), Math.sin(angle), noiseSeed));
        }
        return out;
    }

    /** A family's abundance at chunk cx, cz: 0 (none) to 1 (the richest core). */
    public double abundance(Family f, int cx, int cz) {
        int rx = Math.floorDiv(cx, REGION), rz = Math.floorDiv(cz, REGION);
        double x = cx + 0.5, z = cz + 0.5, best = 0;
        for (int i = -1; i <= 1; i++) {
            for (int j = -1; j <= 1; j++) {
                for (Deposit d : deposits(f, rx + i, rz + j)) {
                    if (Math.abs(x - d.cx()) > d.reach() || Math.abs(z - d.cz()) > d.reach()) continue;
                    best = Math.max(best, d.at(x, z));
                }
            }
        }
        return best;
    }
}
