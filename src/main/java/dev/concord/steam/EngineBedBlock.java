package dev.concord.steam;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.power.KineticBlock;
import dev.concord.sim.kinetics.EngineShape;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A steam engine's bed (steam slice 5): a cast-iron frame with a crank on the engine's shaft, which
 * comes out of both ends. One to four in a row along the shaft, each with its cylinder standing on
 * it or lying beside it beyond a crosshead guide (sim/kinetics/EngineShape); the first along the
 * shaft is the lead, carrying the engine's drive (Engines). Use opens the engine's screen.
 */
public class EngineBedBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.HORIZONTAL_AXIS;
    public static final MapCodec<EngineBedBlock> CODEC = simpleCodec(EngineBedBlock::new);

    public EngineBedBlock(Properties properties) {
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

    /** Set against another bed (or anything turning on a level axis) it takes that axis; else the shaft runs the way the player looks. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        BlockState against = context.getLevel().getBlockState(context.getClickedPos().relative(context.getClickedFace().getOpposite()));
        Direction.Axis axis = context.getHorizontalDirection().getAxis();
        if (against.getBlock() instanceof KineticBlock k && k.axis(against) != null && k.axis(against).isHorizontal()) axis = k.axis(against);
        return defaultBlockState().setValue(AXIS, axis);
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
    public boolean turns() {
        return false;
    }

    @Override
    public boolean seals() {
        return true;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        return Engines.part(level, pos);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EngineBedBlockEntity(pos, state);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) EngineView.send(sp, sl, pos, true);
        return InteractionResult.CONSUME;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "cylinder_each").words(Card.Fact.ROW, "up_to", EngineShape.MOST)
                .body(Engines.BED_RATING, Engines.BED_INERTIA, Engines.BED_FRICTION).does(Card.Button.USE, "screen");
    }
}
