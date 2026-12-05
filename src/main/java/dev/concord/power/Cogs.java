package dev.concord.power;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Where kinetic parts fit. A large cogwheel fills the 3 × 3 in its plane: nothing kinetic may stand
 * there but small cogwheels on its axis at the corners (which mesh with it). Shafts and cogwheels
 * placed against a shaft or cogwheel beside its axle take its axis, so a cogwheel set down next to
 * another lies in the same plane.
 */
public final class Cogs {
    private Cogs() {
    }

    /** A step of (a, c) in the plane square to axis. */
    public static BlockPos offset(BlockPos p, Direction.Axis axis, int a, int c) {
        return switch (axis) {
            case X -> p.offset(0, a, c);
            case Y -> p.offset(a, 0, c);
            case Z -> p.offset(a, c, 0);
        };
    }

    /** The axis a shaft or cogwheel placed here takes: the part it's set against, unless set on its axle's end. */
    public static Direction.Axis axisFor(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        BlockPos against = context.getClickedPos().relative(face.getOpposite());
        BlockState s = context.getLevel().getBlockState(against);
        if (s.getBlock() instanceof ShaftBlock b) {
            Direction.Axis a = b.axis(s);
            if (a != face.getAxis()) return a;
        }
        return face.getAxis();
    }

    /** Whether a part in this state at pos would overlap a large cogwheel (its own, if it's one, or one beside it). */
    public static boolean blocked(BlockGetter level, BlockPos pos, KineticBlock block, BlockState state) {
        Direction.Axis axis = block.axis(state);
        KineticBlock.Gear gear = block.gear();
        if (block.wide()) {
            for (int a = -1; a <= 1; a++) {
                for (int c = -1; c <= 1; c++) {
                    if (a == 0 && c == 0) continue;
                    BlockState s = level.getBlockState(offset(pos, axis, a, c));
                    if (!(s.getBlock() instanceof KineticBlock k)) continue;
                    boolean meshes = gear == KineticBlock.Gear.LARGE && k.gear() == KineticBlock.Gear.SMALL && k.axis(s) == axis && a != 0 && c != 0;
                    if (!meshes) return true;
                }
            }
        }
        for (BlockPos q : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
            if (q.equals(pos)) continue;
            BlockState s = level.getBlockState(q);
            if (!(s.getBlock() instanceof KineticBlock k) || !k.wide()) continue;
            Direction.Axis la = k.axis(s);
            int along = switch (la) {
                case X -> pos.getX() - q.getX();
                case Y -> pos.getY() - q.getY();
                case Z -> pos.getZ() - q.getZ();
            };
            if (along != 0) continue; // not in its plane
            int off = Math.abs(pos.getX() - q.getX()) + Math.abs(pos.getY() - q.getY()) + Math.abs(pos.getZ() - q.getZ());
            boolean meshes = gear == KineticBlock.Gear.SMALL && k.gear() == KineticBlock.Gear.LARGE && axis == la && off == 2;
            if (!meshes) return true;
        }
        return false;
    }
}
