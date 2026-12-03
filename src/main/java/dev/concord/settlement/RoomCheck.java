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
     * Tries every open face of the controller and returns the largest enclosed room found, so a
     * controller can sit in a wall with only one face inside, and one in a corner by a small sealed
     * gap (beside a door) takes the room it's in rather than the gap. A face whose start is in a room
     * already found isn't scanned again. If none is enclosed, returns the most informative failure.
     */
    public static RoomScanner.Result around(Level level, BlockPos controller, int maxVolume) {
        RoomScanner.CellQuery query = (x, y, z) -> cellAt(level, new BlockPos(x, y, z));
        RoomScanner.Result best = new RoomScanner.Result(RoomScanner.Outcome.NO_SPACE, 0, 0), room = null;
        for (Direction d : Direction.values()) {
            BlockPos start = controller.relative(d);
            if (room != null && room.cells().contains(RoomScanner.pack(start.getX(), start.getY(), start.getZ()))) continue;
            RoomScanner.Result r = RoomScanner.scan(query, start.getX(), start.getY(), start.getZ(), maxVolume);
            if (r.ok()) {
                if (room == null || r.volume() > room.volume()) room = r;
                continue;
            }
            if (rank(r.outcome()) > rank(best.outcome())) {
                best = r;
            }
        }
        return room != null ? room : best;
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
        // Anything a mob can't walk through counts as wall: full blocks, glass, fences, panes. Not
        // kinetic parts (the owner's rule): power only crosses a wall through a wall bearing, so a
        // shaft or cog in a wall is a gap and a shaft across the floor doesn't cut a room in two.
        boolean kinetic = state.getBlock() instanceof dev.concord.power.KineticBlock k && !k.seals();
        if (!kinetic && !state.getCollisionShape(level, pos).isEmpty()) {
            return Cell.WALL;
        }
        // At or above the highest solid block in this column means outdoors, not a big cave.
        return pos.getY() >= level.getHeight(Heightmap.Types.MOTION_BLOCKING, pos.getX(), pos.getZ()) ? Cell.SKY : Cell.OPEN;
    }

    /**
     * A structure's space: the room's open cells plus the furniture in it (beds, chests, anything
     * with a block entity or that isn't a full block, and controllers). Walls, floors and ceilings
     * of plain full blocks aren't part of it. Working boundaries are drawn from this, so a bed or a
     * chest sits inside the outline instead of carving a hole in it.
     */
    public static java.util.Set<Long> space(Level level, RoomScanner.Result room) {
        if (!room.ok()) return java.util.Set.of();
        java.util.Set<Long> out = new java.util.HashSet<>(room.cells());
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (long c : dev.concord.room.RoomBoxes.lining(room.cells())) {
            p.set(dev.concord.room.RoomScanner.unpackX(c), dev.concord.room.RoomScanner.unpackY(c), dev.concord.room.RoomScanner.unpackZ(c));
            if (isFurniture(level, p, level.getBlockState(p))) out.add(c);
        }
        return out;
    }

    public static boolean isFurniture(Level level, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getBlock() instanceof DoorBlock) return false;
        if (state.getBlock() instanceof dev.concord.block.ControllerBlock || level.getBlockEntity(pos) != null) return true;
        if (building(state)) return false;
        return !net.minecraft.world.level.block.Block.isShapeFullBlock(state.getCollisionShape(level, pos));
    }

    /** Shapes walls are built from, which aren't furniture though they aren't full blocks: stairs, slabs, walls, fences, gates, panes and bars. */
    private static boolean building(BlockState state) {
        var b = state.getBlock();
        return b instanceof net.minecraft.world.level.block.StairBlock || b instanceof net.minecraft.world.level.block.SlabBlock
                || b instanceof net.minecraft.world.level.block.WallBlock || b instanceof net.minecraft.world.level.block.FenceBlock
                || b instanceof net.minecraft.world.level.block.FenceGateBlock || b instanceof net.minecraft.world.level.block.IronBarsBlock;
    }
}
