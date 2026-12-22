package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.Professions;
import dev.concord.sim.Since;
import dev.concord.sim.Tools;
import dev.concord.sim.Works;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A workplace's tools (sim/Tools; the owner's design, 2026-12-22: no controller of their own, a
 * workplace imports them as it imports anything, and without one its people work at the rate they
 * always did). Each worker has one, kept with the workplace's settings (ConcordData.Kept.tools, by
 * villager): drawn from a stockpile it takes from while they're on shift, worn by their time on
 * shift, gone when spent. One whose worker has left is the next worker's. With a body or without:
 * it all hangs off {@link WorkPlan#worked}.
 */
public final class Toolkits {
    private Toolkits() {
    }

    /** How often a worker with no tool looks for one (ticks). */
    private static final long LOOK = 200;
    private static final Map<String, Since> LOOKED = new HashMap<>();

    public static void clear() {
        LOOKED.clear();
    }

    /** The work done at a workplace (its kind's profession's), or null. */
    public static Works.Work work(ServerLevel level, BlockPos at) {
        Professions.Profession p = Jobs.worked(level, at);
        return p == null ? null : p.work();
    }

    /** How much quicker a villager works at a place for the tool they have there (none: 1). */
    public static double speed(ServerLevel level, ConcordData data, VillagerRecord v, BlockPos at) {
        if (at == null) return 1;
        Tools.Held held = data.tool(SettlementService.dimensionId(level), at, v.id());
        return held == null ? 1 : Tools.speed(held, work(level, at));
    }

    /** A pass on shift: their tool wears; with none (or it just went), they look for one. */
    public static void worked(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long ticks) {
        Works.Work work = work(level, at);
        List<Tools.Tool> kinds = Tools.forWork(work);
        if (kinds.isEmpty()) return;
        String dim = SettlementService.dimensionId(level);
        Tools.Held held = data.tool(dim, at, v.id());
        if (held != null) {
            held = held.worn(ticks);
            data.setTool(dim, at, v.id(), held);
            if (held != null) return;
        }
        Since looked = LOOKED.computeIfAbsent(dim + "|" + at.asLong() + "|" + v.id(), k -> new Since());
        long now = level.getGameTime();
        if (!looked.due(now, LOOK)) return;
        looked.mark(now);
        if (!inherit(data, s, dim, v, at)) draw(level, data, s, dim, v, at, kinds);
    }

    /** A tool left by someone who no longer works here becomes theirs. */
    private static boolean inherit(ConcordData data, Settlement s, String dim, VillagerRecord v, BlockPos at) {
        Map<UUID, Tools.Held> all = data.tools(dim, at);
        if (all.isEmpty()) return false;
        Set<UUID> here = new HashSet<>();
        for (VillagerRecord w : Jobs.workersOf(data, s, at)) here.add(w.id());
        for (Map.Entry<UUID, Tools.Held> e : all.entrySet()) {
            if (here.contains(e.getKey())) continue;
            Tools.Held left = e.getValue();
            data.setTool(dim, at, e.getKey(), null);
            data.setTool(dim, at, v.id(), left);
            return true;
        }
        return false;
    }

    /** The best tool a stockpile it takes from has, taken out for them. */
    private static void draw(ServerLevel level, ConcordData data, Settlement s, String dim, VillagerRecord v, BlockPos at, List<Tools.Tool> kinds) {
        Map<String, Long> stock = Economy.stock(level, data, s);
        for (Tools.Tool kind : kinds) {
            if (stock.getOrDefault(kind.item(), 0L) <= 0) continue;
            Item item = Planting.item(kind.item());
            for (Stockpile sp : Logistics.sources(level, data, s, at, kind.item())) {
                ItemStack taken = sp.extract(new ItemStack(item), 1);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), EconomyData.USE);
                data.setTool(dim, at, v.id(), Tools.fresh(kind));
                return;
            }
        }
    }

    /** A worker's tool there, for the screens. */
    public static dev.concord.network.StaffView.Tool view(ServerLevel level, ConcordData data, VillagerRecord v, BlockPos at) {
        Tools.Held held = data.tool(SettlementService.dimensionId(level), at, v.id());
        return held == null ? dev.concord.network.StaffView.Tool.NONE
                : new dev.concord.network.StaffView.Tool(held.item(), (float) held.share(), (float) Tools.speed(held, work(level, at)));
    }

    // ---- as imports (Logistics adds these to whatever the kind's Freight says) ----

    /** The tools a workplace takes (item ids). */
    public static List<String> imports(ServerLevel level, BlockPos at) {
        List<String> out = new ArrayList<>();
        for (Tools.Tool t : Tools.forWork(work(level, at))) out.add(t.item());
        return out;
    }

    /** Whether an item is a tool this workplace takes. */
    public static boolean takes(ServerLevel level, BlockPos at, String item) {
        Tools.Tool t = Tools.of(item);
        Works.Work work = t == null ? null : work(level, at);
        return work != null && t.work().id().equals(work.id());
    }

    /** How many it's short of: its workers without one (asked of its best kind). */
    public static Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
        List<Tools.Tool> kinds = Tools.forWork(work(level, at));
        if (kinds.isEmpty()) return Map.of();
        Map<UUID, Tools.Held> all = data.tools(SettlementService.dimensionId(level), at);
        int without = 0;
        for (VillagerRecord w : Jobs.workersOf(data, s, at)) if (!all.containsKey(w.id())) without++;
        return Map.of(kinds.get(0).item(), (double) without);
    }
}
