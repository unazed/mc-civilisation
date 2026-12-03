package dev.concord.power;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;

/**
 * A wheel's shape: a ring of radius R round its hub, in the plane square to its axis. A cell is on
 * the ring when its distance from the hub rounds to R; inside it is the wheel's open middle.
 * Radius 1 to 16: 3 to 33 blocks across (a limit for chunk loading and scans, not balance: the hub's rating is that).
 */
public final class Wheel {
    public static final int MIN = 1, MAX = 16;

    private Wheel() {
    }

    public static boolean onRing(int a, int c, int r) {
        return Math.abs(Math.sqrt(a * a + c * c) - r) < 0.5;
    }

    public static boolean inside(int a, int c, int r) {
        return Math.sqrt(a * a + c * c) < r - 0.5 && (a != 0 || c != 0);
    }

    /** The ring's cells as (a, c) steps in the plane. */
    public static List<int[]> ring(int r) {
        List<int[]> out = new ArrayList<>();
        for (int a = -r; a <= r; a++) for (int c = -r; c <= r; c++) if (onRing(a, c, r)) out.add(new int[]{a, c});
        return out;
    }

    /** A block that stops a wheel turning through its cell (anything with a collision shape). */
    public static boolean solid(BlockGetter level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return !s.getCollisionShape(level, p).isEmpty();
    }

    /** The world position of a step (a, c) in the plane square to axis, the way Cogs counts them. */
    public static BlockPos at(BlockPos hub, Direction.Axis axis, int a, int c) {
        return Cogs.offset(hub, axis, a, c);
    }
}
