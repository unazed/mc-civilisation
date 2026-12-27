package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Research;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;


/**
 * A Town Hall accessory where a villager researches. Works only inside a Town Hall's working
 * boundary; each desk is one job. Right-click for who works it and how fast.
 */
public class StudyDeskBlock extends Block implements Carded {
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
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        if (player instanceof ServerPlayer sp && level instanceof ServerLevel sl) {
            sp.displayClientMessage(Research.deskStatus(sl, ConcordData.get(sl.getServer()), pos), true);
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "status");
    }
}
