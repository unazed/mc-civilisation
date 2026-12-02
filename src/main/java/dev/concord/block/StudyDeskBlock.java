package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.Accessories;
import dev.concord.settlement.Research;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.Optional;

/**
 * A Town Hall accessory where a villager researches. Works only inside a Town Hall's working
 * boundary; each desk is one job. Right-click for who works it and how fast.
 */
public class StudyDeskBlock extends Block {
    public static final MapCodec<StudyDeskBlock> CODEC = simpleCodec(StudyDeskBlock::new);

    public StudyDeskBlock(Properties properties) {
        super(properties);
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected boolean isPathfindable(BlockState state, net.minecraft.world.level.pathfinder.PathComputationType type) {
        return false; // a table isn't a full block, but mobs mustn't walk through or under it
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return TableShape.SHAPE;
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (level instanceof ServerLevel sl && placer instanceof ServerPlayer player) {
            ConcordData data = ConcordData.get(sl.getServer());
            Optional<Settlement> s = data.claimOwner(
                    dev.concord.settlement.SettlementService.dimensionId(sl), net.minecraft.world.level.ChunkPos.asLong(pos));
            Optional<BlockPos> lib = Accessories.areaAt(sl, data, pos);
            player.sendSystemMessage(s.isPresent() && lib.isPresent()
                    ? Component.translatable("concord.desk.placed", dev.concord.settlement.Naming.title(sl, lib.get(), "concord.library.default_name"))
                    : Component.translatable("concord.desk.outside_library"));
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            sp.displayClientMessage(Research.deskStatus(sl, ConcordData.get(sl.getServer()), pos), true);
        }
        return InteractionResult.CONSUME;
    }
}
