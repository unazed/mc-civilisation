package dev.concord.item;

import dev.concord.data.Colony;
import dev.concord.data.ConcordData;
import dev.concord.settlement.Mines;
import dev.concord.sim.mining.Geology.Lode;
import dev.concord.sim.mining.Reading;
import net.minecraft.world.item.ItemStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ChunkPos;

import java.util.List;
import java.util.Locale;

/**
 * Right-click a block to read the ground under it: what the chunk holds beyond the traces every
 * chunk has, each on the verbal scale. A mineral the player's colony can't read yet shows in signs.
 * The colony remembers the chunk as it was, and its scholars start on any mineral new to them.
 */
public class ProspectorsPickItem extends Item implements Carded {
    private static final int COOLDOWN = 20;

    public ProspectorsPickItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player) || !(context.getLevel() instanceof ServerLevel level)) {
            return InteractionResult.sidedSuccess(context.getLevel().isClientSide);
        }
        ChunkPos chunk = new ChunkPos(context.getClickedPos());
        Colony colony = ConcordData.get(level.getServer()).colonyOf(player.getUUID()).orElse(null);
        if (colony != null) Mines.survey(level, colony, chunk);
        List<Lode> lodes = Mines.lodes(level, chunk);
        level.playSound(null, context.getClickedPos(), SoundEvents.STONE_HIT, SoundSource.PLAYERS, 1f, 0.8f);
        player.getCooldowns().addCooldown(this, COOLDOWN);
        boolean any = false;
        for (Lode l : lodes) {
            Reading r = Reading.of(l.now());
            if (r == Reading.TRACE) continue;
            if (!any) player.sendSystemMessage(Component.translatable("concord.pick.found", chunk.x, chunk.z));
            any = true;
            player.sendSystemMessage(Component.translatable("concord.pick.line", Mines.name(colony, l.mineral()),
                    Component.translatable("concord.reading." + r.name().toLowerCase(Locale.ROOT))));
        }
        if (!any) player.sendSystemMessage(Component.translatable("concord.pick.traces"));
        double down = context.getClickedPos().getY() + 1 - dev.concord.liquid.Wells.level(level, chunk);
        player.sendSystemMessage(Component.translatable("concord.pick.water", Math.max(0, Math.round(down))));
        return InteractionResult.SUCCESS;
    }

    @Override
    public void card(Card card, ItemStack stack) {
        card.does(Card.Button.USE, "prospect");
    }
}
