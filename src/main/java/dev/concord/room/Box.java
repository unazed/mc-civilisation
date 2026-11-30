package dev.concord.room;

import java.util.List;

/** An axis-aligned box of whole blocks, both corners inclusive. Plain Java, unit tested. */
public record Box(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {

    public static Box of(int x1, int y1, int z1, int x2, int y2, int z2) {
        return new Box(Math.min(x1, x2), Math.min(y1, y2), Math.min(z1, z2),
                Math.max(x1, x2), Math.max(y1, y2), Math.max(z1, z2));
    }

    public int sizeX() {
        return maxX - minX + 1;
    }

    public int sizeY() {
        return maxY - minY + 1;
    }

    public int sizeZ() {
        return maxZ - minZ + 1;
    }

    public long volume() {
        return (long) sizeX() * sizeY() * sizeZ();
    }

    public int longestSide() {
        return Math.max(sizeX(), Math.max(sizeY(), sizeZ()));
    }

    public boolean contains(int x, int y, int z) {
        return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
    }

    /** Shares at least one block. */
    public boolean overlaps(Box o) {
        return minX <= o.maxX && maxX >= o.minX && minY <= o.maxY && maxY >= o.minY && minZ <= o.maxZ && maxZ >= o.minZ;
    }

    /** Overlaps, or shares a face (touching along an edge or corner only doesn't count). */
    public boolean overlapsOrTouches(Box o) {
        int gx = gap(minX, maxX, o.minX, o.maxX);
        int gy = gap(minY, maxY, o.minY, o.maxY);
        int gz = gap(minZ, maxZ, o.minZ, o.maxZ);
        if (gx > 1 || gy > 1 || gz > 1) {
            return false;
        }
        // Touching means adjacent along exactly one axis and overlapping on the other two.
        return (gx + gy + gz) <= 1;
    }

    /** 0 if ranges overlap, 1 if they're adjacent, more if there's space between. */
    private static int gap(int aMin, int aMax, int bMin, int bMax) {
        if (aMax < bMin) return bMin - aMax;
        if (bMax < aMin) return aMin - bMax;
        return 0;
    }

    /** Box grown by n blocks in every direction. */
    public Box grow(int n) {
        return new Box(minX - n, minY - n, minZ - n, maxX + n, maxY + n, maxZ + n);
    }

    /** Number of blocks covered by the union of boxes (overlaps counted once). */
    public static long unionVolume(List<Box> boxes) {
        if (boxes.isEmpty()) return 0;
        Box bounds = boxes.get(0);
        for (Box b : boxes) {
            bounds = new Box(Math.min(bounds.minX, b.minX), Math.min(bounds.minY, b.minY), Math.min(bounds.minZ, b.minZ),
                    Math.max(bounds.maxX, b.maxX), Math.max(bounds.maxY, b.maxY), Math.max(bounds.maxZ, b.maxZ));
        }
        long count = 0;
        for (int x = bounds.minX; x <= bounds.maxX; x++)
            for (int y = bounds.minY; y <= bounds.maxY; y++)
                for (int z = bounds.minZ; z <= bounds.maxZ; z++)
                    for (Box b : boxes)
                        if (b.contains(x, y, z)) {
                            count++;
                            break;
                        }
        return count;
    }

    /**
     * Distance along a ray (direction need not be normalised; t is in units of it) at which it
     * enters this box's block space [min, max + 1], or -1 if it misses. 0 if it starts inside.
     */
    public double rayEntry(double ox, double oy, double oz, double dx, double dy, double dz) {
        double[] o = {ox, oy, oz}, d = {dx, dy, dz};
        double[] lo = {minX, minY, minZ}, hi = {maxX + 1, maxY + 1, maxZ + 1};
        double tNear = 0, tFar = Double.POSITIVE_INFINITY;
        for (int i = 0; i < 3; i++) {
            if (Math.abs(d[i]) < 1e-12) {
                if (o[i] < lo[i] || o[i] > hi[i]) return -1;
                continue;
            }
            double t1 = (lo[i] - o[i]) / d[i], t2 = (hi[i] - o[i]) / d[i];
            tNear = Math.max(tNear, Math.min(t1, t2));
            tFar = Math.min(tFar, Math.max(t1, t2));
            if (tNear > tFar) return -1;
        }
        return tNear;
    }

    /**
     * Index of the box a ray points at within range, or -1. Boxes the ray starts inside only
     * count if it hits nothing else, so you can stand in one box and still pick its neighbour.
     */
    public static int pointed(List<Box> boxes, double ox, double oy, double oz,
                              double dx, double dy, double dz, double range) {
        int best = -1, inside = -1;
        double bestT = Double.POSITIVE_INFINITY;
        long insideVol = Long.MAX_VALUE;
        for (int i = 0; i < boxes.size(); i++) {
            double t = boxes.get(i).rayEntry(ox, oy, oz, dx, dy, dz);
            if (t < 0 || t > range) continue;
            if (t == 0) {
                if (boxes.get(i).volume() < insideVol) {
                    insideVol = boxes.get(i).volume();
                    inside = i;
                }
            } else if (t < bestT) {
                bestT = t;
                best = i;
            }
        }
        return best >= 0 ? best : inside;
    }
}
