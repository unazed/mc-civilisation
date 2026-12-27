package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import dev.concord.sim.kinetics.Rope;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A take-up bearing: a bearing housing on a slide, its screw drawing a rope pulley's shaft back to
 * string the rope tighter. Mechanically a shaft. Set next to a rope pulley on its shaft, it says what
 * that pulley's rope is strung at ({@link Ropes#strung}): sneak-use tightens the screw a step,
 * sneak-hit slackens it. Tighter grips more, but loads the bearings and, under a heavy load, works
 * the rope past its limit, where it wears and in the end snaps.
 */
public class TakeUpBlock extends KineticBlock implements dev.concord.block.Wrenchable {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    /** The screw's setting: the rope strung at this many steps ({@link Rope#TAKE_UP_STEP} N each). */
    public static final IntegerProperty SCREW = IntegerProperty.create("screw", 1,
            (int) Math.round(Rope.TAKE_UP_MOST / Rope.TAKE_UP_STEP));
    public static final MapCodec<TakeUpBlock> CODEC = simpleCodec(TakeUpBlock::new);
    public static final double INERTIA = 0.4, RATING = 1600, FRICTION = 2;

    public TakeUpBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X)
                .setValue(SCREW, (int) Math.round(Rope.STRUNG / Rope.TAKE_UP_STEP)));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, SCREW);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(AXIS, Cogs.axisFor(context));
    }

    /** What it strings a rope at (N). */
    public static double tension(BlockState state) {
        return state.getValue(SCREW) * Rope.TAKE_UP_STEP;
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
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), INERTIA, RATING, 0, 0, FRICTION);
    }

    /** The housing is a still model; only the shaft through it is drawn turning. */
    @Override
    protected RenderShape getRenderShape(BlockState state) {
        return RenderShape.MODEL;
    }

    /** The wrench, sneaking: use tightens the screw a step, a hit slackens it. */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        int next = Math.max(1, Math.min(SCREW.getPossibleValues().size(), state.getValue(SCREW) + by));
        BlockState now = state.setValue(SCREW, next);
        if (next != state.getValue(SCREW)) {
            level.setBlock(pos, now, 3);
            if (level instanceof ServerLevel sl) Power.changed(sl, pos);
        }
        player.displayClientMessage(Component.translatable("concord.rope.take_up", Math.round(tension(now)),
                Math.round(Rope.capacity(PulleyBlock.RADIUS, tension(now)))), true);
        return true;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(AXIS)) {
            // The bed is the model's north side: the floor once turned to lie flat.
            case X -> box(0, 0, 1, 16, 15, 15);
            case Y -> box(1, 0, 0, 15, 16, 15);
            case Z -> box(1, 0, 0, 15, 15, 16);
        };
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(RATING, INERTIA, FRICTION).words(Card.Fact.NEEDS, "beside_pulley").range(Card.Fact.TENSION, Rope.TAKE_UP_LEAST, Rope.TAKE_UP_MOST)
                .num(Card.Fact.ROPE_WEARS, Rope.SAFE).does(Card.Button.SNEAK_WRENCH, "tension");
    }
}
