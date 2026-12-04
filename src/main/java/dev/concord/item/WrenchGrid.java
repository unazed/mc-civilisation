package dev.concord.item;

import dev.concord.sim.Grid3;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Which side of a block the wrench means, from where on a face it points: the middle of the face is
 * that face, the strip along an edge is the side that way, a corner is the side behind (sim/Grid3
 * has the sums). So every side can be reached from any face.
 */
public final class WrenchGrid {
    private WrenchGrid() {
    }

    /** The side picked by a hit on a face; the hit is measured from the block's low corner. */
    public static Direction side(Direction face, Vec3 hit) {
        return Direction.from3DDataValue(Grid3.side(face.get3DDataValue(), hit.x, hit.y, hit.z));
    }

    /** The side picked by a hit on a block at pos. */
    public static Direction side(BlockPos pos, Direction face, Vec3 location) {
        return side(face, location.subtract(pos.getX(), pos.getY(), pos.getZ()));
    }

    public static Direction side(BlockHitResult hit) {
        return side(hit.getBlockPos(), hit.getDirection(), hit.getLocation());
    }

    /** The cell of a face's grid a hit is in (0 to 8, as Grid3 numbers them); the hit is measured from the block's low corner. */
    public static int cell(Direction face, Vec3 hit) {
        return Grid3.cell(face.get3DDataValue(), hit.x, hit.y, hit.z);
    }

    /** The side a cell of a face picks. */
    public static Direction side(Direction face, int cell) {
        return Direction.from3DDataValue(Grid3.side(face.get3DDataValue(), cell));
    }

    /** The cells of a face that pick a side: one, or all four corners for the side opposite the face. */
    public static int[] cells(Direction face, Direction side) {
        return Grid3.cells(face.get3DDataValue(), side.get3DDataValue());
    }
}
