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
        RoomScanner.Result r = anywhere(level, controller, maxVolume);
        return r.ok() ? inClaim(level, controller, r) : r;
    }

    /**
     * An enclosed room is only a structure's while all of it, walls included, is on the claim its
     * controller is in (so nothing outside the claim's protection can open it up): else OUTSIDE_CLAIM.
     * A Town Hall not yet founded goes by the claim founding would make; a controller on no claim isn't checked.
     */
    static RoomScanner.Result inClaim(Level level, BlockPos controller, RoomScanner.Result r) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl)) return r;
        java.util.function.LongPredicate claimed = claim(sl, controller);
        if (claimed == null) return r;
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (long c : r.cells()) {
            int x = RoomScanner.unpackX(c), z = RoomScanner.unpackZ(c);
            // A cell on a chunk's edge has its wall in the next chunk.
            int x0 = (x - 1) >> 4, x1 = (x + 1) >> 4, z0 = (z - 1) >> 4, z1 = (z + 1) >> 4;
            for (int cx = x0; cx <= x1; cx++) {
                for (int cz = z0; cz <= z1; cz++) {
                    long chunk = net.minecraft.world.level.ChunkPos.asLong(cx, cz);
                    if (seen.add(chunk) && !claimed.test(chunk)) {
                        return new RoomScanner.Result(RoomScanner.Outcome.OUTSIDE_CLAIM, r.volume(), r.doors(), r.cells());
                    }
                }
            }
        }
        return r;
    }

    /** Whether a chunk is on the claim a controller is in, or null when it's on none. */
    public static java.util.function.LongPredicate claim(net.minecraft.server.level.ServerLevel level, BlockPos controller) {
        dev.concord.data.ConcordData data = dev.concord.data.ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var owner = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(controller));
        if (owner.isPresent()) {
            var id = owner.get().id();
            return chunk -> data.claimOwner(dim, chunk).filter(o -> o.id().equals(id)).isPresent();
        }
        if (level.getBlockState(controller).getBlock() instanceof dev.concord.block.TownHallBlock) {
            java.util.Set<Long> start = new java.util.HashSet<>();
            for (long c : SettlementService.startingClaim(controller)) start.add(c);
            return start::contains;
        }
        return null;
    }

    /** {@link #around} without the claim: for what only needs the room (heat). */
    public static RoomScanner.Result anywhere(Level level, BlockPos controller, int maxVolume) {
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
            case OUTSIDE_CLAIM -> 4;
            case ENCLOSED -> 5;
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
