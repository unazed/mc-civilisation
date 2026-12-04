package dev.concord.sim.kinetics;

/**
 * What water does to a wheel's paddles. A paddle moves along the wheel's tangent; water moving
 * past it pushes it by how fast the water outruns it: {@link #K} N·s/m, at the paddle's lever. So a
 * wheel's torque is Σ K·r·(v·t) over its wet paddles and its drag Σ K·r², and it freewheels where
 * the rim keeps pace with the water. Water pushing the paddles on both sides of the hub the same
 * way cancels: a wheel sunk whole in a stream, lying flat in it, or set with its axle along it
 * gets nothing. Falling water is also caught and carried down, its weight turning the wheel: an
 * overshot wheel's advantage. Pure; the numbers are placeholders until balancing.
 */
public final class WaterWheel {
    private WaterWheel() {
    }

    /** N·s/m: a wet paddle's push for each m/s the water outruns it. */
    public static final double K = 100;
    /** Water's speed (m/s): flowing along, falling (added, downwards), and a river's still water. */
    public static final double FLOW = 2, FALL = 4, RIVER = 0.4;
    /** kg of falling water a paddle catches and carries down (an overshot wheel's buckets), and g. */
    public static final double CAUGHT = 40, G = 9.81;

    /** A wet paddle: where it is from the hub (m), the water's velocity there (m/s), and whether that water is falling. */
    public record Paddle(double x, double y, double z, double vx, double vy, double vz, boolean falling) {
    }

    /**
     * What the water gives the wheel: its torque held still (N·m, about the axis' positive turn),
     * its drag (N·m a rad/s), the torques pushing each way (both positive), and how many paddles are wet.
     */
    public record Push(double drive, double drag, double ahead, double back, int wet) {
    }

    /** Flowing water's velocity from the game's flow direction (a unit or less, level): falling adds its fall. */
    public static double[] flowing(double fx, double fz, boolean falling) {
        return new double[]{fx * FLOW, falling ? -FALL : 0, fz * FLOW};
    }

    /**
     * A river's current where a wheel stands (m/s, x and z): one for the whole wheel. The game's
     * rivers have no flow, so it runs along the longer way the water reaches (blocks of water along
     * x, and along z), and which way along that is fixed by where the hub is (64 blocks a patch).
     */
    public static double[] current(int reachX, int reachZ, int hubX, int hubZ) {
        int sign = (((hubX >> 6) * 31 + (hubZ >> 6)) & 1) == 0 ? 1 : -1;
        return reachX >= reachZ ? new double[]{sign * RIVER, 0} : new double[]{0, sign * RIVER};
    }

    /** The push on a wheel whose axis is the unit (ex, ey, ez), from its wet paddles. */
    public static Push push(double ex, double ey, double ez, Iterable<Paddle> paddles) {
        double push = 0, hold = 0, ahead = 0, back = 0;
        int n = 0;
        for (Paddle p : paddles) {
            double r = Math.sqrt(p.x * p.x + p.y * p.y + p.z * p.z);
            if (r == 0) continue;
            // The way a paddle here moves when the wheel turns positively: axis × arm, a unit.
            double tx = ey * p.z - ez * p.y, ty = ez * p.x - ex * p.z, tz = ex * p.y - ey * p.x;
            double tl = Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (tl == 0) continue;
            tx /= tl;
            ty /= tl;
            tz /= tl;
            double tq = K * r * (p.vx * tx + p.vy * ty + p.vz * tz);
            // Falling water is caught and carried down: its weight turns the wheel. That's most of an
            // overshot wheel's power (water in a pool floats, so only falling water counts). Buckets fill
            // less the faster the rim passes the falling water, none at its speed, so the weight's push
            // fades with speed: it adds drag as well, and the wheel can't run away past its water.
            double weightDrag = 0;
            if (p.falling) {
                double s = -ty;
                tq += CAUGHT * G * r * s;
                weightDrag = CAUGHT * G * r * Math.abs(s) * r / FALL;
            }
            push += tq;
            if (tq > 0) ahead += tq;
            else back -= tq;
            hold += K * r * r + weightDrag;
            n++;
        }
        return new Push(push, hold, ahead, back, n);
    }
}
