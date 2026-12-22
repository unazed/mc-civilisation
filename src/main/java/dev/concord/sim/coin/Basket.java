package dev.concord.sim.coin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;

/**
 * What a villager buys, and at which market. They put part of their purse to the goods they like, by how much
 * they like each, so a dearer one is bought less often; and they go where all of it costs least, the walk
 * counted in coin. Plain Java, unit tested.
 */
public final class Basket {
    /** The most of one good taken home from a trip. */
    public static final int MOST = 16;
    /** A good a market hasn't got counts as this many times what it costs where it's dearest. */
    private static final double WITHOUT = 1.5;

    private Basket() {
    }

    /** A good for sale: how much they like it, the hours in one, its price, and how many are on the shelf. */
    public record Good(String id, double like, double hours, Prices.Tag price, int shelf) {
    }

    /** What they wanted of a good and what they got (units, in whole bundles). */
    public record Line(String id, int wanted, int got, int coins) {
    }

    /**
     * What they buy with so much of this purse (spend: the part of it). chance: 0 to 1, a fresh one each
     * time: what the money won't quite stretch to is bought as often as it would be over the days.
     */
    public static List<Line> shop(List<Good> goods, long purse, double spend, DoubleSupplier chance) {
        double likes = 0, left = 0, budget = purse * spend;
        for (Good g : goods) likes += g.like();
        List<Line> out = new ArrayList<>();
        for (Good g : goods) {
            if (g.like() <= 0) continue;
            left += budget * g.like() / likes;
            int coins = g.price().coins(), units = g.price().units();
            long lots = (long) Math.floor(left / coins + chance.getAsDouble());
            lots = Math.min(lots, Math.min(purse / coins, Math.max(1, MOST / units)));
            if (lots <= 0) continue;
            int got = (int) Math.min(lots, g.shelf() / units);
            out.add(new Line(g.id(), (int) lots * units, got * units, got * coins));
            purse -= (long) got * coins;
            left -= got * coins;
        }
        return out;
    }

    /** A market to choose from: its goods, and the walk there and back in coin. */
    public record Stall(List<Good> goods, double walk) {
    }

    /** The market where what they'd spend buys most for its walk, or -1: none has anything they want, or the walk costs more than the shopping. */
    public static int cheapest(List<Stall> stalls, double spend) {
        Map<String, Double> dearest = new HashMap<>(), like = new HashMap<>();
        double likes = 0;
        for (Stall s : stalls) for (Good g : s.goods()) {
            if (g.like() <= 0) continue;
            dearest.merge(g.id(), rate(g), Math::max);
            if (like.put(g.id(), g.like()) == null) likes += g.like();
        }
        int best = -1;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < stalls.size(); i++) {
            Map<String, Double> here = new HashMap<>();
            for (Good g : stalls.get(i).goods()) if (g.like() > 0 && g.shelf() >= g.price().units()) here.put(g.id(), rate(g));
            if (here.isEmpty() || stalls.get(i).walk() >= spend) continue;
            double cost = 0, lowest = Double.MAX_VALUE;
            for (double d : dearest.values()) lowest = Math.min(lowest, d);
            for (Map.Entry<String, Double> e : dearest.entrySet()) {
                cost += like.get(e.getKey()) / likes * here.getOrDefault(e.getKey(), e.getValue() * WITHOUT);
            }
            cost = cost / lowest * spend + stalls.get(i).walk();
            if (cost < least) {
                least = cost;
                best = i;
            }
        }
        return best;
    }

    /** Coins to the hour of work in it: the same for every good where nothing's scarce. */
    private static double rate(Good g) {
        return g.price().each() / Math.max(1e-9, g.hours());
    }
}
