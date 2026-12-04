package dev.concord.block;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/** A block the wrench works on. The side is the one the wrench's grid picked (item/WrenchGrid). */
public interface Wrenchable {
    /** Sneak-use (by +1) and sneak-hit (by −1): step what it has to step, a valve or a damper. True if it did something. Server side only. */
    default boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        return false;
    }

    /** Use: set a side, opening or shutting its connection there or turning it to face that way. True if it did something. Server side only. */
    default boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        return false;
    }

    /** The side the grid marks with an X (its output, the way it faces), or null for none. */
    default Direction marked(BlockState state) {
        return null;
    }

    /** Whether a side is open (connected or an open end), for the grid to show; null: it has no connections to show. */
    default Boolean open(BlockState state, Direction side) {
        return null;
    }
}
