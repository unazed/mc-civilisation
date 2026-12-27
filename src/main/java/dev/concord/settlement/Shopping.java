package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.VillagerEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.coin.Basket;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * Villagers shopping: once a day, off shift, one with coin goes to an open market (an errand: Errands). With
 * more than one open they go where what they'd buy costs least, the walk counted in coin at what their
 * time earns. Food goes in their larder, a few days' worth when it's running low (Economy eats from it); a household
 * thing is owned till it wears out (Household); the rest is used up, as what a wage basket holds is.
 */
public final class Shopping {
    /** They buy food when they've less than this many days of it at home, up to so many. */
    private static final double LOW = 1.5, FULL = 3;
    /** The share of their purse spent on a trip, food aside: the far-sighted hold more back. */
    private static final double THRIFTY = 0.3, SPENDING = 0.4;
    /** What the best off spend of it on top (Finances.ease). */
    private static final double EASY = 0.25;

    private Shopping() {
    }

    private static long day(ServerLevel level) {
        return Math.floorDiv(level.getDayTime(), 24000L);
    }

    static final Errands.Errand ERRAND = new Errands.Errand() {
        @Override
        String doing() {
            return "shopping";
        }

        @Override
        boolean wants(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
            VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
            return !ve.purse.isEmpty() && ve.shopped != day(level) && !Markets.open(level, data, s).isEmpty();
        }

        /** The emptier their larder the harder, from 0.5 with enough in it to 1 with nothing. */
        @Override
        double pull(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
            return 1 - 0.5 * Math.min(1, Math.max(0, Economy.larderDays(level, data, v)) / LOW);
        }

        @Override
        Errands.Trip trip(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long free) {
            return Shopping.trip(level, data, s, v, at, free);
        }

        @Override
        int takes() {
            return 60;
        }

        @Override
        Errands.Trip done(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, Carrier hands, BlockPos market) {
            buy(level, data, s, v, market);
            return null;
        }
    };

    /** The market they'd go to from here, or null: none worth the walk, or no time for it. */
    private static Errands.Trip trip(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at, long free) {
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        double hour = ve.slip.going() > 0 ? ve.slip.going() / Math.max(1, ConcordConfig.FATIGUE_BASELINE.get()) : 0.15;
        double worth = Markets.worth(level, eco.colony(s.colonyId()), eco.settlement(s.id()));
        double need = need(level, data, v), ease = ease(level, data, v), most = 0;
        int purse = Purses.count(ve);
        List<Errands.Trip> trips = new ArrayList<>();
        List<Basket.Stall> stalls = new ArrayList<>();
        for (BlockPos m : Markets.open(level, data, s)) {
            List<Basket.Good> goods = Markets.stall(level, data, s, m, v, need);
            if (goods.stream().noneMatch(g -> g.like() > 0)) continue; // nothing they want: no walk to plan
            for (BlockPos c : Markets.fittings(level, m).counters()) {
                Access.Destination to = Markets.counter(level, c, true);
                double ticks = Errands.ticks(level, ERRAND, at, to, free);
                if (ticks < 0) continue;
                trips.add(new Errands.Trip(ERRAND, to, m));
                stalls.add(new Basket.Stall(goods, ticks / 1000 * hour / worth));
                most = Math.max(most, Basket.outlay(goods, need, purse, spend(v, ease)));
                break;
            }
        }
        int best = Basket.cheapest(stalls, most);
        return best >= 0 ? trips.get(best) : null;
    }

    /** The meals they're short of at home (0: enough for now). */
    private static double need(ServerLevel level, ConcordData data, VillagerRecord v) {
        double days = Economy.larderDays(level, data, v);
        return days >= LOW ? 0 : (FULL - days) * Economy.mealsPerDay(level, data, v);
    }

    /** How freely they spend, 0 to 1, by their finances. */
    private static double ease(ServerLevel level, ConcordData data, VillagerRecord v) {
        return dev.concord.sim.Finances.ease(Economy.finances(level, data, v));
    }

    private static double spend(VillagerRecord v, double ease) {
        return THRIFTY + SPENDING * (1 - v.foresight()) + EASY * ease;
    }

    /** A shopkeeper at their own counter: once a day, if there's something there they want. */
    static void own(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos market) {
        VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
        if (ve.purse.isEmpty() || ve.shopped == day(level)) return;
        if (Errands.waiting(level, ERRAND, v)) return;
        if (Markets.stall(level, data, s, market, v, need(level, data, v)).stream().anyMatch(g -> g.like() > 0 && g.shelf() >= g.price().units())) {
            buy(level, data, s, v, market);
        } else {
            Errands.later(level, ERRAND, v);
        }
    }

    /** At the counter: they buy, if there's still someone serving. */
    static void buy(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos market) {
        if (!Markets.open(level, data, s).contains(market)) {
            Errands.later(level, ERRAND, v);
            return;
        }
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        double ease = ease(level, data, v);
        List<Basket.Line> lines = Basket.shop(Markets.stall(level, data, s, market, v, need(level, data, v)), need(level, data, v),
                Purses.count(ve), spend(v, ease), ease, level.random::nextDouble);
        ve.shopped = day(level);
        Errands.over(ERRAND, v);
        if (!lines.isEmpty()) {
            Markets.Served served = Markets.serve(level, data, s, market, lines);
            Purses.spend(level, s, ve, served.coins());
            served.got().forEach((item, n) -> {
                ItemStack st = new ItemStack(Economy.item(item));
                String kind = Household.kind(st);
                if (Meals.points(level, st) > 0) ve.larder.merge(item, n, Integer::sum);
                else if (kind != null) ve.owns.put(kind, level.getGameTime() + n * Household.days(st) * 24000L);
            });
        }
        eco.setDirty();
    }
}
