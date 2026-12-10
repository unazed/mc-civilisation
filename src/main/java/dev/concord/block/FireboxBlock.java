package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A Firebox (slice 2 of heat): it burns fuel and heats what touches it (FireboxBlockEntity, Heat).
 * A shovel rakes its grate. Inside a Workshop's working space, or lining it, it's one of the
 * workshop's machines: workers bring its fuel, rake it and carry its ash out.
 */
public class FireboxBlock extends Block implements net.minecraft.world.level.block.EntityBlock, Wrenchable {
    public static final MapCodec<FireboxBlock> CODEC = simpleCodec(FireboxBlock::new);

    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** Burning: the fire shows in its mouth and it gives off light. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** A firebox beside it on that side: one grate (Grates), drawn as one box with no seam there. */
    public static final BooleanProperty NORTH = BlockStateProperties.NORTH, EAST = BlockStateProperties.EAST,
            SOUTH = BlockStateProperties.SOUTH, WEST = BlockStateProperties.WEST;
    /**
     * A firebox on the diagonal between a side and the next clockwise (north-east and on round): with
     * both sides joined, the top's corner there is plain only if this is too; else it's the inside
     * corner of an L, where the ring turns.
     */
    public static final BooleanProperty NE = BooleanProperty.create("ne"), SE = BooleanProperty.create("se"),
            SW = BooleanProperty.create("sw"), NW = BooleanProperty.create("nw");

