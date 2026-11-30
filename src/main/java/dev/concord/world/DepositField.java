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
 * reject a centre. A deposit's outline follows its family's {@link Family.Shape}: a warped blob,
 * a soft banded sheet, a long curving belt or a few thin vein strands. All have rich cores
 * (80–100%) fading to nothing, with thin low-grade streaks (5–15%) beyond. A family that follows
 * biomes (placers along rivers) only covers chunks in or beside them. Abundance at a chunk is the
 * richest deposit of that family covering it, 0..1. Plain Java, unit tested.
 */
public final class DepositField {
    public static final int REGION = 64;
    static final double CORE = 1 / 3.0, STREAK_REACH = 1.6, WARP = 0.22;
    /** Longest half-length of a vein strand, in chunks. */
    static final double MAX_STRAND = 24, MIN_STRAND = 8, MAX_BELT = 30;
    private static final int CACHE = 4096;

    /**
     * One deposit. a and b are half-length and half-width in chunks (for veins, of each strand);
     * strands, spacing and the offsets only matter for veins.
     */
    public record Deposit(Family family, double cx, double cz, double a, double b, double cos, double sin, long seed,
                          int strands, double spacing) {
        /** Furthest a deposit (streaks and bends included) can reach from its centre, in chunks. */
        double reach() {
            return switch (family.shape()) {
                case VEINS -> a * 1.6 + spacing * strands / 2 + 4;
                case BELT -> a * 1.68 + b * 2 + 4;
                default -> Math.max(a, b) * STREAK_REACH * (1 + 3 * WARP) + 2;
            };
        }

        /** Abundance this deposit gives the chunk whose centre is at x, z (chunk coordinates). */
        public double at(double x, double z) {
            double dx = x - cx, dz = z - cz;
            if (dx * dx + dz * dz > reach() * reach()) return 0;
            double u = dx * cos + dz * sin, v = -dx * sin + dz * cos;
            double core = 0.8 + 0.2 * (0.5 + 0.5 * Noise.perlin(seed + 7, x / 4, z / 4));
            double value = switch (family.shape()) {
                case VEINS -> veins(u, v, core);
                case BELT -> strand(u, v, 0, 0, a, b, a * 0.18, a * 0.9, core, seed);
                case SHEET -> sheet(x, z, dx, dz, u, core);
                case BLOB -> blob(x, z, dx, dz, core);
            };
            return Math.max(0, Math.min(1, value));
        }

        private double blob(double x, double z, double dx, double dz, double core) {
            double d = warpedDistance(x, z, dx, dz, 1);
            double value = fall(d, CORE, core);
            return Math.max(value, streak(x, z, d));
        }

        /** Like a blob but bigger-cored and softer, with faint bands across it (tilted layers). */
        private double sheet(double x, double z, double dx, double dz, double u, double core) {
            double d = warpedDistance(x, z, dx, dz, 1.4);
            double value = fall(d, 0.45, core);
            double band = 0.9 + 0.1 * Math.sin(2 * Math.PI * u / 7 + 1.5 * Noise.perlin(seed + 21, x / 10, z / 10));
            return Math.max(value * band, streak(x, z, d));
        }

        /** Several thin strands, roughly parallel and offset along their length (en échelon). */
        private double veins(double u, double v, double core) {
            double best = 0;
            SplittableRandom r = new SplittableRandom(seed);
            for (int i = 0; i < strands; i++) {
                double across = (i - (strands - 1) / 2.0) * spacing + (r.nextDouble() - 0.5) * spacing * 0.5;
                double along = (r.nextDouble() - 0.5) * a * 0.6;
                double length = a * (0.6 + 0.4 * r.nextDouble());
                best = Math.max(best, strand(u, v, along, across, length, b, 1.5, 7, core, seed + 31L * i));
            }
            return best;
        }

        /**
         * One strand centred at (along, across) in deposit coordinates: half-length len, half-width
         * w, bending sideways by up to bend chunks over about wave chunks. Rich along its middle,
         * tapering at the ends, with a thin low-grade tail beyond each end.
         */
        private static double strand(double u, double v, double along, double across, double len, double w,
                                     double bend, double wave, double core, long s) {
            double t = (u - along) / len;
            if (Math.abs(t) > 1.5) return 0;
            double centre = across + bend * Noise.perlin(s + 1, u / wave, 0.5);
            double width = w * (0.7 + 0.6 * (0.5 + 0.5 * Noise.perlin(s + 9, u / 6, 1.5)));
            double q = Math.abs(v - centre) / width;
            double end = Math.abs(t) < 0.7 ? 1 : Math.max(0, 1 - (Math.abs(t) - 0.7) / 0.3);
            double value = q < 0.5 ? core : q < 1 ? core * (1 - smooth((q - 0.5) / 0.5)) : 0;
            value *= end;
            if (Math.abs(t) >= 1 && q < 0.6) value = Math.max(value, 0.12 * (1.5 - Math.abs(t)) / 0.5);
            return value;
        }

        /** Distance from the centre in units of the outline (1 = edge), with the outline bent into lobes. */
        private double warpedDistance(double x, double z, double dx, double dz, double warp) {
            double scale = Math.max(2, b);
            double wx = dx + WARP * warp * 2 * a * Noise.fbm(seed, x / scale, z / scale);
            double wz = dz + WARP * warp * 2 * a * Noise.fbm(seed + 3, x / scale, z / scale);
            double u = wx * cos + wz * sin, v = -wx * sin + wz * cos;
            double d = Math.sqrt((u / a) * (u / a) + (v / b) * (v / b));
            return d * (1 + 0.35 * WARP * Noise.perlin(seed + 5, x / 2.5, z / 2.5));
        }

        /** Flat core out to coreEnd, then a smooth fall to 0 at 1. */
        private static double fall(double d, double coreEnd, double core) {
            if (d < coreEnd) return core;
            if (d >= 1) return 0;
            return core * (1 - smooth((d - coreEnd) / (1 - coreEnd)));
        }

        /** Thin low-grade streaks running out from the edge. */
        private double streak(double x, double z, double d) {
            if (d >= STREAK_REACH) return 0;
            double sx = x + 4 * Noise.perlin(seed + 17, x / 9, z / 9), sz = z + 4 * Noise.perlin(seed + 19, x / 9, z / 9);
            double r = (Noise.ridged(seed + 13, sx / 11, sz / 11) - 0.9) / 0.1;
            if (r <= 0) return 0;
            return (0.05 + 0.10 * Math.min(1, r)) * Math.min(1, (STREAK_REACH - d) / (STREAK_REACH - 1));
        }

        private static double smooth(double t) {
            return t * t * (3 - 2 * t);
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
    /** Per chunk and followed tag list: whether the chunk or a neighbour has one of the tags. */
    private final Map<String, Boolean> near = new LinkedHashMap<>(1024, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> e) {
            return size() > 262144;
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
        // Families tied to biomes (rivers, swamps) search harder for a spot that qualifies.
        int attempts = n * (f.only().isEmpty() && f.follow().isEmpty() ? 3 : 24);
        List<Deposit> out = new ArrayList<>();
        for (int attempt = 0; attempt < attempts && out.size() < n; attempt++) {
            double cx = rx * REGION + r.nextDouble() * REGION, cz = rz * REGION + r.nextDouble() * REGION;
            double area = f.size()[0] + r.nextDouble() * (f.size()[1] - f.size()[0]);
            double angle = r.nextDouble() * Math.PI, shapeRoll = r.nextDouble(), shapeRoll2 = r.nextDouble();
            long noiseSeed = r.nextLong();
            double accept = r.nextDouble();
            double w = f.weight(biomes.tagsAt((int) Math.floor(cx * 16 + 8), (int) Math.floor(cz * 16 + 8)));
            if (accept >= w / maxW) continue;
            if (!f.follow().isEmpty() && !near(f, (int) Math.floor(cx), (int) Math.floor(cz))) continue;
            out.add(shape(f, cx, cz, area, angle, shapeRoll, shapeRoll2, noiseSeed));
        }
        return out;
    }

    /** Sizes a deposit so its area comes out about the same whatever its shape. */
    private static Deposit shape(Family f, double cx, double cz, double area, double angle, double roll, double roll2, long s) {
        double cos = Math.cos(angle), sin = Math.sin(angle);
        return switch (f.shape()) {
            case BLOB, SHEET -> {
                double stretch = f.shape() == Family.Shape.SHEET ? 1 + 0.6 * roll : 1 + roll;
                double base = Math.sqrt(area / Math.PI);
                yield new Deposit(f, cx, cz, base * Math.sqrt(stretch), base / Math.sqrt(stretch), cos, sin, s, 1, 0);
            }
            case BELT -> {
                double aspect = 6 + 4 * roll;
                double b = Math.sqrt(area / (3.2 * aspect));
                double a = Math.min(MAX_BELT, aspect * b);
                yield new Deposit(f, cx, cz, a, area / (3.2 * a), cos, sin, s, 1, 0);
            }
            case VEINS -> {
                // Strands at most MAX_STRAND long (so a deposit stays within reach of its region);
                // a big deposit gets more strands, then thicker ones.
                // Small deposits get fewer strands rather than stubby ones (at least MIN_STRAND long).
                double b = 0.75;
                int strands = Math.max(2, Math.min(2 + (int) (roll * 4), (int) (area / (MIN_STRAND * 2.8 * b))));
                double a = area / (strands * 2.8 * b);
                if (a > MAX_STRAND) {
                    strands = Math.min(7, (int) Math.ceil(area / (MAX_STRAND * 2.8 * b)));
                    a = area / (strands * 2.8 * b);
                    if (a > MAX_STRAND) {
                        b = area / (strands * 2.8 * MAX_STRAND);
                        a = MAX_STRAND;
                    }
                }
                yield new Deposit(f, cx, cz, a, b, cos, sin, s, strands, 2 + 2 * roll2);
            }
        };
    }

    /** Whether chunk cx, cz or one beside it is in one of the family's followed biomes. */
    private synchronized boolean near(Family f, int cx, int cz) {
        String key = cx + "," + cz + "," + f.follow();
        Boolean known = near.get(key);
        if (known != null) return known;
        boolean hit = false;
        int[][] around = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        for (int[] o : around) {
            java.util.Set<String> tags = biomes.tagsAt((cx + o[0]) * 16 + 8, (cz + o[1]) * 16 + 8);
            if (f.follow().stream().anyMatch(tags::contains)) {
                hit = true;
                break;
            }
        }
        near.put(key, hit);
        return hit;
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
        // Families that hug a biome (placers on rivers) end where it does.
        if (best > 0 && !f.follow().isEmpty() && !near(f, cx, cz)) return 0;
        return best;
    }
}
