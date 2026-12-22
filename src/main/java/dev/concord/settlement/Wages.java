package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.EconomyData.WageLine;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.AdminSnapshotPayload.LineView;
import dev.concord.network.AdminSnapshotPayload.LowestView;
import dev.concord.network.AdminSnapshotPayload.ProfessionView;
import dev.concord.network.AdminSnapshotPayload.WagesView;
import dev.concord.network.WageActionPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Wage baskets: per settlement and profession, goods each worker gets a day on top of being fed,
 * paid from the stockpiles at the day's close; or, for a profession the chief
 * puts on it, so many of the settlement's own coins (Purses). The admin menu's Wages page.
 */
public final class Wages {
    public static final List<String> PROFESSIONS = dev.concord.sim.Professions.ids();
    private static final int MAX_LINES = 6;

    private Wages() {
    }

    public static WagesView view(ServerLevel level, ConcordData data, Settlement s) {
        EconomyData eco = EconomyData.get(level.getServer());
        SettlementEcon se = eco.settlement(s.id());
        ColonyEcon ce = eco.colony(s.colonyId());
        Map<String, Long> stock = Economy.stock(level, data, s);
        double mv = Economy.mealValue(level, data, s);
        List<ProfessionView> out = new ArrayList<>();
        for (String prof : PROFESSIONS) {
            List<LineView> lines = new ArrayList<>();
            double basket = 0;
            Integer coins = se.coinWages.get(prof);
            double coin = coins == null ? 0 : Economy.coinValue(level, data, s);
            if (coins == null) for (WageLine l : se.wages.getOrDefault(prof, List.of())) {
                ItemStack st = new ItemStack(Economy.item(l.item()));
                boolean wanted = Economy.wanted(prof, st);
                double each = Economy.value(level, data, ce, s, stock, l.item())
                        * (wanted ? 1 : dev.concord.ConcordConfig.WAGE_UNWANTED.get());
                lines.add(new LineView(l.item(), l.count(), wanted, each, false, 0));
                basket += each * l.count();
            }
            int workers = 0;
            double going = 0, offered = 0, pay = 0, autos = 0;
            for (VillagerRecord v : data.villagersOf(s)) {
                if (!prof.equals(Economy.profession(level, data, v))) continue;
                workers++;
                dev.concord.sim.econ.PayModule.Owed o = Economy.owed(level, data, v, mv);
                going += o.going();
                int auto = coins == null ? 0 : auto(level, ce, o, Purses.count(eco.villager(v.id())));
                autos += auto;
                offered += o.meals() + basket + coin * (coins == null ? 0 : coins == AUTO ? auto : coins);
                pay += Economy.payFactor(level.getServer(), v);
            }
            if (workers > 0) {
                going /= workers;
                offered /= workers;
                pay /= workers;
                autos /= workers;
            }
            if (coins != null) {
                int auto = (int) Math.round(autos);
                lines.add(new LineView(Mint.COPPER, coins == AUTO ? auto : coins, true, coin, coins == AUTO, auto));
            }
            out.add(new ProfessionView(prof, workers, going, offered, workers > 0 ? pay : -1, lines));
        }
        List<String> options = stock.entrySet().stream().filter(e -> e.getValue() > 0 && !Mint.coin(e.getKey())).map(Map.Entry::getKey).sorted().toList();
        return new WagesView(out, options, Markets.working(level, data, s) || !se.coinWages.isEmpty(), lowest(level, data, eco, s, se));
    }

    /**
     * Who the last payday gave the fewest coins, against what a day's food costs them, once there's a market to spend them at.
     * Someone on a basket gets none, which only matters when they have to buy their food.
     */
    static LowestView lowest(ServerLevel level, ConcordData data, EconomyData eco, Settlement s, SettlementEcon se) {
        if (se.coinWages.isEmpty() || !Markets.working(level, data, s)) return LowestView.NONE;
        double meal = se.hallShut ? Markets.mealCoins(level, data, s) : 0;
        LowestView out = LowestView.NONE;
        for (VillagerRecord v : data.villagersOf(s)) {
            String prof = Economy.profession(level, data, v);
            int paid = eco.villager(v.id()).paid;
            if (prof == null || paid < 0 || !se.hallShut && !se.coinWages.containsKey(prof)) continue;
            int food = meal < 0 ? -1 : (int) Math.ceil(meal * Economy.mealsPerDay(level, data, v) - 1e-9);
            if (out == LowestView.NONE || paid < out.coins() || paid == out.coins() && food > out.food()) out = new LowestView(v.name(), prof, paid, food);
        }
        return out;
    }

