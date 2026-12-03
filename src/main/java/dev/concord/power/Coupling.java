package dev.concord.power;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block between two axles that can come apart: a clutch or a freewheel. It belongs to its input
 * side (the block it was placed against); the far axle is joined only while it's locked. {@link Power}
 * decides each tick whether it locks or lets go: a freewheel lets go when its output would drive its
 * input and locks when the input catches up; a clutch slips (a friction torque across, both sides
 * apart) when it's engaged at different speeds or carries more than its capacity, and locks when the
 * speeds meet.
 */
public interface Coupling {
    Direction input(BlockState state);

    /** Whether it can lock at all now (a clutch that's let go can't). */
    boolean active(BlockState state);

    /** Whether the far axle is joined now. */
    boolean joined(BlockState state);

    /** The state locked or not. */
    BlockState join(BlockState state, boolean on);

    /** The friction torque it slips at (N·m); 0 for a freewheel, which just lets go. */
    double capacity();

    /** Only the input drives the output (a freewheel). */
    default boolean oneWay() {
        return capacity() <= 0;
    }
}