    public FireboxBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, net.minecraft.core.Direction.NORTH).setValue(LIT, false)
                .setValue(NORTH, false).setValue(EAST, false).setValue(SOUTH, false).setValue(WEST, false)
                .setValue(NE, false).setValue(SE, false).setValue(SW, false).setValue(NW, false));
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, LIT, NORTH, EAST, SOUTH, WEST, NE, SE, SW, NW);
    }

    /** The property for a side (null for up and down). */
    public static BooleanProperty side(net.minecraft.core.Direction d) {
        return switch (d) {
            case NORTH -> NORTH;
            case EAST -> EAST;
            case SOUTH -> SOUTH;
            case WEST -> WEST;
            default -> null;
        };
    }

    /** The corner between a side and the next clockwise from it (north: north-east). */
    public static BooleanProperty corner(net.minecraft.core.Direction d) {
        return switch (d) {
            case NORTH -> NE;
            case EAST -> SE;
            case SOUTH -> SW;
            case WEST -> NW;
            default -> null;
        };
    }

    /** The corner between two sides that meet, whichever way round they're given. */
    private static BooleanProperty corner(net.minecraft.core.Direction a, net.minecraft.core.Direction b) {
        return corner(a.getClockWise() == b ? a : b);
    }

    /** A state with its sides and corners joined as the fireboxes round it are. */
    public static BlockState joined(net.minecraft.world.level.BlockGetter level, BlockPos pos, BlockState state) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            state = state.setValue(side(d), level.getBlockState(pos.relative(d)).getBlock() instanceof FireboxBlock);
            state = state.setValue(corner(d), level.getBlockState(pos.relative(d).relative(d.getClockWise())).getBlock() instanceof FireboxBlock);
        }
        return state;
    }

    /** The fireboxes on its diagonals look again: updateShape only tells those beside it. */
    private static void corners(Level level, BlockPos pos) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos q = pos.relative(d).relative(d.getClockWise());
            BlockState s = level.getBlockState(q);
            if (!(s.getBlock() instanceof FireboxBlock)) continue;
            BlockState now = joined(level, q, s);
            if (now != s) level.setBlock(q, now, 3);
        }
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return joined(context.getLevel(), context.getClickedPos(), defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite()));
    }

    @Override
    protected BlockState updateShape(BlockState state, net.minecraft.core.Direction d, BlockState beside, net.minecraft.world.level.LevelAccessor level,
                                     BlockPos pos, BlockPos besidePos) {
        BooleanProperty p = side(d);
        return p == null ? state : state.setValue(p, beside.getBlock() instanceof FireboxBlock);
    }

    @Override
    protected BlockState rotate(BlockState state, Rotation rotation) {
        BlockState out = state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            out = out.setValue(side(rotation.rotate(d)), state.getValue(side(d)))
                    .setValue(corner(rotation.rotate(d), rotation.rotate(d.getClockWise())), state.getValue(corner(d)));
        }
        return out;
    }

    @Override
    protected BlockState mirror(BlockState state, Mirror mirror) {
        BlockState out = state.setValue(FACING, mirror.mirror(state.getValue(FACING)));
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            out = out.setValue(side(mirror.mirror(d)), state.getValue(side(d)))
                    .setValue(corner(mirror.mirror(d), mirror.mirror(d.getClockWise())), state.getValue(corner(d)));
        }
        return out;
    }

    /** What it's made of and the most it takes. */
    @Override
    public void appendHoverText(ItemStack stack, net.minecraft.world.item.Item.TooltipContext context, java.util.List<Component> tooltip,
                                net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(Component.translatable("concord.firebox.material", Component.translatable("concord.material." + FireboxBlockEntity.MATERIAL),
                Math.round(FireboxBlockEntity.MAX_C)).withStyle(net.minecraft.ChatFormatting.GRAY));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    private static Component where(ServerLevel level, BlockPos pos) {
        boolean in = dev.concord.settlement.Workshops.stationOf(level, pos) != null;
        return Component.translatable(in ? "concord.station.placed" : "concord.station.outside", Component.translatable("block.concord.firebox"));
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        dev.concord.settlement.Workshops.changed();
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer player) player.sendSystemMessage(where(sl, pos));
    }

    /** A shovel rakes the grate's ash into the ash slot; the tools that read blocks pass through. */
    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player,
                                                               net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (dev.concord.item.Instruments.reads(stack)) return net.minecraft.world.ItemInteractionResult.SKIP_DEFAULT_BLOCK_INTERACTION;
        if ((stack.is(net.minecraft.world.item.Items.BRICK) || stack.is(dev.concord.ConcordRegistry.FIREBRICK.get()))
                && level.getBlockEntity(pos) instanceof FireboxBlockEntity f && f.integrity() < 1) {
            if (!level.isClientSide) {
                int used = f.mend(player.getAbilities().instabuild ? 1 : stack.getCount() > 0 ? 1 : 0);
                if (used > 0 && !player.getAbilities().instabuild) stack.shrink(used);
                player.displayClientMessage(Component.translatable("concord.firebox.mended", Math.round(f.integrity() * 100)), true);
            }
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (stack.getItem() instanceof net.minecraft.world.item.ShovelItem) {
            if (!level.isClientSide && level.getBlockEntity(pos) instanceof FireboxBlockEntity f) {
                double raked = f.rake(Double.MAX_VALUE);
                player.displayClientMessage(Component.translatable(raked > 0 ? "concord.firebox.raked" : "concord.firebox.nothing_to_rake",
                        String.format(java.util.Locale.ROOT, "%.1f", raked)), true);
            }
            return net.minecraft.world.ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        return super.useItemOn(stack, state, level, pos, player, hand, hit);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof FireboxBlockEntity machine) {
            // Its grate's slots, held at this block (a long grate's lead can be out of reach).
            dev.concord.menu.MachineMenu.open(sp, machine.lead(), dev.concord.menu.MachineMenu.Kind.FIREBOX, pos.immutable());
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public net.minecraft.world.level.block.entity.BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new FireboxBlockEntity(pos, state);
    }

    /** The wrench: its mouth turns to the side picked (never up or down). */
    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, net.minecraft.core.Direction side, Player player) {
        if (side.getAxis() == net.minecraft.core.Direction.Axis.Y || state.getValue(FACING) == side) return true; // nothing to do, and its screen stays shut
        level.setBlock(pos, state.setValue(FACING, side), 3);
        dev.concord.heat.Flues.changed(level, pos);
        return true;
    }

    @Override
    public net.minecraft.core.Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    /** Set down: the flues beside it may join it now. */
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!old.is(this)) {
            dev.concord.heat.Flues.changed(level, pos);
            corners(level, pos);
        }
    }

    /** Broken: what it held falls out. */
    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level.getBlockEntity(pos) instanceof MachineBlockEntity machine) {
            net.minecraft.world.Containers.dropContents(level, pos, machine.contents());
        }
        if (!state.is(newState.getBlock())) {
            dev.concord.settlement.Workshops.changed();
            dev.concord.heat.Flues.changed(level, pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
        if (!state.is(newState.getBlock())) corners(level, pos);
    }
}
