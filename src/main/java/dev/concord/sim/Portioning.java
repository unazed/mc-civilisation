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
}
