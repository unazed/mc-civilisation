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
        BlockPos pos = context.getClickedPos();
        if (!(level.getBlockState(pos).getBlock() instanceof KineticBlock)) return InteractionResult.PASS;
        player.sendSystemMessage(reading(level, pos));
        if (level.getBlockEntity(pos) instanceof dev.concord.power.WheelBlockEntity w) {
            player.sendSystemMessage(w.reading());
            if (w.blocker() != null) {
                net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,
                        new dev.concord.network.HighlightPayload(java.util.List.of(w.blocker()), true));
            }
        }
        return InteractionResult.CONSUME;
    }

    public static Component reading(ServerLevel level, BlockPos pos) {
        Network n = Power.networkAt(level, pos);
        if (n == null) return Component.translatable("concord.power.none");
        Component name = level.getBlockState(pos).getBlock().getName();
        if (n.jammed()) return Component.translatable("concord.power.jammed_at", name, n.size());
        long id = pos.asLong();
        Map<Long, Double> loads = n.loads();
        long rpm = Math.round(n.speed(id) * 60 / (2 * Math.PI));
        double torque = Power.carried(n, id, loads), rating = n.rating(id);
        if (!(rating > 0) || Double.isInfinite(rating)) {
            return Component.translatable("concord.power.reading_unrated", name, rpm, Math.round(torque), n.size());
        }
        return Component.translatable("concord.power.reading", name, rpm, Math.round(torque), Math.round(rating),
                Math.round(100 * loads.getOrDefault(id, 0.0)), n.size());
    }
}
