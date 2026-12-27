package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;

/**
 * A piston pump (liquids slice 4b): a pipe into its inlet (the face opposite its outlet), a pipe out of
 * its outlet, a shaft through its sides. Each turn moves half a litre whatever it pushes against, the
 * shaft paying the pressure it makes; it pulls water up about 7 m on its inlet side at most.
 */
public class PumpBlock extends dev.concord.power.KineticBlock implements Wrenchable {
    public static final MapCodec<PumpBlock> CODEC = simpleCodec(PumpBlock::new);
    /** Its outlet. */
    public static final DirectionProperty FACING = BlockStateProperties.FACING;
    /** Its shaft, across the outlet's line. */
    public static final EnumProperty<Direction.Axis> SHAFT = BlockStateProperties.HORIZONTAL_AXIS;
    /** Its body (kg·m²), rating (N·m) and friction idle (N·m); pumping takes more. */
    public static final double INERTIA = 3, RATING = 150, IDLE = 1;

    public PumpBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.UP).setValue(SHAFT, Direction.Axis.X));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, SHAFT);
    }

    /** Its outlet faces whoever sets it down (looking down on it, it pumps up); its shaft runs across. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction out = context.getNearestLookingDirection().getOpposite();
        Direction.Axis look = context.getHorizontalDirection().getAxis();
        Direction.Axis shaft = out.getAxis() == Direction.Axis.Y ? look : out.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        return defaultBlockState().setValue(FACING, out).setValue(SHAFT, shaft);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        Direction.Axis a = state.getValue(SHAFT);
        if (rotation == Rotation.CLOCKWISE_90 || rotation == Rotation.COUNTERCLOCKWISE_90) a = a == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING))).setValue(SHAFT, a);
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
    }

    /** The wrench: its outlet turns to the side picked (its inlet opposite, its shaft across). */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, net.minecraft.world.entity.player.Player player) {
        if (state.getValue(FACING) == side) return true;
        Direction.Axis shaft = side.getAxis() == Direction.Axis.Y ? state.getValue(SHAFT) : side.getAxis() == Direction.Axis.X ? Direction.Axis.Z : Direction.Axis.X;
        level.setBlock(pos, state.setValue(FACING, side).setValue(SHAFT, shaft), 3);
        dev.concord.power.Power.changed(level, pos);
        dev.concord.liquid.Liquids.changed(level, pos);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    public static Direction outlet(BlockState state) {
        return state.getValue(FACING);
    }

    public static Direction inlet(BlockState state) {
        return state.getValue(FACING).getOpposite();
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(SHAFT);
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(SHAFT);
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public boolean seals() {
        return true;
    }

    @Override
    public dev.concord.sim.kinetics.Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        double pumping = level.getBlockEntity(pos) instanceof PumpBlockEntity p ? p.charge() : 0;
        return new dev.concord.sim.kinetics.Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, IDLE + pumping);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moving) {
        super.onPlace(state, level, pos, old, moving);
        if (!old.is(this) || old.getValue(FACING) != state.getValue(FACING)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        super.onRemove(state, level, pos, now, moving);
        if (!now.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    public <T extends net.minecraft.world.level.block.entity.BlockEntity> net.minecraft.world.level.block.entity.BlockEntityTicker<T> getTicker(
            Level level, BlockState state, net.minecraft.world.level.block.entity.BlockEntityType<T> type) {
        if (level.isClientSide || type != dev.concord.ConcordRegistry.PUMP_ENTITY.get()) return null;
        return (l, p, s, be) -> ((PumpBlockEntity) be).serverTick();
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PumpBlockEntity(pos, state);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(RATING, INERTIA, IDLE).num(Card.Fact.PER_TURN, dev.concord.sim.flows.Pumping.DISPLACEMENT * 1000).num(Card.Fact.LIFTS, dev.concord.sim.flows.Pumping.LIFT_FULL)
                .num(Card.Fact.RELIEF, dev.concord.sim.flows.Pumping.RELIEF / 1000).words(Card.Fact.BY, "shaft");
    }
}
