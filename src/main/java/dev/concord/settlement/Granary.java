package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.Settlement;
import dev.concord.network.GranaryActionPayload;
import dev.concord.network.GranaryViewPayload;
import dev.concord.sim.Market;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The Granary: a Stockpile accessory (inside its working space or lining it, like a container),
 * unlocked by the Granary tech. It runs the Town Hall's meals: whether they're served at all (people with coin
 * buy their own), and what a serving of each food is, in half items;
 * and it shows each food's demand, days of cover and value.
 */
public final class Granary {
    private Granary() {
    }

    /** The settlement this Granary serves, if it's usable by this player; says why not otherwise (when tell). */
    private static Optional<Settlement> usable(ServerPlayer player, ServerLevel level, ConcordData data, BlockPos pos, boolean tell) {
        Optional<Settlement> s = Accessories.stockpileOf(level, data, pos);
        Component why = null;
        if (s.isEmpty()) why = Component.translatable("concord.granary.outside");
        else if (!SettlementService.canBuild(player, data, s.get())) why = Component.translatable("concord.claim.protected", s.get().name());
        else if (!Economy.granary(data, s.get())) why = Component.translatable("concord.granary.not_researched");
        if (why != null) {
            if (tell) player.displayClientMessage(why, true);
            return Optional.empty();
        }
        return s;
    }

    public static void open(ServerPlayer player, ServerLevel level, BlockPos pos) {
        ConcordData data = ConcordData.get(level.getServer());
        usable(player, level, data, pos, true).ifPresent(s -> PacketDistributor.sendToPlayer(player, view(level, data, s, pos)));
    }

    public static void refresh(ServerPlayer player, ServerLevel level, BlockPos pos) {
        ConcordData data = ConcordData.get(level.getServer());
        usable(player, level, data, pos, false).ifPresent(s -> PacketDistributor.sendToPlayer(player, view(level, data, s, pos)));
    }

    /** One half-item step (or several) on a food's portion. Starts from the standard, rounded to the step. */
    public static void adjust(ServerPlayer player, BlockPos pos, String item, int steps) {
        if (!(player.level() instanceof ServerLevel level) || !level.isLoaded(pos)) return;
        ConcordData data = ConcordData.get(level.getServer());
        Optional<Settlement> s = usable(player, level, data, pos, true);
        if (s.isEmpty() || steps == 0) return;
        if (item.equals(GranaryActionPayload.MEALS)) {
            EconomyData eco = EconomyData.get(level.getServer());
            eco.settlement(s.get().id()).hallShut = steps < 0;
            eco.setDirty();
            PacketDistributor.sendToPlayer(player, view(level, data, s.get(), pos));
            return;
        }
        ItemStack food = new ItemStack(Economy.item(item));
        if (food.isEmpty() || Meals.points(level, food) <= 0) return;
        double now = Economy.portion(level, data, s.get(), food);
        double half = now * 2;
        double next;
        if (Math.abs(half - Math.rint(half)) < 1e-9) next = (Math.rint(half) + steps) / 2.0;
        else if (steps > 0) next = (Math.ceil(half) + steps - 1) / 2.0; // an off-step standard snaps to the step first
        else next = (Math.floor(half) + steps + 1) / 2.0;
        Economy.setPortion(level.getServer(), s.get(), item, next);
        PacketDistributor.sendToPlayer(player, view(level, data, s.get(), pos));
    }

    public static GranaryViewPayload view(ServerLevel level, ConcordData data, Settlement s, BlockPos pos) {
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = Economy.stock(level, data, s), hall = Economy.pantry(level, data, s);
        Set<String> foods = new LinkedHashSet<>();
        for (Map.Entry<String, Long> e : stock.entrySet()) {
            if (e.getValue() > 0 && Meals.points(level, new ItemStack(Economy.item(e.getKey()))) > 0) foods.add(e.getKey());
        }
        foods.addAll(se.portions.keySet());
        for (Map.Entry<String, double[]> e : se.demand.entrySet()) if (e.getValue()[EconomyData.MEAL] > 0) foods.add(e.getKey());
        List<GranaryViewPayload.Row> rows = new ArrayList<>();
        for (String id : foods) {
            ItemStack food = new ItemStack(Economy.item(id));
            double pts = Meals.points(level, food);
            if (food.isEmpty() || pts <= 0) continue;
            double portion = Economy.portion(level, data, s, food);
            double standard = Economy.standardPortion(level, food);
            long have = stock.getOrDefault(id, 0L);
            double[] d = Economy.demand(se, id);
            double perDay = d[0] + d[1] + d[2];
            double cover = perDay > 0 ? Market.cover(have, perDay) : -1;
            rows.add(new GranaryViewPayload.Row(id, have, Math.min(have, hall.getOrDefault(id, 0L)),
                    new GranaryViewPayload.Portion(portion, standard, portion * pts / Economy.mealPoints(), se.portions.containsKey(id)),
                    new GranaryViewPayload.Market(List.of(d[0], d[1], d[2]), cover, Economy.labour(level, ce, id),
                            Economy.scarcity(se, stock, id), Economy.workedChain(ce, id))));
        }
        return new GranaryViewPayload(pos, new GranaryViewPayload.Header(s.name(), Economy.servingsHeld(level, data, s),
                Economy.mealsPerDay(level, data, s), !se.hallShut, Markets.sellsFood(level, data, s)), rows);
    }
}
