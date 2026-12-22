package dev.concord.settlement;

import dev.concord.ConcordConfig;
import dev.concord.data.ConcordData;
import dev.concord.data.EconomyData;
import dev.concord.data.EconomyData.VillagerEcon;
import dev.concord.data.Settlement;
import dev.concord.data.VillagerRecord;
import dev.concord.sim.coin.Basket;
import dev.concord.sim.econ.TravelModule;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Villagers shopping: once a day, off shift and awake, one with coin goes to an open market (WorkPlan's
 * errand, with a body or without) if there's time there and back before their next shift or bed. With
 * more than one open they go where what they'd buy costs least, the walk counted in coin at what their
 * time earns. Food goes in their larder, a few days' worth when it's running low (Economy eats from it); a household
 * thing is owned till it wears out (Household); the rest is used up, as what a wage basket holds is.
 */
public final class Shopping {
    /** They set off some time in this long after they could, so they don't all come at once; how long until another look after one that came to nothing. */
    private static final int SPREAD = 1500, AGAIN = 600;
    /** How long being served takes, and the time to spare a trip must leave. */
    static final int SERVED = 60, SPARE = 300;
    /** They buy food when they've less than this many days of it at home, up to so many. */
    private static final double LOW = 1.5, FULL = 3;
    /** The share of their purse spent on a trip, food aside: the far-sighted hold more back. */
    private static final double THRIFTY = 0.3, SPENDING = 0.4;

    private Shopping() {
    }

    /** When each next thinks of going (game time); absent: they haven't had the chance yet. */
    private static final Map<UUID, Long> NEXT = new HashMap<>();

    public static void clear() {
        NEXT.clear();
    }

    record Trip(BlockPos market, Access.Destination to) {
    }

    private static long day(ServerLevel level) {
        return Math.floorDiv(level.getDayTime(), 24000L);
    }

    /** Whether they'd go shopping now, as far as can be told without planning a walk. */
    static boolean ready(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v) {
        VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
        if (ve.purse.isEmpty() || ve.shopped == day(level)) return false;
        Long next = NEXT.get(v.id());
        long now = level.getGameTime();
        if (next != null && now < next) return false;
        if (Shifts.workingAt(level, v) != null || Markets.open(level, data, s).isEmpty() || Sleep.wantsRest(level, data, v)) return false;
        if (next != null) return true;
        NEXT.put(v.id(), now + level.random.nextInt(SPREAD));
        return false;
    }

    /** Ticks until they're next on shift or it's bedtime. */
    private static long free(ServerLevel level, VillagerRecord v) {
        int hour = Shifts.hour(level);
        long into = Math.floorMod(level.getDayTime(), 1000L);
        for (int h = 1; h < 24; h++) {
            int at = (hour + h) % 24;
            if (ConcordConfig.bedtime(at) || Shifts.workingAt(level, v, at) != null) return h * 1000L - into;
        }
        return 24000L - into;
    }

    /** Where they'd go from here, or null: nowhere worth the walk, or no time for it (then they think again a while on). */
    static Trip trip(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos at) {
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        double hour = ve.slip.going() > 0 ? ve.slip.going() / Math.max(1, ConcordConfig.FATIGUE_BASELINE.get()) : 0.15;
        double worth = Markets.worth(level, eco.colony(s.colonyId()), eco.settlement(s.id()));
        double need = need(level, data, v), most = 0;
        int purse = Purses.count(ve);
        long free = free(level, v);
        List<Trip> trips = new ArrayList<>();
        List<Basket.Stall> stalls = new ArrayList<>();
        for (BlockPos m : Markets.open(level, data, s)) {
            List<Basket.Good> goods = Markets.stall(level, data, s, m, v, need);
            if (goods.stream().noneMatch(g -> g.like() > 0)) continue; // nothing they want: no walk to plan
            for (BlockPos c : Markets.fittings(level, m).counters()) {
                Access.Destination to = Markets.counter(level, c, true);
                Walking.Walk walk = to == null ? null : Walking.walk(level, at, to);
                if (walk == null) continue;
                double ticks = 2 * TravelModule.ticks(walk.blocks(), Walking.rules(), 1);
                if (ticks + SERVED + SPARE <= free) {
                    trips.add(new Trip(m, to));
                    stalls.add(new Basket.Stall(goods, ticks / 1000 * hour / worth));
                    most = Math.max(most, Basket.outlay(goods, need, purse, spend(v)));
                }
                break;
            }
        }
        int best = Basket.cheapest(stalls, most);
        if (best >= 0) return trips.get(best);
        later(level, v);
        return null;
    }

    /** The meals they're short of at home (0: enough for now). */
    private static double need(ServerLevel level, ConcordData data, VillagerRecord v) {
        double days = Economy.larderDays(level, data, v);
        return days >= LOW ? 0 : (FULL - days) * Economy.mealsPerDay(level, data, v);
    }

    private static double spend(VillagerRecord v) {
        return THRIFTY + SPENDING * (1 - v.foresight());
    }

    /** Nothing came of it: they think again a while on. */
    static void later(ServerLevel level, VillagerRecord v) {
        NEXT.put(v.id(), level.getGameTime() + AGAIN);
    }

    /** A shopkeeper at their own counter: once a day, if there's something there they want. */
    static void own(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos market) {
        VillagerEcon ve = EconomyData.get(level.getServer()).villager(v.id());
        if (ve.purse.isEmpty() || ve.shopped == day(level)) return;
        Long next = NEXT.get(v.id());
        if (next != null && level.getGameTime() < next) return;
        if (Markets.stall(level, data, s, market, v, need(level, data, v)).stream().anyMatch(g -> g.like() > 0 && g.shelf() >= g.price().units())) {
            buy(level, data, s, v, market);
        } else {
            later(level, v);
        }
    }

    /** At the counter: they buy, if there's still someone serving. */
    static void buy(ServerLevel level, ConcordData data, Settlement s, VillagerRecord v, BlockPos market) {
        if (!Markets.open(level, data, s).contains(market)) {
            later(level, v);
            return;
        }
        EconomyData eco = EconomyData.get(level.getServer());
        VillagerEcon ve = eco.villager(v.id());
        List<Basket.Line> lines = Basket.shop(Markets.stall(level, data, s, market, v, need(level, data, v)), need(level, data, v),
                Purses.count(ve), spend(v), level.random::nextDouble);
        ve.shopped = day(level);
        NEXT.remove(v.id());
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
