package dev.concord.settlement;

import dev.concord.block.ControllerBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Which cell a marking-tool click picks as a box corner. Blocks that are part of the structure's
 * space are picked themselves: furniture and controllers for a room (beds, chests, workstations),
 * farmland for a farm (clicking a crop picks the farmland under it). Anything else, like a wall or
 * the floor, picks the space in front of the face clicked. Used on both sides, so the preview
 * matches what the server does.
 */
public final class MarkTarget {
    private MarkTarget() {
    }

    public static BlockPos corner(Level level, BlockPos controller, BlockPos clicked, Direction face) {
        BlockState st = level.getBlockState(clicked);
        if (Farms.isFarm(level, controller)) {
            if (Farms.isPlot(level, clicked)) return clicked.immutable();
            if (Farms.isPlot(level, clicked.below()) && st.getCollisionShape(level, clicked).isEmpty()) return clicked.below().immutable();
            return clicked.relative(face);
        }
        if (Forests.isLodge(level, controller)) {
            if (Forests.isGround(st)) return clicked.immutable();
            if (Forests.isGround(level.getBlockState(clicked.below())) && st.getCollisionShape(level, clicked).isEmpty()) return clicked.below().immutable();
            return clicked.relative(face);
        }
        if (st.getBlock() instanceof ControllerBlock || RoomCheck.isFurniture(level, clicked, st)) return clicked.immutable();
        return clicked.relative(face);
    }
}
