package dev.concord.item;

import dev.concord.power.KineticBlock;
import dev.concord.power.Power;
import dev.concord.sim.kinetics.Network;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;

import java.util.Map;

/**
 * The engineer's tool. Held, it shows the stress view (every part of the networks around tinted by
 * its load, the aimed one's numbers above the hotbar). Used on a part, it says its numbers in chat.
 * Sneak and use it to pin the stress view, so it stays up with the tool put away.
 */
public class TachometerItem extends Item {
    public TachometerItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || !(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        if (player.isShiftKeyDown()) {
            pin(player);
            return InteractionResult.CONSUME;
        }
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof KineticBlock)) return InteractionResult.PASS;
        dev.concord.power.Readout out = reading(level, pos);
        if (level.getBlockEntity(pos) instanceof dev.concord.power.WheelBlockEntity w) w.reading(out);
        if (level.getBlockEntity(pos) instanceof dev.concord.power.WindmillBlockEntity m) m.reading(out);
        if (level.getBlockEntity(pos) instanceof dev.concord.power.PulleyBlockEntity r) r.reading(out);
        double into = dev.concord.power.WallBearingBlock.intoRoom(level, pos);
        if (!Double.isNaN(into)) {
            out.line(into >= 0 ? "concord.power.label.into" : "concord.power.label.out_of", dev.concord.power.Readout.value(
                    Component.literal(String.format(java.util.Locale.ROOT, "%.2f kW", Math.abs(into) / 1000))));
        }
        if (Power.apart(level, pos)) {
            out.note(Component.translatable(level.getBlockState(pos).getBlock() instanceof dev.concord.power.FreewheelBlock
                    ? "concord.power.overrunning" : "concord.power.slipping"), net.minecraft.ChatFormatting.YELLOW);
        }
        for (Component line : out.lines()) player.sendSystemMessage(line);
        BlockPos blocker = level.getBlockEntity(pos) instanceof dev.concord.power.WheelBlockEntity w ? w.blocker()
                : level.getBlockEntity(pos) instanceof dev.concord.power.WindmillBlockEntity m ? m.blocker() : null;
        if (blocker != null) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                    new dev.concord.network.HighlightPayload(java.util.List.of(blocker), true));
        }
        return InteractionResult.CONSUME;
    }

    @Override
    public net.minecraft.world.InteractionResultHolder<net.minecraft.world.item.ItemStack> use(net.minecraft.world.level.Level level,
            net.minecraft.world.entity.player.Player player, net.minecraft.world.InteractionHand hand) {
        net.minecraft.world.item.ItemStack stack = player.getItemInHand(hand);
        if (!player.isShiftKeyDown()) return net.minecraft.world.InteractionResultHolder.pass(stack);
        if (player instanceof ServerPlayer sp) pin(sp);
        return net.minecraft.world.InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    /** Sneak and use: the stress view stays up with the tachometer put away, until done again. */
    private static void pin(ServerPlayer player) {
        boolean on = Power.togglePin(player);
        player.displayClientMessage(Component.translatable(on ? "concord.power.pinned" : "concord.power.unpinned"), true);
    }

    public static dev.concord.power.Readout reading(ServerLevel level, BlockPos pos) {
        dev.concord.power.Readout out = new dev.concord.power.Readout(level.getBlockState(pos).getBlock().getName());
        Network n = Power.networkAt(level, pos);
        if (n == null) return out.note(Component.translatable("concord.power.none"), net.minecraft.ChatFormatting.GRAY);
        if (n.jammed()) {
            out.note(Component.translatable("concord.power.jammed"), net.minecraft.ChatFormatting.RED);
            return out.line("concord.power.label.network", dev.concord.power.Readout.value(Component.translatable("concord.power.parts", n.size())));
        }
        long id = pos.asLong();
        Map<Long, Double> loads = n.loads();
        long rpm = Math.round(n.speed(id) * 60 / (2 * Math.PI));
        double torque = Power.carried(n, id, loads), rating = n.rating(id);
        out.line("concord.power.label.speed", dev.concord.power.Readout.value(Component.translatable("concord.power.rpm", rpm)));
        if (!(rating > 0) || Double.isInfinite(rating)) {
            out.line("concord.power.label.torque", dev.concord.power.Readout.value(Component.translatable("concord.power.nm", Math.round(torque))));
        } else {
            out.line("concord.power.label.torque", dev.concord.power.Readout.value(
                    Component.translatable("concord.power.of_rating", Math.round(torque), Math.round(rating))).append(" ")
                    .append(dev.concord.power.Readout.percent(loads.getOrDefault(id, 0.0))));
        }
        return out.line("concord.power.label.network", dev.concord.power.Readout.value(Component.translatable("concord.power.parts", n.size())));
    }

    @Override
    public void appendHoverText(net.minecraft.world.item.ItemStack stack, TooltipContext context, java.util.List<Component> tooltip,
                                net.minecraft.world.item.TooltipFlag flag) {
        tooltip.add(KineticBlock.tip("tachometer").copy().withStyle(net.minecraft.ChatFormatting.GRAY));
    }
}
