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
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A wooden shaft, or a cogwheel on one: turns about its axis, with an axle out of both ends. Its
 * numbers (placeholders, SI): inertia, rating, friction; a cogwheel also meshes with its neighbours.
 * The joinery tier is the same part better made (a dark oak shaft bound with iron hoops, clasp-arm
 * wheels with cherry teeth): half as strong again, a little heavier, its teeth smoother.
 */
public class ShaftBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final MapCodec<ShaftBlock> CODEC = simpleCodec(p -> new ShaftBlock(p, Gear.NONE));

    private final Gear gear;
    private final Tier tier;
    private final double inertia, rating, friction;

    public ShaftBlock(Properties properties, Gear gear) {
        this(properties, gear, Tier.PLAIN);
    }

    public ShaftBlock(Properties properties, Gear gear, Tier tier) {
        super(properties);
        this.gear = gear;
        this.tier = tier;
        boolean j = tier == Tier.JOINERY;
        switch (gear) {
            case SMALL -> {
                inertia = j ? 1.2 : 1;
                rating = j ? 1200 : 800;
                friction = j ? 1.5 : 2;
            }
            case LARGE -> {
                inertia = j ? 7.2 : 6;
                rating = j ? 2400 : 1600;
                friction = j ? 2.5 : 3;
            }
            default -> {
                inertia = j ? 0.6 : 0.5;
                rating = j ? 1800 : 1200;
                friction = 1;
            }
        }
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.Y));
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
        BlockState s = defaultBlockState().setValue(AXIS, Cogs.axisFor(context));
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
    public Gear gear() {
        return gear;
    }

    @Override
    public Tier tier() {
        return tier;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return new Kinetics.Part(pos.asLong(), inertia, rating, 0, 0, friction);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        double r = gear == Gear.NONE ? 2 : 7;
        double lo = 8 - r, hi = 8 + r;
        return switch (state.getValue(AXIS)) {
            case X -> gear == Gear.NONE ? box(0, lo, lo, 16, hi, hi) : box(6, lo, lo, 10, hi, hi);
            case Y -> gear == Gear.NONE ? box(lo, 0, lo, hi, 16, hi) : box(lo, 6, lo, hi, 10, hi);
            case Z -> gear == Gear.NONE ? box(lo, lo, 0, hi, hi, 16) : box(lo, lo, 6, hi, hi, 10);
        };
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(rating, inertia, friction);
        if (gear == Gear.SMALL) card.words(Card.Fact.MESHES, "cog_small");
        if (gear == Gear.LARGE) card.words(Card.Fact.MESHES, "cog_large");
    }
}
