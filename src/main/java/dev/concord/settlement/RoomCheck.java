package dev.concord.settlement;

import dev.concord.room.RoomScanner;
import dev.concord.room.RoomScanner.Cell;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;

/** Runs the room scanner against real blocks around a controller. */
public final class RoomCheck {
    private RoomCheck() {
    }

    /**
     * Tries every open face of the controller and returns the first enclosed room found,
     * so a controller can sit in a wall with only one face inside. If none is enclosed,
     * returns the most informative failure.
     */
    public static RoomScanner.Result around(Level level, BlockPos controller, int maxVolume) {
        RoomScanner.CellQuery query = (x, y, z) -> cellAt(level, new BlockPos(x, y, z));
        RoomScanner.Result best = new RoomScanner.Result(RoomScanner.Outcome.NO_SPACE, 0, 0);
        for (Direction d : Direction.values()) {
            BlockPos start = controller.relative(d);
            RoomScanner.Result r = RoomScanner.scan(query, start.getX(), start.getY(), start.getZ(), maxVolume);
            if (r.ok()) {
                return r;
            }
            if (rank(r.outcome()) > rank(best.outcome())) {
                best = r;
            }
        }
        return best;
    }

    /** NO_DOOR means the walls were fine, so it's the most useful failure to report. */
    private static int rank(RoomScanner.Outcome o) {
        return switch (o) {
            case NO_SPACE -> 0;
            case LEAKS -> 1;
            case TOO_BIG -> 2;
            case NO_DOOR -> 3;
            case ENCLOSED -> 4;
        };
    }

    private static Cell cellAt(Level level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos)) {
            return Cell.VOID;
        }
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof DoorBlock) {
            return Cell.DOOR;
        }
        // Anything a mob can't walk through counts as wall: full blocks, glass, fences, panes.
        if (!state.getCollisionShape(level, pos).isEmpty()) {
            return Cell.WALL;
        }
        // At or above the highest solid block in this column means outdoors, not a big cave.
        return pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) ? Cell.SKY : Cell.OPEN;
    }
}
