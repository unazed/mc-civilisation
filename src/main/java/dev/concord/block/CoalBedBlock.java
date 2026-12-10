package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.Coking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Coal levelled on a beehive oven's floor, a bed of it (Beehives): laid by using coking coal on the
 * floor of an oven's chamber, and deepened a coal at a time up to Coking.FULL. Broken, it gives its
 * coal back; it has no item of its own.
 */
public class CoalBedBlock extends Block {
    public static final MapCodec<CoalBedBlock> CODEC = simpleCodec(CoalBedBlock::new);
    public static final IntegerProperty LAYERS = IntegerProperty.create("layers", 1, Coking.FULL);
    private static final VoxelShape[] SHAPES = new VoxelShape[Coking.FULL + 1];

    static {
        for (int i = 1; i <= Coking.FULL; i++) SHAPES[i] = Block.box(0, 0, 0, 16, i * 16.0 / Coking.FULL, 16);
    }

    public CoalBedBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(LAYERS, 1));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(LAYERS);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(LAYERS)];
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    /** Coking coal deepens it, a coal a use. */
    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand,
                                              BlockHitResult hit) {
        if (!dev.concord.settlement.Beehives.cokes(stack)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (state.getValue(LAYERS) >= Coking.FULL) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return ItemInteractionResult.SUCCESS;
        level.setBlock(pos, state.setValue(LAYERS, state.getValue(LAYERS) + 1), Block.UPDATE_ALL);
        if (!player.isCreative()) stack.shrink(1);
        level.playSound(null, pos, net.minecraft.sounds.SoundEvents.GRAVEL_PLACE, net.minecraft.sounds.SoundSource.BLOCKS, 0.6f, 1);
        return ItemInteractionResult.CONSUME;
    }

    /** Broken by hand, its coal back (not its own loot: how much is in its state). */
    @Override
    public BlockState playerWillDestroy(Level level, BlockPos pos, BlockState state, Player player) {
        if (level instanceof ServerLevel sl && !player.isCreative()) {
            Block.popResource(sl, pos, new ItemStack(dev.concord.settlement.Beehives.coal(), state.getValue(LAYERS)));
        }
        return super.playerWillDestroy(level, pos, state, player);
    }
}
