package dev.concord.sim.kinetics;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WaterWheelTest {
    private static final double R = 3;

    /** A paddle of a wheel whose axle lies along z, at an angle round it (0: east of the hub, 90: over it), in water moving so. */
    private static WaterWheel.Paddle at(double degrees, double vx, double vy, boolean falling) {
        double a = Math.toRadians(degrees);
        return new WaterWheel.Paddle(R * Math.cos(a), R * Math.sin(a), 0, vx, vy, 0, falling);
    }

    private static WaterWheel.Push z(List<WaterWheel.Paddle> paddles) {
        return WaterWheel.push(0, 0, 1, paddles);
    }

    @Test
    void aStreamUnderTheWheelTurnsItAndItFreewheelsAtTheWatersPace() {
        WaterWheel.Push p = z(List.of(at(270, WaterWheel.RIVER, 0, false)));
        assertEquals(WaterWheel.K * R * WaterWheel.RIVER, p.drive(), 1e-9);
        assertEquals(WaterWheel.K * R * R, p.drag(), 1e-9);
        assertEquals(1, p.wet());
        // Freewheeling (drive = drag × speed): the rim moves as fast as the water.
        assertEquals(WaterWheel.RIVER, p.drive() / p.drag() * R, 1e-9);
    }

    @Test
    void theOtherWayTheStreamTurnsItTheOtherWay() {
        double there = z(List.of(at(270, 1, 0, false))).drive(), back = z(List.of(at(270, -1, 0, false))).drive();
        assertEquals(-there, back, 1e-9);
    }

    @Test
    void aWheelSunkWholeInOneCurrentGetsNothing() {
        List<WaterWheel.Paddle> all = new ArrayList<>();
        for (int d = 0; d < 360; d += 30) all.add(at(d, WaterWheel.RIVER, 0, false));
        WaterWheel.Push p = z(all);
        assertEquals(0, p.drive(), 1e-9);
        assertEquals(p.ahead(), p.back(), 1e-9);
        assertTrue(p.ahead() > 0, "its paddles are pushed, half each way");
        assertEquals(12 * WaterWheel.K * R * R, p.drag(), 1e-9); // and all that water holds it back
    }

    @Test
    void aWheelLyingFlatInACurrentGetsNothing() {
        List<WaterWheel.Paddle> all = new ArrayList<>();
        for (int d = 0; d < 360; d += 30) {
            double a = Math.toRadians(d);
            all.add(new WaterWheel.Paddle(R * Math.cos(a), 0, R * Math.sin(a), WaterWheel.RIVER, 0, 0, false));
        }
        assertEquals(0, WaterWheel.push(0, 1, 0, all).drive(), 1e-9);
    }

    @Test
    void aCurrentAlongTheAxleGetsNothing() {
        // The axle along x and the water moving along x: no paddle moves that way.
        WaterWheel.Push p = WaterWheel.push(1, 0, 0, List.of(new WaterWheel.Paddle(0, -R, 0, WaterWheel.RIVER, 0, 0, false)));
        assertEquals(0, p.drive(), 1e-9);
        assertEquals(1, p.wet());
    }

    @Test
    void stillWaterOnlyDrags() {
        WaterWheel.Push p = z(List.of(at(270, 0, 0, false), at(240, 0, 0, false)));
        assertEquals(0, p.drive(), 1e-9);
        assertEquals(2 * WaterWheel.K * R * R, p.drag(), 1e-9);
    }

    @Test
    void fallingWaterDownOneSideGivesItsPushAndItsWeight() {
        double[] v = WaterWheel.flowing(0, 0, true);
        WaterWheel.Push p = z(List.of(at(0, v[0], v[1], true)));
        // East of the hub a paddle moves up when the wheel turns positively: falling water turns it the other way.
        double stream = WaterWheel.K * R * WaterWheel.FALL, weight = WaterWheel.CAUGHT * WaterWheel.G * R;
        assertEquals(-(stream + weight), p.drive(), 1e-9);
        assertEquals(stream + weight, p.back(), 1e-9);
        // The weight fades as the rim nears the water's speed, so it drags too: no running away past the water.
        assertEquals(WaterWheel.K * R * R + weight * R / WaterWheel.FALL, p.drag(), 1e-9);
        assertEquals(WaterWheel.FALL, Math.abs(p.drive()) / p.drag() * R, 1e-9);
    }

    @Test
    void fallingWaterOnTheCrownHasNoLever() {
        double[] v = WaterWheel.flowing(0, 0, true);
        assertEquals(0, z(List.of(at(90, v[0], v[1], true))).drive(), 1e-9);
    }

    @Test
    void fallingWaterBeatsTheSameWaterFlowingBy() {
        double[] fall = WaterWheel.flowing(0, 0, true), run = WaterWheel.flowing(1, 0, false);
        double over = Math.abs(z(List.of(at(0, fall[0], fall[1], true))).drive());
        double under = Math.abs(z(List.of(at(270, run[0], run[1], false))).drive());
        assertTrue(over > 2 * under, over + " against " + under);
    }

    @Test
    void flowingWaterMovesLevelAndFallingWaterAlsoDown() {
        assertArrayEquals(new double[]{WaterWheel.FLOW, 0, 0}, WaterWheel.flowing(1, 0, false), 1e-12);
        assertArrayEquals(new double[]{0, -WaterWheel.FALL, -WaterWheel.FLOW}, WaterWheel.flowing(0, -1, true), 1e-12);
    }

    @Test
    void aRiversCurrentRunsAlongItsLongerReach() {
        double[] alongX = WaterWheel.current(40, 6, 10, 10), alongZ = WaterWheel.current(6, 40, 10, 10);
        assertEquals(WaterWheel.RIVER, Math.abs(alongX[0]), 1e-12);
        assertEquals(0, alongX[1], 1e-12);
        assertEquals(0, alongZ[0], 1e-12);
        assertEquals(WaterWheel.RIVER, Math.abs(alongZ[1]), 1e-12);
    }

    @Test
    void wheelsNearEachOtherFeelTheSameCurrent() {
        // The bug this was written for: each paddle had its own current, by its own block. One a patch of 64 now.
        double[] a = WaterWheel.current(40, 6, 0, 0);
        for (int x = 0; x < 64; x += 7) for (int z = 0; z < 64; z += 7) assertArrayEquals(a, WaterWheel.current(40, 6, x, z), 1e-12);
        // And both ways turn up somewhere.
        boolean plus = false, minus = false;
        for (int x = -640; x < 640; x += 64) {
            if (WaterWheel.current(40, 6, x, 0)[0] > 0) plus = true;
            else minus = true;
        }
        assertTrue(plus && minus);
    }
}
