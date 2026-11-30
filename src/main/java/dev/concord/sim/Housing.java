package dev.concord.sim;

/**
 * How many people a house can sleep, from its walkable floor area (1 block = 1 m²). Based on the
 * UK statutory space standard (Housing Act 1985, s.326): 6.5 m² for one person, 10.2 m² for two.
 * That law caps a room at two; here the same slope carries on, so every extra resident needs
 * about 3.7 m² more. Plain Java, unit tested.
 */
public final class Housing {
    private Housing() {
    }

    public static int capacity(int floorArea, double firstArea, double extraArea) {
        if (floorArea < firstArea) return 0;
        return 1 + (int) Math.floor((floorArea - firstArea) / extraArea + 1e-9);
    }
}
