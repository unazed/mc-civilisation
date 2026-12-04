package dev.concord.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Rough ground for the terrain load test, the same for the same seed: two layers of value noise
 * (hills about 12 blocks across, bumps about 5), eased down to a flat pad round the Town Hall so
 * it can be walked to, with steps of two or more here and there (one way: down, not up). On top,
 * pits (one cell ringed by walls three high: no way out) and mesas (3 × 3, six high and sheer: too
 * far to drop). Heights are kept over the pad, never under it, so nothing digs toward the void.
 */
final class Terrain {
    private static final int PAD = 6, BLEND = 10, PITS = 4, MESAS = 3;

    /** The corner, absolute; the size along x and z; the Town Hall's cell, counted from the corner. */
    final int x0, z0, size, hx, hz;
    /** Each cell's ground over the pad's (0 is the house floor's level). */
    final int[][] top;
    final List<int[]> pits = new ArrayList<>(), mesas = new ArrayList<>();

    private Terrain(int x0, int z0, int size, int hx, int hz) {
        this.x0 = x0;
        this.z0 = z0;
        this.size = size;
        this.hx = hx;
        this.hz = hz;
        this.top = new int[size][size];
    }

    static Terrain of(long seed, int x0, int z0, int size, int hx, int hz) {
        Terrain t = new Terrain(x0, z0, size, hx, hz);
        Random r = new Random(seed);
        double[][] hills = lattice(r, size / 12 + 2), bumps = lattice(r, size / 5 + 2);
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            double h = 10 * sample(hills, x / 12.0, z / 12.0) + 4 * sample(bumps, x / 5.0, z / 5.0) - 4;
            double ease = Math.min(1, Math.max(0, (t.fromHall(x, z) - PAD) / (double) BLEND));
            t.top[x][z] = (int) Math.round(Math.max(0, h) * ease * ease * (3 - 2 * ease));
        }
        for (int i = 0, tries = 0; i < PITS + MESAS && tries < 500; tries++) {
            int x = 2 + r.nextInt(size - 4), z = 2 + r.nextInt(size - 4);
            if (t.fromHall(x, z) < PAD + BLEND - 2 || t.near(x, z)) continue;
            if (i < PITS) t.pit(x, z);
            else t.mesa(x, z);
            i++;
        }
        return t;
    }

    /** Cells from the Town Hall, the larger of the two ways. */
    int fromHall(int x, int z) {
        return Math.max(Math.abs(x - hx), Math.abs(z - hz));
    }

    private boolean near(int x, int z) {
        for (int[] f : pits) if (Math.max(Math.abs(f[0] - x), Math.abs(f[1] - z)) < 6) return true;
        for (int[] f : mesas) if (Math.max(Math.abs(f[0] - x), Math.abs(f[1] - z)) < 6) return true;
        return false;
    }

    private void pit(int x, int z) {
        int floor = top[x][z];
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx != 0 || dz != 0) top[x + dx][z + dz] = Math.max(top[x + dx][z + dz], floor + 3);
        }
        pits.add(new int[]{x, z});
    }

    private void mesa(int x, int z) {
        int high = 0;
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) high = Math.max(high, top[x + dx][z + dz]);
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) top[x + dx][z + dz] = high + 6;
        mesas.add(new int[]{x, z});
    }

    /** Sets it in the world: grass over three of dirt over stone, from a little under the pad, and clears the air over it. */
    void build(ServerLevel level, int floorY) {
        BlockState grass = Blocks.GRASS_BLOCK.defaultBlockState(), dirt = Blocks.DIRT.defaultBlockState(),
                stone = Blocks.STONE.defaultBlockState(), air = Blocks.AIR.defaultBlockState();
        int bottom = Math.max(level.getMinBuildHeight(), floorY - 3), ceiling = floorY + 20;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int x = 0; x < size; x++) for (int z = 0; z < size; z++) {
            int t = floorY + top[x][z];
            for (int y = bottom; y <= ceiling; y++) {
                BlockState b = y > t ? air : y == t ? grass : y > t - 3 ? dirt : stone;
                level.setBlock(p.set(x0 + x, y, z0 + z), b, 2);
            }
        }
    }

    /** Where to stand on a cell: the air over its ground. */
    BlockPos stand(int x, int z, int floorY) {
        return new BlockPos(x0 + x, floorY + top[x][z] + 1, z0 + z);
    }

    private static double[][] lattice(Random r, int n) {
        double[][] a = new double[n][n];
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) a[i][j] = r.nextDouble();
        return a;
    }

    /** Value noise: the lattice's four corners round (x, z), eased between. */
    private static double sample(double[][] a, double x, double z) {
        int i = (int) x, j = (int) z;
        double fx = x - i, fz = z - j;
        fx = fx * fx * (3 - 2 * fx);
        fz = fz * fz * (3 - 2 * fz);
        double near = a[i][j] + (a[i + 1][j] - a[i][j]) * fx, far = a[i][j + 1] + (a[i + 1][j + 1] - a[i][j + 1]) * fx;
        return near + (far - near) * fz;
    }
}
