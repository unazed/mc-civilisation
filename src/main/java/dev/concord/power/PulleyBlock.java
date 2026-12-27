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
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A rope pulley: a grooved wooden wheel on a shaft, with an axle out of both ends. Drive rope strings
 * a rope from one to another (use on one, then the other; sneak-use takes it down), so power crosses
 * a gap with nothing in between: see {@link Ropes}. The wrench turns it (not while it has a rope)
 * and, sneaking, tightens or slackens its rope. The end the rope was strung from owns
 * it, and is a {@link Coupling}: the rope joins the two pulleys while it grips (by their sizes: a
 * large pulley to a small one turns the small one twice as fast), and slips past what it can carry
 * ({@link Rope#capacity}), rubbing at that torque until the two run together again.
 */
public class PulleyBlock extends KineticBlock implements Coupling, dev.concord.block.Wrenchable {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    /** Which end of a rope it is, if any. */
    public static final EnumProperty<End> ROPE = EnumProperty.create("rope", End.class);
    /** The rope grips (rather than slipping); only the owning end's counts. */
    public static final BooleanProperty JOINED = BooleanProperty.create("joined");
    public static final MapCodec<PulleyBlock> CODEC = simpleCodec(PulleyBlock::new);
    /** Where the rope runs (m: in the groove, 6.5 px out), for either tier. */
    public static final double RADIUS = 6.5 / 16;
    /** The wheel (kg·m²: 25 kg of oak; joinery's dark oak, a fifth more), its rating (N·m: its arms and hub), its friction (N·m). */
    private final double inertia, rating, friction;
    private final Tier tier;

    public enum End implements StringRepresentable {
        NONE, OWNER, FAR;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    public PulleyBlock(Properties properties) {
        this(properties, Tier.PLAIN);
    }

    /** The joinery tier's: clasp arms and an iron-banded hub on the iron-bound shaft, half as strong again. */
    public PulleyBlock(Properties properties, Tier tier) {
        this(properties, tier, tier == Tier.JOINERY ? 3 : 2.5, tier == Tier.JOINERY ? 1800 : 1200, 1.5);
    }

    protected PulleyBlock(Properties properties, Tier tier, double inertia, double rating, double friction) {
        super(properties);
        this.tier = tier;
        this.inertia = inertia;
        this.rating = rating;
        this.friction = friction;
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X).setValue(ROPE, End.NONE).setValue(JOINED, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(AXIS, ROPE, JOINED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState s = defaultBlockState().setValue(AXIS, Cogs.axisFor(context));
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    /** Where its rope runs (m from the axis). */
    public double radius() {
        return RADIUS;
    }

    /** A pulley's rope radius (m), a small one's for anything else. */
    public static double radius(BlockState state) {
        return state.getBlock() instanceof PulleyBlock p ? p.radius() : RADIUS;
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
        // A strung rope pulls both strands on its bearing.
        double bearing = state.getValue(ROPE) == End.NONE ? 0 : Rope.bearing(Ropes.strung(level, pos));
        return new Kinetics.Part(pos.asLong(), inertia, rating, 0, 0, friction + bearing);
    }

    /** The end that owns its rope: it decides whether the rope grips. */
    public static boolean owning(BlockState state) {
        return state.getBlock() instanceof PulleyBlock && state.getValue(ROPE) == End.OWNER;
    }

    // ---- as a coupling (the owning end) ----

    @Override
    public Direction input(BlockState state) {
        return Direction.fromAxisAndDirection(state.getValue(AXIS), Direction.AxisDirection.NEGATIVE);
    }

    @Override
    public boolean active(BlockState state) {
        return state.getValue(ROPE) == End.OWNER;
    }

    @Override
    public boolean joined(BlockState state) {
        return state.getValue(JOINED);
    }

    @Override
    public BlockState join(BlockState state, boolean on) {
        return state.setValue(JOINED, on);
    }

    /** As strung by hand; Power asks {@link Ropes#strung} for the rope's own. */
    @Override
    public double capacity() {
        return Rope.capacity(radius(), Rope.STRUNG);
    }

    // ---- the wrench ----

    /** The wrench turns it as any block ({@link dev.concord.block.Turning}), but not with a rope on it. */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (state.getValue(ROPE) == End.NONE) return false;
        player.displayClientMessage(Component.translatable("concord.rope.turn_strung").withStyle(net.minecraft.ChatFormatting.RED), true);
        return true;
    }

    /** The wrench, sneaking: use tightens its rope a step, a hit slackens it. */
    @Override
    public boolean step(Level level, BlockPos pos, BlockState state, int by, Player player) {
        return level instanceof ServerLevel sl && Ropes.tension(sl, pos, by, player);
    }

    @Override
    public Tier tier() {
        return tier;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PulleyBlockEntity(pos, state);
    }

    /** Broken: its rope comes down with it, the rope items dropped where it stood. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!now.is(state.getBlock()) && level instanceof ServerLevel sl) Ropes.cut(sl, pos, null);
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(AXIS)) {
            case X -> box(5, 1, 1, 11, 15, 15);
            case Y -> box(1, 5, 1, 15, 11, 15);
            case Z -> box(1, 1, 5, 15, 15, 11);
        };
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.body(rating, inertia, friction).num(Card.Fact.SPAN, Rope.MAX_SPAN).num(Card.Fact.SLIPS, Math.round(Rope.capacity(radius(), Rope.STRUNG)))
                .does(Card.Button.SNEAK_WRENCH, "tension");
    }

    @Override
    public String cardKey() {
        return "rope_pulley";
    }
}
