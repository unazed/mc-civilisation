package dev.concord.power;

import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/**
 * A block that's a part of a rotational network: what turns in it (its axis, or none for a
 * gearbox), which faces an axle comes out of, whether it's a cogwheel, and its numbers for the
 * model. Placing, breaking, loading or unloading one tells {@link Power} to rebuild around it.
 */
public abstract class KineticBlock extends Block implements EntityBlock {
    public enum Gear { NONE, SMALL, LARGE }

    protected KineticBlock(Properties properties) {
        super(properties);
    }

    /** The axis its turning part turns on (its speed is about that axis' positive direction), or null. */
    public abstract Direction.Axis axis(BlockState state);

    /** Whether an axle comes out of this face. */
    public abstract boolean axle(BlockState state, Direction face);

    public Gear gear() {
        return Gear.NONE;
    }

    /** Its part in the model: inertia, rating, drive, drag and friction. */
    public abstract Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state);

    /** Whether it's drawn turning (by the block entity renderer) rather than as a still model. */
    public boolean turns() {
        return true;
    }

    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return turns() ? RenderShape.ENTITYBLOCK_ANIMATED : RenderShape.MODEL;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new KineticBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) Power.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        if (!now.is(state.getBlock())) Power.changed(level, pos);
    }

    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;
    }
}
