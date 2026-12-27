package dev.concord.block;

import net.minecraft.world.item.ItemStack;
import dev.concord.item.Carded;
import dev.concord.item.Card;
import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.phys.BlockHitResult;

/**
 * A beehive oven's door, low in its wall, facing out (its back to the chamber; one the other way
 * round is only wall): set facing the one placing it, turned with the wrench. Shut, a slot along its
 * top is the oven's air while it cokes (luted once it's done); opened (used), it's a doorway, to draw
 * the coke through. A water pipe joined on either side (BeehiveDoorBlockEntity) fills its spray, to
 * quench the coke before it's drawn.
 */
public class BeehiveDoorBlock extends Block implements EntityBlock, Wrenchable, Carded {
    public static final MapCodec<BeehiveDoorBlock> CODEC = simpleCodec(BeehiveDoorBlock::new);
    public static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    public static final BooleanProperty OPEN = BlockStateProperties.OPEN;
    /** Open on a chamber hot enough to glow (Beehives.tick): it lights its doorway. */
    public static final BooleanProperty LIT = BlockStateProperties.LIT;
    /** The glow's light level. */
    public static final int GLOWS = 11;

    public BeehiveDoorBlock(Properties properties) {
        super(properties);
        registerDefaultState(stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(OPEN, false).setValue(LIT, false));
    }

    @Override
    public MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, LIT);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return defaultBlockState().setValue(FACING, context.getHorizontalDirection().getOpposite());
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BeehiveDoorBlockEntity(pos, state);
    }

    /** A shovel through the open door rakes out the coke bed nearest it (Beehives.rake). */
    @Override
    protected net.minecraft.world.ItemInteractionResult useItemOn(net.minecraft.world.item.ItemStack stack, BlockState state, Level level, BlockPos pos,
                                                                  Player player, net.minecraft.world.InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(net.minecraft.tags.ItemTags.SHOVELS)) return net.minecraft.world.ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        if (level.isClientSide) return net.minecraft.world.ItemInteractionResult.SUCCESS;
        if (!state.getValue(OPEN)) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.beehive.rake.shut"), true);
            return net.minecraft.world.ItemInteractionResult.FAIL;
        }
        if (!(level instanceof ServerLevel sl)) return net.minecraft.world.ItemInteractionResult.FAIL;
        String why = dev.concord.settlement.Beehives.rake(sl, pos, player);
        if (why != null) {
            player.displayClientMessage(net.minecraft.network.chat.Component.translatable("concord.beehive.rake." + why), true);
            return net.minecraft.world.ItemInteractionResult.FAIL;
        }
        stack.hurtAndBreak(1, player, net.minecraft.world.entity.LivingEntity.getSlotForHand(hand));
        return net.minecraft.world.ItemInteractionResult.CONSUME;
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) return InteractionResult.SUCCESS;
        set(level, pos, !state.getValue(OPEN));
        return InteractionResult.CONSUME;
    }

    /** Opens or shuts a door (by hand, or its collier's). */
    public static void set(Level level, BlockPos pos, boolean open) {
        BlockState state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof BeehiveDoorBlock) || state.getValue(OPEN) == open) return;
        level.setBlock(pos, state.setValue(OPEN, open).setValue(LIT, false), Block.UPDATE_ALL);
        level.playSound(null, pos, open ? SoundEvents.IRON_TRAPDOOR_OPEN : SoundEvents.IRON_TRAPDOOR_CLOSE, SoundSource.BLOCKS, 1, 0.8f);
        if (level instanceof ServerLevel sl) dev.concord.settlement.Beehives.touched(sl, pos);
    }

    @Override
    public boolean turn(Level level, BlockPos pos, BlockState state, Direction side, Player player) {
        if (side.getAxis() == Direction.Axis.Y || state.getValue(FACING) == side) return true;
        level.setBlock(pos, state.setValue(FACING, side), 3);
        if (level instanceof ServerLevel sl) {
            dev.concord.settlement.Beehives.touched(sl, pos);
            dev.concord.liquid.Liquids.changed(sl, pos);
        }
        return true;
    }

    @Override
    public Direction marked(BlockState state) {
        return state.getValue(FACING);
    }

    /** The faces a water pipe joins it on (bits as sim/flows/Cells: down, up, north, south, west, east): its sides, not its front or back. */
    public static int sides(BlockState state) {
        Direction f = state.getValue(FACING);
        return dev.concord.sim.flows.Cells.ALL & ~(1 << f.ordinal()) & ~(1 << f.getOpposite().ordinal());
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.words(Card.Fact.NEEDS, "oven_foot").does(Card.Button.USE, "open_shut").does(Card.Button.WRENCH, "faces");
    }
}
