package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.network.MarketPayload;
import dev.concord.sim.History;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads a settlement's market history for its owner, one commodity at a time: the Market page's
 * view, and later the export's source.
 */
public final class MarketHistory {
    private MarketHistory() {
    }

    /** Whether an item's listed: one that exists, and a good rather than a coin. */
    private static boolean listed(String item) {
        var id = net.minecraft.resources.ResourceLocation.tryParse(item);
        return id != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(id) && !Mint.coin(item);
    }

    public static void send(ServerPlayer player, java.util.UUID settlement, String item) {
        ConcordData data = ConcordData.get(player.server);
        Settlement s = data.settlement(settlement).orElse(null);
        if (s == null || !data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(false)) return;
        History h = EconomyData.get(player.server).settlement(s.id()).history;
        // Not one whose item is gone (renamed, or its mod taken out): its history fades by itself.
        List<String> items = h.items().stream().filter(MarketHistory::listed).toList();
        String pick = items.contains(item) ? item : items.isEmpty() ? "" : items.get(0);
        MarketPayload.Ring hours = pick.isEmpty() ? MarketPayload.Ring.EMPTY : new MarketPayload.Ring(h.lastHour, floats(h.hours(pick)));
        MarketPayload.Ring days = pick.isEmpty() ? MarketPayload.Ring.EMPTY : new MarketPayload.Ring(h.lastDay, floats(h.dayValues(pick)));
        MarketPayload.Now now = new MarketPayload.Now(0, 0);
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        if (!pick.isEmpty() && s.dimension().equals(SettlementService.dimensionId(level)) && level.isLoaded(s.townHall())) {
            now = new MarketPayload.Now(Economy.stock(level, data, s).getOrDefault(pick, 0L), Economy.inWork(level, data, s).getOrDefault(pick, 0L));
        }
        PacketDistributor.sendToPlayer(player, new MarketPayload(s.id(), items, pick, hours, days, now));
        var se = EconomyData.get(player.server).settlement(s.id());
        PacketDistributor.sendToPlayer(player, new dev.concord.network.MarketMealsPayload(s.id(), se.mealLast, se.mealsInOrder()));
    }

    private static List<Float> floats(float[] v) {
        List<Float> out = new ArrayList<>(v.length);
        for (float f : v) out.add(f);
        return out;
    }
}
