package dev.concord.block;

import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.data.Settlement;
import dev.concord.settlement.Accessories;
import dev.concord.settlement.Construction;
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
 * A Town Hall accessory where settlement blocks are made, from the stockpiles, once researched.
 * Works only inside a Town Hall's working boundary, and only after the Workbench tech.
 */
public class WorkbenchBlock extends Block {
    public static final MapCodec<WorkbenchBlock> CODEC = simpleCodec(WorkbenchBlock::new);

    public WorkbenchBlock(Properties properties) {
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
            Optional<Settlement> s = Accessories.hallOf(sl, ConcordData.get(sl.getServer()), pos);
            if (s.isEmpty()) {
                player.sendSystemMessage(Component.translatable("concord.accessory.outside_hall", Component.translatable("block.concord.workbench")));
            }
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            Construction.open(sp, sl, pos);
        }
        return InteractionResult.CONSUME;
    }
}
