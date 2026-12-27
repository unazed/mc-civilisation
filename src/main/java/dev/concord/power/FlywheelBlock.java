package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A cast-iron flywheel (steam slice 5): 3 m across, filling the 3 × 3 in its plane as a large
 * cogwheel does, but with no teeth: it meshes with nothing. Heavy (its rim about 1.2 t at 1.3 m),
 * so whatever it's on spins up slowly and rides through a steam engine's dead centres and a sudden
 * load. An engine's flywheel stands at either end of its row of beds.
 */
public class FlywheelBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final MapCodec<FlywheelBlock> CODEC = simpleCodec(FlywheelBlock::new);
    public static final double INERTIA = 800, RATING = 8000, FRICTION = 4;

    public FlywheelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction face = context.getClickedFace();
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(face.getOpposite()));
        Direction.Axis axis = face.getAxis();
        if (against.getBlock() instanceof KineticBlock k && k.axis(against) != null) axis = k.axis(against);
        BlockState s = defaultBlockState().setValue(AXIS, axis);
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(AXIS);
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(AXIS);
    }

    @Override
    public boolean wide() {
        return true;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(state.getBlock())) dev.concord.steam.Engines.changed(level);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        if (!now.is(state.getBlock())) dev.concord.steam.Engines.changed(level);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(AXIS)) {
            case X -> box(4, 0, 0, 12, 16, 16);
            case Y -> box(0, 4, 0, 16, 12, 16);
            case Z -> box(0, 0, 4, 16, 16, 12);
        };
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(RATING, INERTIA, FRICTION).words(Card.Fact.SIZE, "three_square");
    }
}
