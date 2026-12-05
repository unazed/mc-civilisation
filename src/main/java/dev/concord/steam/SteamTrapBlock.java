package dev.concord.steam;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * A steam trap (steam slice 6): set against a steam main, it drains the water the main's walls
 * condense (SteamWalls) and lets it out as hot water into the water pipes open toward its other
 * faces, pushed by the steam's pressure. Without one that water's lost. Several on one main share
 * it. The wrench turns which side it drains.
 */
public class SteamTrapBlock extends Block implements EntityBlock, dev.concord.block.Wrenchable {
    public static final DirectionProperty STEAM = DirectionProperty.create("steam");
    public static final MapCodec<SteamTrapBlock> CODEC = simpleCodec(SteamTrapBlock::new);
    private static final VoxelShape BODY = box(3, 3, 3, 13, 13, 13);
    private static final java.util.Map<Direction, VoxelShape> SHAPES = new java.util.EnumMap<>(Direction.class);

    static {
        for (Direction d : Direction.values()) {
            double lo = 5, hi = 11; // its flange
            VoxelShape stub = switch (d) {
                case NORTH -> box(lo, lo, 0, hi, hi, 3);
                case SOUTH -> box(lo, lo, 13, hi, hi, 16);
                case WEST -> box(0, lo, lo, 3, hi, hi);
                case EAST -> box(13, lo, lo, 16, hi, hi);
                case DOWN -> box(lo, 0, lo, hi, 3, hi);
                case UP -> box(lo, 13, lo, hi, 16, hi);
            };
            SHAPES.put(d, Shapes.or(BODY, stub));
        }
    }

    public SteamTrapBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(STEAM, Direction.NORTH));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STEAM);
    }

    /** It drains what it's set against. */
    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(STEAM, context.getClickedFace().getOpposite());
    }

    public static Direction steam(BlockState state) {
        return state.getValue(STEAM);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES.get(state.getValue(STEAM));
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        level.setBlock(pos, state.setValue(STEAM, side), 3);
        dev.concord.liquid.Liquids.changed(level, pos);
        player.displayClientMessage(Component.translatable("concord.trap.steam_set", Component.translatable("concord.side." + side.getName())), true);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(STEAM);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(STEAM, rotation.rotate(state.getValue(STEAM)));
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        return state.setValue(STEAM, mirror.mirror(state.getValue(STEAM)));
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SteamTrapBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean moved) {
        super.onRemove(state, level, pos, newState, moved);
        if (!newState.is(this)) dev.concord.liquid.Liquids.changed(level, pos);
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, net.minecraft.world.item.Item.TooltipContext context,
                                java.util.List<Component> tooltip, net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(BoilerShellBlock.tip("steam_trap"));
    }
}
