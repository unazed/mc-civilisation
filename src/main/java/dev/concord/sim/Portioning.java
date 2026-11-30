package dev.concord.sim;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Splits one meal's worth of food among villagers. Plain Java, unit tested.
 * Everything is in nutrition points; a full meal is perMeal points.
 */
public final class Portioning {
    private Portioning() {
    }

    /**
     * @param policy  "fair": everyone gets the same share. "tenure": longest-serving eat first.
     *                "hungriest": lowest recent food average eats first.
     * @param tenure  how long each villager has lived here (any unit; larger eats first under "tenure")
     * @param fedAvg  each villager's recent food average, 0..1
     * @param supply  points available
     * @return how much of a meal each villager gets, 0..1
     */
    public static double[] split(String policy, long[] tenure, double[] fedAvg, double supply, double perMeal) {
        int n = tenure.length;
        double[] out = new double[n];
        if (n == 0 || perMeal <= 0) return out;
        double demand = n * perMeal;
        if (supply >= demand) {
            Arrays.fill(out, 1.0);
            return out;
        }
        if (!policy.equals("tenure") && !policy.equals("hungriest")) {
            Arrays.fill(out, Math.max(0, supply) / demand);
            return out;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Comparator<Integer> cmp = policy.equals("tenure")
                ? Comparator.comparingLong((Integer i) -> -tenure[i])
                : Comparator.comparingDouble((Integer i) -> fedAvg[i]);
        Arrays.sort(order, cmp.thenComparingInt(i -> i));
        double left = Math.max(0, supply);
        for (int i : order) {
            double share = Math.min(1.0, left / perMeal);
            out[i] = share;
            left -= share * perMeal;
        }
        return out;
    }

    /**
     * Splits a sitting's servings among villagers who each want a different amount.
     *
     * @param wants  servings each villager wants
     * @param supply servings available
     * @return servings each gets, never more than they want
     */
    public static double[] splitWants(String policy, long[] tenure, double[] fedAvg, double[] wants, double supply) {
        int n = wants.length;
        double[] out = new double[n];
        double total = 0;
        for (double w : wants) total += Math.max(0, w);
        if (n == 0 || total <= 0) return out;
        if (supply >= total) {
            for (int i = 0; i < n; i++) out[i] = Math.max(0, wants[i]);
            return out;
        }
        double left = Math.max(0, supply);
        if (!policy.equals("tenure") && !policy.equals("hungriest")) {
            for (int i = 0; i < n; i++) out[i] = Math.max(0, wants[i]) * left / total;
            return out;
        }
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) order[i] = i;
        Comparator<Integer> cmp = policy.equals("tenure")
                ? Comparator.comparingLong((Integer i) -> -tenure[i])
                : Comparator.comparingDouble((Integer i) -> fedAvg[i]);
        Arrays.sort(order, cmp.thenComparingInt(i -> i));
        for (int i : order) {
            double give = Math.min(Math.max(0, wants[i]), left);
            out[i] = give;
            left -= give;
        }
        return out;
    }
}
