package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.ColonyEcon;
import dev.concord.data.EconomyData.SettlementEcon;
import dev.concord.data.EconomyData.WageLine;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.network.AdminSnapshotPayload.LineView;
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
 * paid from the stockpiles at the day's close. The admin menu's Wages page.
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
            for (WageLine l : se.wages.getOrDefault(prof, List.of())) {
                ItemStack st = new ItemStack(Economy.item(l.item()));
                boolean wanted = Economy.wanted(prof, st);
                double each = Economy.value(level, data, ce, s, stock, l.item())
                        * (wanted ? 1 : dev.concord.ConcordConfig.WAGE_UNWANTED.get());
                lines.add(new LineView(l.item(), l.count(), wanted, each));
                basket += each * l.count();
            }
            int workers = 0;
            double going = 0, offered = 0, pay = 0;
            for (VillagerRecord v : data.villagersOf(s)) {
                if (!prof.equals(Economy.profession(level, data, v))) continue;
                workers++;
                dev.concord.sim.econ.PayModule.Owed o = Economy.owed(level, data, v, mv);
                going += o.going();
                offered += o.meals() + basket;
                pay += Economy.payFactor(level.getServer(), v);
            }
            if (workers > 0) {
                going /= workers;
                offered /= workers;
                pay /= workers;
            }
            out.add(new ProfessionView(prof, workers, going, offered, workers > 0 ? pay : -1, lines));
        }
        List<String> options = stock.entrySet().stream().filter(e -> e.getValue() > 0 && !e.getKey().equals(Mint.COPPER)).map(Map.Entry::getKey).sorted().toList();
        return new WagesView(out, options);
    }

    public static void act(ServerPlayer player, WageActionPayload p) {
        ConcordData data = ConcordData.get(player.server);
        Settlement s = data.settlement(p.settlement()).orElse(null);
        if (s == null || !data.colony(s.colonyId()).map(c -> c.owner().equals(player.getUUID())).orElse(false)) return;
        if (!PROFESSIONS.contains(p.profession())) return;
        EconomyData eco = EconomyData.get(player.server);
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
