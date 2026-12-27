package dev.concord.block;

import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.debug.DebugLog;
import dev.concord.room.Box;
import dev.concord.settlement.Pens;
import dev.concord.settlement.SettlementService;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Optional;

/**
 * A pen's block, its controller (the owner's design, 2026-12-16): the ground in front of it, as far
 * as fences, walls and gates let an animal walk, is the pen (Pens, sim/Husbandry). Nothing is
 * marked. It faces whoever places it; the wrench turns it. Its marked box is itself.
 */
public class PenBlock extends Block implements ControllerBlock, Wrenchable, Carded {
    public static final MapCodec<PenBlock> CODEC = simpleCodec(PenBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;

    public PenBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (!(level instanceof ServerLevel sl) || !(placer instanceof ServerPlayer player)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        String dim = SettlementService.dimensionId(sl);
        Optional<Settlement> s = data.claimOwner(dim, ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            player.displayClientMessage(Component.translatable("concord.pen.outside"), true);
            return;
        }
        data.setMarks(dim, pos, List.of(Box.of(pos.getX(), pos.getY(), pos.getZ(), pos.getX(), pos.getY(), pos.getZ())));
        DebugLog.log(sl.getServer(), "controller", "Pen placed at " + pos.toShortString() + " in " + s.get().name());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) return InteractionResult.PASS;
        Pens.forget(sl, pos); // a fresh look at the fence, so the screen is current
        sendView(sp, sl, pos, false);
        return InteractionResult.CONSUME;
    }

    /** Sends the pen screen's data; quiet (a refresh of an open screen) skips the chat messages. */
    public static void sendView(ServerPlayer sp, ServerLevel sl, BlockPos pos, boolean quiet) {
        if (!Pens.isPen(sl, pos)) return;
        ConcordData data = ConcordData.get(sl.getServer());
        Optional<Settlement> s = data.claimOwner(SettlementService.dimensionId(sl), ChunkPos.asLong(pos));
        if (s.isEmpty()) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.pen.outside"), true);
            return;
        }
        if (!SettlementService.canBuild(sp, data, s.get())) {
            if (!quiet) sp.displayClientMessage(Component.translatable("concord.claim.protected", s.get().name()), true);
            return;
        }
        PacketDistributor.sendToPlayer(sp, Pens.view(sl, data, s.get(), pos));
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == Direction.Axis.Y || state.getValue(FACING) == side) return true;
        level.setBlock(pos, state.setValue(FACING, side), 3);
        Pens.forget(level, pos);
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    /** As tall as a fence to what walks: it stands in the fence line, and a block one high was a step up and out (Pens.wayOut found it). */
    private static final net.minecraft.world.phys.shapes.VoxelShape TALL = net.minecraft.world.phys.shapes.Shapes.box(0, 0, 0, 1, 1.5, 1);

    @Override
    protected net.minecraft.world.phys.shapes.VoxelShape getCollisionShape(BlockState state, net.minecraft.world.level.BlockGetter level, BlockPos pos,
                                                                          net.minecraft.world.phys.shapes.CollisionContext context) {
        // A plain block to a player (an unseen half block over a cube is odd to walk into); tall to everything else, and to the pathfinder.
        if (context instanceof net.minecraft.world.phys.shapes.EntityCollisionContext ec && ec.getEntity() instanceof Player) {
            return net.minecraft.world.phys.shapes.Shapes.block();
        }
        return TALL;
    }

    /** Not a full cube any more, so vanilla would plan walks through it. */
    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false;
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel sl) {
            Pens.spill(sl, pos); // what was in its trough
            ConcordData.get(sl.getServer()).forgetStructure(SettlementService.dimensionId(sl), pos);
            Pens.forget(sl, pos);
            DebugLog.log(sl.getServer(), "controller", "Pen removed at " + pos.toShortString());
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "screen");
    }
}
