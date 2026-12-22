package dev.concord.settlement;

import dev.concord.data.ConcordData;
import dev.concord.sim.Professions;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.List;
import java.util.Map;

/**
 * A shopkeeper's part of the work (WorkPlan has the rest), at a market (Markets): what's fetched goes on
 * the shelves, what's been taken off the list goes back to the stockpiles, a good the shelves are short
 * of is fetched, an armful of all that are at once; and the rest of the shift they're behind the counter, where they
 * buy their own things too (the market's shut whenever they're off).
 */
public final class ShopkeeperWork extends WorkPlan {
    /** A while at the counter, before a breather and a look at the shelves. */
    private static final double SERVE_TICKS = 300;

    private final Duty serving = duty("serving", t -> {
        for (BlockPos c : Markets.fittings(t.level(), t.here()).counters()) {
            Access.Destination to = skipped(t.level(), c) ? null : Markets.counter(t.level(), c, false);
            if (to != null) return to;
        }
        return blocked("unreachable");
    }, stay(SERVE_TICKS, t -> true, (t, ticks) -> Shopping.own(t.level(), t.data(), t.s(), t.v(), t.here())));

    private final List<Duty> duties = List.of(
            duty("stocking", this::shelf, once(this::stock)),
            HAUL,
            duty("clearing", this::dropped, once(t -> {
                t.hands().carry(Stores.take(t.level(), target.key(), t.hands().room(), x -> off(t).contains(Planting.id(x.getItem()))));
                t.hands().gesture();
                Markets.changed(t.level(), t.here());
            })),
            duty("fetching", this::source, once(this::fetch)),
            serving);

    @Override
    public Professions.Profession profession() {
        return Professions.SHOPKEEPER;
    }

    @Override
    protected List<Duty> duties(Turn t) {
        return duties;
    }

    /** Behind the counter means behind it, not across it. */
    @Override
    public double reach() {
        return on(serving) ? 0 : super.reach();
    }

    private static boolean sold(Turn t, Item item) {
        ConcordData.Shop shop = shop(t);
        return shop != null && shop.goods.containsKey(Planting.id(item));
    }

    private static ConcordData.Shop shop(Turn t) {
        return t.data().shopOf(SettlementService.dimensionId(t.level()), t.here());
    }

    private static java.util.Set<String> off(Turn t) {
        ConcordData.Shop shop = shop(t);
        return shop == null ? java.util.Set.of() : shop.dropped;
    }

    /** By a shelf with room for something in hand that's sold here: one that has some of it already, if any does. */
    private Access.Destination shelf(Turn t) {
        for (ItemStack in : t.hands().carried()) {
            if (!sold(t, in.getItem())) continue;
            BlockPos best = null;
            for (BlockPos shelf : Markets.fittings(t.level(), t.here()).shelves()) {
                if (skipped(t.level(), shelf) || Stores.room(t.level(), shelf, in) <= 0) continue;
                boolean has = Stores.held(t.level(), shelf, x -> x.is(in.getItem())) > 0;
                if (best == null || has) best = shelf;
                if (has) break;
            }
            Access.Destination by = best == null ? null : Stores.by(t.level(), best);
            if (by != null) return by;
            if (best != null) skip(t.level(), best, SKIP_TICKS);
        }
        return null;
    }

    private void stock(Turn t) {
        int before = t.hands().carriedCount();
        for (ItemStack in : t.hands().carried()) {
            if (!sold(t, in.getItem())) continue;
            for (ItemStack part : t.hands().uncarry(in.getItem(), in.getCount())) {
                ItemStack left = Stores.put(t.level(), target.key(), part);
                if (!left.isEmpty()) t.hands().carry(List.of(left));
            }
        }
        if (t.hands().carriedCount() == before) skip(t.level(), target.key(), SKIP_TICKS);
        else t.hands().gesture();
        Markets.changed(t.level(), t.here());
    }

    /** By a shelf with something on it that's been taken off the list, if the stockpiles have room for it. */
    private Access.Destination dropped(Turn t) {
        java.util.Set<String> off = off(t);
        if (off.isEmpty()) return null;
        for (BlockPos shelf : Markets.fittings(t.level(), t.here()).shelves()) {
            if (skipped(t.level(), shelf)) continue;
            List<ItemStack> load = Stores.peek(t.level(), shelf, t.hands().room(), x -> off.contains(Planting.id(x.getItem())));
            if (load.isEmpty()) continue;
            Access.Destination by = Stores.by(t.level(), shelf);
            if (by != null && Logistics.takesAll(t.level(), t.data(), t.s(), t.here(), load)) return by;
            skip(t.level(), shelf, SKIP_TICKS);
        }
        return null;
    }

    /** By the first stockpile the market draws from with something its shelves are short of. */
    private Access.Destination source(Turn t) {
        for (String good : Markets.lacking(t.level(), t.data(), t.s(), t.here()).keySet()) {
            Item item = Economy.item(good);
            for (BlockPos c : Logistics.sourcePlaces(t.level(), t.data(), t.s(), t.here(), good)) {
                if (skipped(t.level(), c)) continue;
                Stockpile sp = Stockpile.open(t.level(), c).orElse(null);
                if (sp == null || sp.view().entries().stream().noneMatch(e -> e.item().is(item))) continue;
                Access.Destination by = Jobs.stockpileDestination(t.level(), t.data(), t.s(), c);
                if (by != null) return by;
                skip(t.level(), c, SKIP_TICKS);
            }
        }
        return null;
    }

    private void fetch(Turn t) {
        BlockPos from = target.key();
        Stockpile sp = Stockpile.open(t.level(), from).orElse(null);
        int before = t.hands().carriedCount();
        if (sp != null) for (Map.Entry<String, Integer> e : Map.copyOf(Markets.lacking(t.level(), t.data(), t.s(), t.here())).entrySet()) {
            int n = Math.min(e.getValue(), t.hands().room());
            if (n <= 0 || !Logistics.sourcePlaces(t.level(), t.data(), t.s(), t.here(), e.getKey()).contains(from)) continue;
            ItemStack got = sp.extract(new ItemStack(Economy.item(e.getKey())), n);
            if (got.isEmpty()) continue;
            Economy.moved(t.s(), got, got.getCount());
            t.hands().carry(List.of(got));
        }
        if (t.hands().carriedCount() == before) skip(t.level(), from, SKIP_TICKS);
        else t.hands().gesture();
        Markets.changed(t.level(), t.here());
    }
}