    /** The most coins a day a profession can be paid. */
    private static final int MOST_COINS = 9999;
    /** A coin wage worked out each payday (in place of a number of coins). */
    static final int AUTO = 0;

    /**
     * Coins that make up what the meals a worker was given leave of the going wage (PayModule.coins). A coin's reckoned at the work in it, not
     * at what it's lately bought: a bare market would otherwise have everyone paid more, and it emptied faster.
     */
    static int auto(ServerLevel level, ColonyEcon ce, dev.concord.sim.econ.PayModule.Owed owed, long purse) {
        return dev.concord.sim.econ.PayModule.coins(owed, Markets.made(level, ce), purse, dev.concord.ConcordConfig.FATIGUE_BASELINE.get(), MOST_COINS);
    }

    /**
     * A change to or of a profession's wage in coin (false: it isn't one). Put on coin, it's worked out each
     * payday until a number's set; the basket's kept for going back to.
     */
    private static boolean coins(ServerPlayer player, ConcordData data, EconomyData eco, Settlement s, WageActionPayload p) {
        SettlementEcon se = eco.settlement(s.id());
        boolean on = se.coinWages.containsKey(p.profession());
        switch (p.action()) {
            case "basket" -> se.coinWages.remove(p.profession());
            case "coin" -> {
                ServerLevel level = Villagers.levelOf(player.server, s.dimension());
                if (!on && level != null && Markets.working(level, data, s)) se.coinWages.put(p.profession(), AUTO);
            }
            case "auto" -> {
                if (on) se.coinWages.put(p.profession(), AUTO);
            }
            case "set" -> {
                if (on) se.coinWages.put(p.profession(), Math.max(1, Math.min(MOST_COINS, p.index())));
            }
            default -> {
                return on;
            }
        }
        return true;
    }

    public static void act(ServerPlayer player, WageActionPayload p) {
        ConcordData data = ConcordData.get(player.server);
        Settlement s = data.settlement(p.settlement()).orElse(null);
        if (s == null || !data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(false)) return;
        if (!PROFESSIONS.contains(p.profession())) return;
        EconomyData eco = EconomyData.get(player.server);
        if (coins(player, data, eco, s, p)) {
            eco.setDirty();
            return;
        }
        List<WageLine> lines = new ArrayList<>(eco.settlement(s.id()).wages.getOrDefault(p.profession(), List.of()));
        int i = p.index();
        boolean valid = i >= 0 && i < lines.size();
        switch (p.action()) {
            case "add" -> {
                if (lines.size() < MAX_LINES && !Economy.item(p.item()).getDefaultInstance().isEmpty()) lines.add(new WageLine(p.item(), 1));
            }
            case "item" -> {
                if (valid && !Economy.item(p.item()).getDefaultInstance().isEmpty()) lines.set(i, new WageLine(p.item(), lines.get(i).count()));
            }
            case "more", "less" -> {
                if (valid) {
                    int step = (p.action().equals("more") ? 1 : -1) * (p.big() ? 8 : 1);
                    lines.set(i, new WageLine(lines.get(i).item(), Math.max(1, Math.min(256, lines.get(i).count() + step))));
                }
            }
            case "remove" -> {
                if (valid) lines.remove(i);
            }
            default -> {
                return;
            }
        }
        if (lines.isEmpty()) eco.settlement(s.id()).wages.remove(p.profession());
        else eco.settlement(s.id()).wages.put(p.profession(), lines);
        eco.setDirty();
    }
}
