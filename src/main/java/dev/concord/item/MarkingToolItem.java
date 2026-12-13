package dev.concord.item;

import dev.concord.ConcordRegistry;
import dev.concord.block.ControllerBlock;
import dev.concord.room.Box;
import dev.concord.settlement.MarkTarget;
import dev.concord.settlement.Marking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/**
 * Right-click a working controller to bind; this loads its saved boxes into the tool's draft.
 * Right-click two blocks to add a box (each corner is the space in front of the clicked face).
 * Sneak + right-click removes the box you're looking at. Shift + left-click checks and saves
 * the draft (sent from the client, see ConcordClient). Edits before saving can be invalid.
 */
public class MarkingToolItem extends Item {
    public MarkingToolItem(Properties properties) {
        super(properties);
    }

    /** Runs before the clicked block's own use, so marking never opens chests or doors. */
    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        Level level = context.getLevel();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel sl)) {
            return InteractionResult.PASS;
        }

        BlockPos clicked = context.getClickedPos();
        GlobalPos boundTo = stack.get(ConcordRegistry.BOUND_CONTROLLER.get());
        boolean midBox = stack.has(ConcordRegistry.MARK_CORNER.get());
        // A controller binds the tool, except the bound one while a box is half drawn: then it's a corner.
        boolean boundHere = boundTo != null && boundTo.dimension().equals(level.dimension()) && boundTo.pos().equals(clicked);
        if (level.getBlockState(clicked).getBlock() instanceof ControllerBlock && !(boundHere && midBox && !player.isSecondaryUseActive())) {
            Marking.bind(sp, sl, clicked, stack);
            return InteractionResult.SUCCESS;
        }
        if (!checkBound(sp, sl, stack)) {
            return InteractionResult.SUCCESS;
        }
        if (player.isSecondaryUseActive()) {
            removeOrCancel(sp, stack);
            return InteractionResult.SUCCESS;
        }

        // A chest or a barrel in a farm's or a lodge's range: its store (unless a box is half drawn: then a corner).
        if (!midBox && Marking.store(sp, sl, boundTo.pos(), clicked)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos corner = MarkTarget.corner(level, stack.get(ConcordRegistry.BOUND_CONTROLLER.get()).pos(), clicked, context.getClickedFace());
        BlockPos first = stack.get(ConcordRegistry.MARK_CORNER.get());
        if (first == null) {
            stack.set(ConcordRegistry.MARK_CORNER.get(), corner);
            sp.displayClientMessage(Component.translatable("concord.mark.first_corner", corner.toShortString()), true);
        } else {
            stack.remove(ConcordRegistry.MARK_CORNER.get());
            Marking.addBox(sp, stack, Box.of(first.getX(), first.getY(), first.getZ(),
                    corner.getX(), corner.getY(), corner.getZ()));
        }
        return InteractionResult.SUCCESS;
    }

    /** Sneak + right-click in the air. */
    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (!player.isSecondaryUseActive()) {
            return InteractionResultHolder.pass(stack);
        }
        if (!level.isClientSide && player instanceof ServerPlayer sp && level instanceof ServerLevel sl
                && checkBound(sp, sl, stack)) {
            removeOrCancel(sp, stack);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static boolean checkBound(ServerPlayer sp, ServerLevel level, ItemStack stack) {
        GlobalPos bound = stack.get(ConcordRegistry.BOUND_CONTROLLER.get());
        if (bound == null) {
            sp.displayClientMessage(Component.translatable("concord.mark.unbound"), true);
            return false;
        }
        if (!bound.dimension().equals(level.dimension())) {
            sp.displayClientMessage(Component.translatable("concord.mark.other_dimension"), true);
            return false;
        }
        return true;
    }

    /** A half-drawn box is cancelled first; otherwise the box being looked at is removed from the draft. */
    private static void removeOrCancel(ServerPlayer sp, ItemStack stack) {
        if (stack.has(ConcordRegistry.MARK_CORNER.get())) {
            stack.remove(ConcordRegistry.MARK_CORNER.get());
            sp.displayClientMessage(Component.translatable("concord.mark.corner_cleared"), true);
        } else {
            Marking.removePointed(sp, stack);
        }
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        GlobalPos bound = stack.get(ConcordRegistry.BOUND_CONTROLLER.get());
        if (bound == null) {
            tooltip.add(Component.translatable("concord.mark.tooltip.unbound"));
        } else {
            tooltip.add(Component.translatable("concord.mark.tooltip.bound", bound.pos().toShortString()));
            tooltip.add(Component.translatable("concord.mark.tooltip.draft",
                    stack.getOrDefault(ConcordRegistry.MARK_DRAFT.get(), List.of()).size()));
        }
        tooltip.add(Component.translatable("concord.mark.tooltip.help"));
    }
}
