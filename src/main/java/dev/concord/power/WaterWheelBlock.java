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
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A water wheel's hub. Build a ring of paddles round it in the plane square to its axle (3 to 33
 * blocks across, {@link Wheel#MAX}), then right-click it with an empty hand to assemble the wheel;
 * sneak and right-click to take it apart again. An axle comes out of both its ends.
 */
public class WaterWheelBlock extends KineticBlock {
    public static final EnumProperty<Direction.Axis> AXIS = BlockStateProperties.AXIS;
    public static final MapCodec<WaterWheelBlock> CODEC = simpleCodec(WaterWheelBlock::new);
    public static final double RATING = 2500, FRICTION = 5;

    public WaterWheelBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(AXIS, Direction.Axis.X));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    /** The hub as it's drawn: a drum 12 across about the axle, a pixel short of each end, and the axle out of both. */
    private static final net.minecraft.world.phys.shapes.VoxelShape
            HUB_X = net.minecraft.world.phys.shapes.Shapes.or(box(1, 2, 2, 15, 14, 14), box(0, 6, 6, 16, 10, 10)),
            HUB_Y = net.minecraft.world.phys.shapes.Shapes.or(box(2, 1, 2, 14, 15, 14), box(6, 0, 6, 10, 16, 10)),
            HUB_Z = net.minecraft.world.phys.shapes.Shapes.or(box(2, 2, 1, 14, 14, 15), box(6, 6, 0, 10, 10, 16));

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                  net.minecraft.world.phys.shapes.CollisionContext context) {
        return switch (state.getValue(AXIS)) {
            case X -> HUB_X;
            case Y -> HUB_Y;
            case Z -> HUB_Z;
        };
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
    public Kinetics.Part part(ServerLevel level, BlockPos pos, BlockState state) {
        if (!(level.getBlockEntity(pos) instanceof WheelBlockEntity w)) return new Kinetics.Part(pos.asLong(), 1, RATING, 0, 0, FRICTION);
        if (!w.assembled()) return new Kinetics.Part(pos.asLong(), 1, RATING, 0, 0, w.friction());
        double friction = w.obstructed() ? 1e9 : w.friction(); // something in the way holds it still
        return new Kinetics.Part(pos.asLong(), w.inertia(), RATING, w.drive(), w.drag(), friction);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WheelBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != ConcordRegistry.WHEEL_ENTITY.get()) return null;
        return (l, p, s, be) -> ((WheelBlockEntity) be).serverTick();
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(level instanceof ServerLevel sl) || !(level.getBlockEntity(pos) instanceof WheelBlockEntity w)) return InteractionResult.PASS;
        if (w.assembled()) {
            if (!player.isShiftKeyDown()) return InteractionResult.PASS;
            w.disassemble(sl, false);
            player.displayClientMessage(Component.translatable("concord.wheel.taken_apart"), true);
            return InteractionResult.CONSUME;
        }
        var refused = w.assemble(sl);
        if (refused.isPresent()) {
            player.displayClientMessage(refused.get().reason(), true);
            if (refused.get().at() != null && player instanceof net.minecraft.server.level.ServerPlayer sp) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(sp,
                        new dev.concord.network.HighlightPayload(java.util.List.of(refused.get().at()), true));
            }
        } else {
            player.displayClientMessage(Component.translatable("concord.wheel.assembled", Wheel.ring(w.radius()).size(), 2 * w.radius() + 1), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState now, boolean moving) {
        if (!now.is(state.getBlock()) && level instanceof ServerLevel sl && level.getBlockEntity(pos) instanceof WheelBlockEntity w) {
            w.disassemble(sl, true);
        }
        super.onRemove(state, level, pos, now, moving);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "flowing_water").words(Card.Fact.SIZE, "across", 2 * Wheel.MIN + 1, 2 * Wheel.MAX + 1).words(Card.Fact.PADDLES, "ring")
                .num(Card.Fact.SHEARS, RATING).range(Card.Fact.FRICTION, Math.round(WheelBlockEntity.frictionOf(WheelBlockEntity.massOf(Wheel.MIN))),
                        Math.round(WheelBlockEntity.frictionOf(WheelBlockEntity.massOf(Wheel.MAX))))
                .does(Card.Button.USE, "assemble").does(Card.Button.SNEAK_USE, "take_apart");
    }
}
