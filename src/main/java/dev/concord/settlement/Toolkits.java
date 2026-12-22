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
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TieredItem;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * A workplace's tools (sim/Tools; the owner's design, 2026-12-22: no controller of their own, a
 * workplace imports them as it imports anything, and without one its people work at the rate they
 * always did). Any tool of the right sort will do (his ask): a pickaxe for mining, an axe for
 * forestry, a hoe for farming, by the game's own item tags, so vanilla's and other mods' count;
 * how good one is comes of its material's speed and its uses. Each worker has one, kept with the
 * workplace's settings (ConcordData.Kept.tools, by villager): drawn from a stockpile it takes from
 * while they're on shift (the quickest there is, used or new), worn by their time on shift, gone
 * when spent. One whose worker has left is the next worker's. With a body or without: it all hangs
 * off {@link WorkPlan#worked}.
 */
public final class Toolkits {
    private Toolkits() {
    }

    /** The tag an item wears to be a work's tool. */
    private static final Map<String, TagKey<Item>> SORTS = Map.of(
            Works.MINING.id(), ItemTags.PICKAXES,
            Works.FORESTRY.id(), ItemTags.AXES,
            Works.FARMING.id(), ItemTags.HOES);

    /** Where a workplace's tools it may not take are kept (ConcordData.Kept.allowed: none kept, it may take any). */
    public static final String DENIED = "concord:tools_denied";

    /**
     * Whether a stack is the settlement's to take: not one enchanted or given a name (the owner's
     * rule, 2026-12-22: that's somebody's own, whatever the list says).
     */
    public static boolean plain(ItemStack stack) {
        return !stack.isEnchanted() && !stack.has(net.minecraft.core.component.DataComponents.CUSTOM_NAME);
    }

    /** The tools a workplace may not take (item ids). */
    public static List<String> denied(ServerLevel level, ConcordData data, BlockPos at) {
        List<String> d = data.allowed(SettlementService.dimensionId(level), at, DENIED);
        return d == null ? List.of() : d;
    }

    /** A tool ticked or unticked on a workplace's screen (by someone who may build there, standing near). */
    public static void act(net.minecraft.server.level.ServerPlayer player, ServerLevel level, dev.concord.network.GroupPayload p) {
        if (!takes(level, p.structure(), p.item())) return;
        ConcordData data = ConcordData.get(level.getServer());
        String dim = SettlementService.dimensionId(level);
        var s = data.claimOwner(dim, net.minecraft.world.level.ChunkPos.asLong(p.structure()));
        if (s.isEmpty() || !SettlementService.canBuild(player, data, s.get())) return;
        List<String> next = new java.util.ArrayList<>(denied(level, data, p.structure()));
        next.remove(p.item());
        if (p.action().equals("deny")) next.add(p.item());
        data.setAllowed(dim, p.structure(), DENIED, next);
    }

    /**
     * The tools a workplace could take, quickest first: those of its sort in the stockpiles it draws
     * from (the settlement's to take), and any it may not take, there or not. None: its work has no tools.
     */
    public static List<dev.concord.network.StaffView.Choice> choices(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
        Works.Work work = work(level, at);
        if (!tooled(work)) return List.of();
        List<String> denied = denied(level, data, at);
        Map<String, Long> held = new java.util.TreeMap<>();
        for (String d : denied) held.put(d, 0L);
        for (BlockPos c : Logistics.sourcePlaces(level, data, s, at)) {
            Stockpile.open(level, c).ifPresent(sp -> {
                for (var e : sp.view().entries()) {
                    if (e.count() > 0 && fits(e.item().getItem(), work) && plain(e.item())) held.merge(Planting.id(e.item().getItem()), e.count(), Long::sum);
                }
            });
        }
        List<dev.concord.network.StaffView.Choice> out = new java.util.ArrayList<>();
        held.forEach((item, n) -> out.add(new dev.concord.network.StaffView.Choice(item, !denied.contains(item),
                (float) Tools.speed(digs(Planting.item(item))), n)));
        out.sort(java.util.Comparator.comparingDouble((dev.concord.network.StaffView.Choice c) -> -c.speed()));
        return out;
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

    /** Whether a work has tools at all. */
    public static boolean tooled(Works.Work work) {
        return work != null && SORTS.containsKey(work.id());
    }

    /** Whether an item is a tool for a work: of its sort, and one that wears. */
    public static boolean fits(Item item, Works.Work work) {
        TagKey<Item> sort = work == null ? null : SORTS.get(work.id());
        if (sort == null || item == null) return false;
        ItemStack one = new ItemStack(item);
        return one.is(sort) && one.isDamageableItem();
    }

    /** How fast an item's material digs (one made its own way: as stone). */
    private static double digs(Item item) {
        return item instanceof TieredItem t ? t.getTier().getSpeed() : Tools.PLAIN_SPEED;
    }

    /** A stack taken up as a worker's tool. */
    private static Tools.Held taken(ItemStack stack, Works.Work work) {
        return Tools.taken(Planting.id(stack.getItem()), work, digs(stack.getItem()), stack.getMaxDamage(), stack.getDamageValue());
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
        if (!tooled(work)) return;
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
        if (!inherit(data, s, dim, v, at)) draw(level, data, s, dim, v, at, work);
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

    /** The quickest tool of its sort the stock has, taken out of a stockpile it draws from for them. */
    private static void draw(ServerLevel level, ConcordData data, Settlement s, String dim, VillagerRecord v, BlockPos at, Works.Work work) {
        List<Item> kinds = new java.util.ArrayList<>();
        List<String> denied = denied(level, data, at);
        for (Map.Entry<String, Long> e : Economy.stock(level, data, s).entrySet()) {
            if (e.getValue() <= 0 || denied.contains(e.getKey())) continue;
            Item item = Planting.item(e.getKey());
            if (fits(item, work)) kinds.add(item);
        }
        kinds.sort(java.util.Comparator.comparingDouble((Item i) -> -digs(i)));
        for (Item item : kinds) {
            for (Stockpile sp : Logistics.sources(level, data, s, at, Planting.id(item))) {
                ItemStack taken = sp.extractOne(item, Toolkits::plain);
                if (taken.isEmpty()) continue;
                Economy.drew(level.getServer(), s, taken, taken.getCount(), EconomyData.USE);
                Tools.Held held = taken(taken, work);
                if (held.left() > 0) data.setTool(dim, at, v.id(), held);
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

    // ---- as an import (Logistics adds it to whatever the kind's Freight says) ----

    /** Its tools as one import (Logistics.TOOLS), where its work has any. */
    public static List<String> imports(ServerLevel level, BlockPos at) {
        return tooled(work(level, at)) ? List.of(Logistics.TOOLS) : List.of();
    }

    /** Whether an item is a tool this workplace takes. */
    public static boolean takes(ServerLevel level, BlockPos at, String item) {
        Works.Work work = work(level, at);
        return tooled(work) && fits(Planting.item(item), work);
    }

    /** How many it's short of: its workers without one. */
    public static Map<String, Double> wants(ServerLevel level, ConcordData data, Settlement s, BlockPos at) {
        if (!tooled(work(level, at))) return Map.of();
        Map<UUID, Tools.Held> all = data.tools(SettlementService.dimensionId(level), at);
        int without = 0;
        for (VillagerRecord w : Jobs.workersOf(data, s, at)) if (!all.containsKey(w.id())) without++;
        return Map.of(Logistics.TOOLS, (double) without);
    }
}
