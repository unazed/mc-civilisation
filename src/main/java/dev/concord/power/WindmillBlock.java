package dev.concord.power;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.ConcordRegistry;
import dev.concord.sim.kinetics.Kinetics;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A windmill's hub: its front (FACING, towards whoever placed it) is where the wind has to come
 * from; the axle comes out of the back. Sails go in four arms round it, in the plane square to the axle.
 */
public class WindmillBlock extends KineticBlock {
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    /** A fantail behind it: it turns to face the wind and its drive comes out of the bottom. */
    public static final net.minecraft.world.level.block.state.properties.BooleanProperty FANTAIL =
            net.minecraft.world.level.block.state.properties.BooleanProperty.create("fantail");
    public static final MapCodec<WindmillBlock> CODEC = simpleCodec(WindmillBlock::new);
    public static final double RATING = 2500;

    public WindmillBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(FANTAIL, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, FANTAIL);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        Direction front = context.getHorizontalDirection().getOpposite();
        boolean tail = context.getLevel().getBlockState(context.getClickedPos().relative(front.getOpposite())).getBlock() instanceof FantailBlock;
        BlockState s = defaultBlockState().setValue(FACING, front).setValue(FANTAIL, tail);
        return Cogs.blocked(context.getLevel(), context.getClickedPos(), this, s) ? null : s;
    }

    @Override
    public Direction.Axis axis(BlockState state) {
        return state.getValue(FANTAIL) ? Direction.Axis.Y : state.getValue(FACING).getAxis();
    }

    @Override
    public boolean axle(BlockState state, Direction face) {
        return state.getValue(FANTAIL) ? face == Direction.DOWN : face == state.getValue(FACING).getOpposite();
    }

    /** Turned by the wrench: a fantail counts only if it's behind the hub as it now faces. */
    public static void turned(Level level, BlockPos pos) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof WindmillBlock)) return;
        BlockPos behind = pos.relative(s.getValue(FACING).getOpposite());
        boolean tail = level.getBlockState(behind).getBlock() instanceof FantailBlock;
        if (s.getValue(FANTAIL) != tail) level.setBlock(pos, s.setValue(FANTAIL, tail), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof WindmillBlockEntity m) m.faceBlock();
    }

    /** A fantail was put behind the hub at pos, or taken away. */
    public static void fantail(Level level, BlockPos pos, boolean on) {
        BlockState s = level.getBlockState(pos);
        if (!(s.getBlock() instanceof WindmillBlock) || s.getValue(FANTAIL) == on) return;
        level.setBlock(pos, s.setValue(FANTAIL, on), Block.UPDATE_ALL);
        if (level.getBlockEntity(pos) instanceof WindmillBlockEntity m) m.faceBlock();
        Power.changed(level, pos);
    }

    @Override
    public boolean turns() {
        return false;
    }

    @Override
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof WindmillBlockEntity m) || !m.assembled()) {
            return new Kinetics.Part(pos.asLong(), 2, RATING, 0, 0, WheelBlockEntity.frictionOf(WindmillBlockEntity.HUB_MASS));
        }
        double friction = m.obstructed() ? 1e9 : m.friction();
        return new Kinetics.Part(pos.asLong(), m.inertia(), RATING, m.drive(), m.drag(), friction);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WindmillBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != ConcordRegistry.WINDMILL_ENTITY.get()) return null;
        return (l, p, s, be) -> ((WindmillBlockEntity) be).serverTick();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl) || !(level.getBlockEntity(pos) instanceof WindmillBlockEntity m)) return InteractionResult.PASS;
        if (m.assembled()) {
            if (!player.isShiftKeyDown()) return InteractionResult.PASS;
            m.disassemble(sl, false);
            player.displayClientMessage(Component.translatable("concord.windmill.taken_apart"), true);
            return InteractionResult.CONSUME;
        }
        var refused = m.assemble(sl);
        if (refused.isPresent()) {
            player.displayClientMessage(refused.get().reason(), true);
            if (refused.get().at() != null && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                        new dev.concord.network.HighlightPayload(java.util.List.of(refused.get().at()), true));
            }
        } else {
            player.displayClientMessage(Component.translatable("concord.windmill.assembled", m.length(), 2 * m.length() + 1), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!now.is(state.getBlock()) && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof WindmillBlockEntity m) {
            m.disassemble(sl, true);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "wind_front").words(Card.Fact.ARMS, "sails", WindmillBlockEntity.MIN, WindmillBlockEntity.MAX)
                .num(Card.Fact.SHEARS, RATING).range(Card.Fact.FRICTION, Math.round(WheelBlockEntity.frictionOf(WindmillBlockEntity.massOf(WindmillBlockEntity.MIN))),
                        Math.round(WheelBlockEntity.frictionOf(WindmillBlockEntity.massOf(WindmillBlockEntity.MAX))))
                .does(Card.Button.USE, "assemble").does(Card.Button.SNEAK_USE, "take_apart");
    }
}
