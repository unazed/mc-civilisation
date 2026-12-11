package dev.concord.sim;

/**
 * A reading's mean over a stretch of ticks, for a readout: add each tick's value, take the mean
 * when the stretch is up, and it starts again. With weights it's the mean by weight (a
 * temperature by the flow that had it), and with nothing weighed the caller says what stands.
 * Plain Java, unit tested.
 */
public final class Mean {
    private double sum, weight;
    private int count;

    public void add(double value) {
        sum += value;
        weight += 1;
        count++;
    }

    /** A value that counts for so much (a temperature and the flow at it). */
    public void add(double value, double weight) {
        if (weight <= 0) {
            count++;
            return;
        }
        sum += value * weight;
        this.weight += weight;
        count++;
    }

    /** As above, given the two already multiplied (several flows' temperatures summed). */
    public void addProduct(double product, double weight) {
        sum += product;
        this.weight += Math.max(0, weight);
        count++;
    }

    /** How many were added since it was last taken. */
    public int count() {
        return count;
    }

    /** The mean (0 with nothing added), and it starts again. */
    public double take() {
        return take(0);
    }

    /** The mean, or this with nothing weighed, and it starts again. */
    public double take(double otherwise) {
        double mean = weight > 0 ? sum / weight : otherwise;
        sum = weight = 0;
        count = 0;
        return mean;
    }
}
