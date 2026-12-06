package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.sim.Forestry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A coppice stool (forestry): what's left of a coppiced tree cut to the ground, growing a clump of
 * poles back from the stump (age 0, fresh cut, to Forestry.READY, ready to cut again). It grows on
 * random ticks, faster while a forester tends it; a forester cuts it back to 0 (Forests). Walked
 * through like a sapling. Broken by hand it gives its sapling back.
 */
public class CoppiceStoolBlock extends Block {
    public enum Species implements StringRepresentable {
        OAK, BIRCH, ACACIA, CHERRY;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        public static Species of(String key) {
            for (Species s : values()) if (s.getSerializedName().equals(key)) return s;
            return null;
        }
    }

    public static final EnumProperty<Species> SPECIES = EnumProperty.create("species", Species.class);
    public static final IntegerProperty AGE = IntegerProperty.create("age", 0, Forestry.READY);
    public static final MapCodec<CoppiceStoolBlock> CODEC = simpleCodec(CoppiceStoolBlock::new);
    private static final VoxelShape[] SHAPES = {
            box(3, 0, 3, 13, 5, 13), box(2, 0, 2, 14, 10, 14), box(2, 0, 2, 14, 12, 14), box(1, 0, 1, 15, 16, 15)};

    public CoppiceStoolBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(SPECIES, Species.OAK).setValue(AGE, 0));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(SPECIES, AGE);
    }

    /** A fresh-cut stool of a species (its key, as Forestry's), or null if it doesn't coppice. */
    public static BlockState of(Block stool, String key) {
        Species s = Species.of(key);
        return s == null ? null : stool.defaultBlockState().setValue(SPECIES, s).setValue(AGE, 0);
    }

    public static boolean ready(BlockState state) {
        return state.getBlock() instanceof CoppiceStoolBlock && state.getValue(AGE) >= Forestry.READY;
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(AGE)];
    }

    @Override
    protected boolean isRandomlyTicking(BlockState state) {
        return state.getValue(AGE) < Forestry.READY;
    }

    /** A stage on a random tick, by chance (Forestry.STOOL_GROWTH), where there's light enough for a sapling. */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        int age = state.getValue(AGE);
        if (age >= Forestry.READY || level.getMaxLocalRawBrightness(pos.above()) < 9) return;
        if (random.nextDouble() < Forestry.STOOL_GROWTH) level.setBlock(pos, state.setValue(AGE, age + 1), Block.UPDATE_CLIENTS);
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).is(BlockTags.DIRT);
    }

    @Override
    protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbour, LevelAccessor level, BlockPos pos, BlockPos neighbourPos) {
        return direction == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, direction, neighbour, level, pos, neighbourPos);
    }
}
