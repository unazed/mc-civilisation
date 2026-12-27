package dev.concord.sim.coin;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.DoubleSupplier;

/**
 * What a villager buys, and at which market. Food first, as much as they're short of and can pay for, more of what's
 * cheap for what it feeds; then they put part of what's left in their purse to the goods they like, by how much
 * they like each, so a dearer one is bought less often; and they go where all of it costs least, the walk
 * counted in coin. The better off they are the less they mind what food costs, and pick by what's good (ease). Plain Java, unit tested.
 */
public final class Basket {
    /** The most of one good taken home from a trip. */
    public static final int MOST = 16;
    /** A good a market hasn't got counts as this many times what it costs where it's dearest. */
    private static final double WITHOUT = 1.5;

    private Basket() {
    }

    /** A good for sale: how much they like it, the hours in one, its price, how many are on the shelf, the meals in one (0: not food), the most they'd take, and what a food's picked by when its price is no matter (Fare.pull). */
    public record Good(String id, double like, double hours, Prices.Tag price, int shelf, double meals, int most, double pull) {
        public Good(String id, double like, double hours, Prices.Tag price, int shelf) {
            this(id, like, hours, price, shelf, 0, MOST, 0);
        }

        public Good(String id, double like, double hours, Prices.Tag price, int shelf, double meals, int most) {
            this(id, like, hours, price, shelf, meals, most, 0);
        }

        private boolean food() {
            return like > 0 && meals > 0;
        }

        private double perMeal() {
            return price.each() / meals;
        }

        private double lot() {
            return price.units() * meals;
        }
    }

    /** What they wanted of a good and what they got (units, in whole bundles). */
    public record Line(String id, int wanted, int got, int coins) {
    }

    /**
     * What they buy with so much of this purse (spend: the part of it). chance: 0 to 1, a fresh one each
     * time: what the money won't quite stretch to is bought as often as it would be over the days.
     */
    public static List<Line> shop(List<Good> goods, long purse, double spend, DoubleSupplier chance) {
        return shop(goods, 0, purse, spend, chance);
    }

    /** The same, short of so many meals. */
    public static List<Line> shop(List<Good> goods, double need, long purse, double spend, DoubleSupplier chance) {
        return shop(goods, need, purse, spend, 0, chance);
    }

    /** The same, and how freely they spend (ease, Finances: 0 minds every coin, 1 picks food by how good it is). */
    public static List<Line> shop(List<Good> goods, double need, long purse, double spend, double ease, DoubleSupplier chance) {
        List<Line> out = food(goods, need, purse, ease, chance);
        for (Line l : out) purse -= l.coins();
        double likes = 0, left = 0, budget = purse * spend;
        for (Good g : goods) if (!g.food()) likes += g.like();
        for (Good g : goods) {
            if (g.like() <= 0 || g.food()) continue;
            left += budget * g.like() / likes;
            int coins = g.price().coins(), units = g.price().units();
            long lots = (long) Math.floor(left / coins + chance.getAsDouble());
            lots = Math.min(lots, Math.min(purse / coins, Math.max(1, g.most() / units)));
            if (lots <= 0) continue;
            int got = (int) Math.min(lots, g.shelf() / units);
            out.add(new Line(g.id(), (int) lots * units, got * units, got * coins));
            purse -= (long) got * coins;
            left -= got * coins;
        }
        return out;
    }

    /** The coins it takes to fill what they're still short of with the cheapest on the shelves (foods: cheapest first). */
    private static long fill(List<Good> foods, long[] lots, double short_) {
        long coins = 0;
        for (int i = 0; i < lots.length && short_ > 1e-9; i++) {
            Good g = foods.get(i);
            long n = Math.min((long) Math.ceil(short_ / g.lot() - 1e-9), g.shelf() / g.price().units() - lots[i]);
            if (n <= 0) continue;
            coins += n * g.price().coins();
            short_ -= n * g.lot();
        }
        return coins;
    }

    /**
     * Some of every food, more of what's cheap for what it feeds (or, the easier their money, of what's good), but nothing that
     * leaves them unable to fill up on the rest; then the cheapest there is for what that leaves; what the shelves hadn't got is still wanted.
     */
    private static List<Line> food(List<Good> goods, double need, long purse, double ease, DoubleSupplier chance) {
        List<Good> foods = new ArrayList<>(goods.stream().filter(Good::food).toList());
        if (need <= 1e-9 || foods.isEmpty()) return new ArrayList<>();
        foods.sort(java.util.Comparator.comparingDouble(Good::perMeal));
        double weights = 0, short_ = need, least = foods.get(0).perMeal();
        double[] weight = new double[foods.size()];
        for (int i = 0; i < weight.length; i++) {
            Good g = foods.get(i);
            weights += weight[i] = g.like() * ((1 - ease) * least / g.perMeal() + ease * g.pull());
        }
        if (weights <= 0) return new ArrayList<>();
        long[] lots = new long[foods.size()];
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < lots.length && short_ > 1e-9; i++) {
                Good g = foods.get(i);
                double part = pass == 0 ? Math.floor(need * weight[i] / weights / g.lot() + chance.getAsDouble()) : Math.ceil(short_ / g.lot() - 1e-9);
                long n = Math.min((long) part, Math.min(purse / g.price().coins(), g.shelf() / g.price().units() - lots[i]));
                // Nobody goes hungry to eat well: one fewer till what's left still fills them.
                while (pass == 0 && i > 0 && n > 0 && purse - n * g.price().coins() < fill(foods, lots, short_ - n * g.lot())) n--;
                if (n <= 0) continue;
                lots[i] += n;
                purse -= n * g.price().coins();
                short_ -= n * g.lot();
            }
        }
        Good cheapest = foods.get(0);
        long without = short_ <= 1e-9 ? 0 : Math.min((long) Math.ceil(short_ / cheapest.lot() - 1e-9), purse / cheapest.price().coins());
        List<Line> out = new ArrayList<>();
        for (int i = 0; i < lots.length; i++) {
            Good g = foods.get(i);
            long wanted = lots[i] + (i == 0 ? without : 0);
            if (wanted > 0) out.add(new Line(g.id(), (int) wanted * g.price().units(), (int) lots[i] * g.price().units(), (int) lots[i] * g.price().coins()));
        }
        return out;
    }

    /** About what they'd spend here: the food they're short of, and their part of the rest. */
    public static double outlay(List<Good> goods, double need, long purse, double spend) {
        double least = goods.stream().filter(Good::food).mapToDouble(Good::perMeal).min().orElse(0);
        double food = Math.min(purse, least * need);
        return food + (goods.stream().anyMatch(g -> g.like() > 0 && !g.food()) ? (purse - food) * spend : 0);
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
