package dev.concord.debug;

import dev.concord.block.ControllerBlock;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

import java.util.List;

/**
 * For development: right-click a controller to dump its data to chat and outline its room,
 * working space and containers for a few seconds; right-click a mob to watch its path live
 * (again to stop); sneak and hit a villager to take it away for good (nothing else a player does
 * can kill one). Only works for operators, so it's safe to leave in.
 */
public class DebugToolItem extends Item {
    public DebugToolItem(Properties properties) {
        super(properties);
    }

    static boolean allowed(Player player) {
        if (player.hasPermissions(2)) {
            return true;
        }
        player.displayClientMessage(Component.translatable("concord.debug.not_allowed"), true);
        return false;
    }

    @Override
    public InteractionResult onItemUseFirst(ItemStack stack, UseOnContext context) {
        Player player = context.getPlayer();
        if (player == null) {
            return InteractionResult.PASS;
        }
        if (!(context.getLevel().getBlockState(context.getClickedPos()).getBlock() instanceof ControllerBlock)) {
            return InteractionResult.PASS;
        }
        if (context.getLevel() instanceof ServerLevel sl && player instanceof ServerPlayer sp && allowed(sp)) {
            ControllerDebug.inspect(sp, sl, context.getClickedPos());
        }
        return InteractionResult.SUCCESS;
    }

    /**
     * Mobs are handled through the interact event, which fires before the mob's own reaction,
     * so right-clicking a villager tracks it instead of opening trades.
     */
    public static void register(IEventBus bus) {
        registerRemoval(bus);
        bus.addListener(PlayerInteractEvent.EntityInteract.class, e -> {
            if (!(e.getItemStack().getItem() instanceof DebugToolItem) || !(e.getTarget() instanceof Mob mob)) {
                return;
            }
            e.setCanceled(true);
            e.setCancellationResult(InteractionResult.SUCCESS);
            if (e.getEntity() instanceof ServerPlayer sp && allowed(sp)) {
                if (sp.isShiftKeyDown() && mob instanceof dev.concord.entity.ConcordVillager cv && cv.recordId().isPresent()) {
                    VillagerDebug.open(sp, cv.recordId().get());
                } else {
                    PathTracker.toggle(sp, mob);
                }
            }
        });
    }

    /** Sneak and hit a villager with the tool: it's gone, as if it had died (its settlement's owner is told). */
    private static void registerRemoval(IEventBus bus) {
        bus.addListener(net.neoforged.neoforge.event.entity.player.AttackEntityEvent.class, e -> {
            if (!(e.getEntity().getMainHandItem().getItem() instanceof DebugToolItem)
                    || !(e.getTarget() instanceof dev.concord.entity.ConcordVillager cv)) {
                return;
            }
            e.setCanceled(true);
            if (e.getEntity() instanceof ServerPlayer sp && sp.isShiftKeyDown() && allowed(sp)) cv.kill();
        });
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("concord.debug.tooltip.controller").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("concord.debug.tooltip.mob").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("concord.debug.tooltip.villager").withStyle(ChatFormatting.GRAY));
        tooltip.add(Component.translatable("concord.debug.tooltip.remove").withStyle(ChatFormatting.GRAY));
    }
}
