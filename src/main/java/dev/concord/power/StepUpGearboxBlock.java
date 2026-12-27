package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;

/**
 * A step-up gearbox (2:1): a shaft into one end, out of the other twice as fast at half the torque,
 * turning the same way (a layshaft inside, two meshes). A large and a small cogwheel's ratio without
 * their 3 × 3. Placed, its slow end faces what it's set against and its fast end away; the wrench on
 * an end makes that end the fast one. The joinery tier's is half as strong again and smoother.
 */
public class StepUpGearboxBlock extends KineticBlock implements dev.concord.block.Wrenchable {
    /** Its fast end. */
    public static final DirectionProperty FAST = DirectionProperty.create("fast");
    public static final MapCodec<StepUpGearboxBlock> CODEC = simpleCodec(StepUpGearboxBlock::new);
    /** How much faster its fast end turns. */
    public static final double RATIO = 2;

    private final Tier tier;
    private final double inertia, rating, friction;

    public StepUpGearboxBlock(Properties properties) {
        this(properties, Tier.PLAIN);
    }

    public StepUpGearboxBlock(Properties properties, Tier tier) {
        super(properties);
        this.tier = tier;
        boolean j = tier == Tier.JOINERY;
        inertia = j ? 3 : 2.5;
        rating = j ? 1600 : 1000; // at its slow end
        friction = j ? 4.5 : 6;
        registerDefaultState(stateDefinition.any().setValue(FAST, Direction.NORTH));
    }

    @Override
    public Tier tier() {
        return tier;
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FAST);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState().setValue(FAST, context.getClickedFace());
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    /** It turns about its ends' axis, its own speed the slow end's. */
    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(FAST).getAxis();
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return face.getAxis() == state.getValue(FAST).getAxis();
    }

    @Override
    public double axleSpeed(BlockState state, Direction face) {
        return face == state.getValue(FAST) ? RATIO : 1;
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), inertia, rating, 0, 0, friction);
    }

    /** The wrench on a face makes that end the fast one (on a side, it turns the box to that axis). */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (state.getValue(FAST) != side) {
            level.setBlock(pos, state.setValue(FAST, side), 3);
            Power.changed(level, pos);
        }
        player.displayClientMessage(Component.translatable("concord.power.fast_end", Component.translatable("concord.side." + side.getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FAST);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FAST, rotation.rotate(state.getValue(FAST)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(FAST, mirror.mirror(state.getValue(FAST)));
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(rating, inertia, friction).words(Card.Fact.SPEED, "twice").does(Card.Button.WRENCH, "fast_end");
    }
}
