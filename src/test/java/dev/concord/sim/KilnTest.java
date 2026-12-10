package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KilnTest {
    private static String k(int x, int y, int z) {
        return x + "," + y + "," + z;
    }

    /** A chamber 3 wide, 3 deep and 2 high under the crown (y −1 and −2), walled; logs where given, vents and leaks where given. */
    private static Kiln.World world(Set<String> logs, Set<String> vents, Set<String> leaks) {
        return (x, y, z, side) -> {
            String at = k(x, y, z);
            if (leaks.contains(at)) return Kiln.Cell.LEAK;
            if (vents.contains(at)) return Kiln.Cell.VENT;
            boolean inside = Math.abs(x) <= 1 && Math.abs(z) <= 1 && y <= -1 && y >= -2;
            if (!inside) return Kiln.Cell.WALL;
            return logs.contains(at) ? Kiln.Cell.LOG : Kiln.Cell.OPEN;
        };
    }

    @Test
    void aWalledChamberIsSealedAndCountsItsLogsVentsAndWall() {
        Set<String> logs = new HashSet<>();
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) logs.add(k(x, -2, z));
        Kiln.Scan s = Kiln.scan(world(logs, Set.of(k(2, -2, 0), k(-2, -2, 0)), Set.of()));
        assertTrue(s.sealed());
        assertEquals(9, s.logs().size());
        assertEquals(9, s.open().size());
        assertEquals(2, s.vents());
        assertEquals(2, s.height());
        // 3 × 3 floor and ceiling, 4 sides of 3 × 2: the crown's face among them.
        assertEquals(9 + 9 + 4 * 6, s.faces());
    }

    @Test
    void aGapInItsWallIsALeak() {
        Kiln.Scan s = Kiln.scan(world(Set.of(), Set.of(), Set.of(k(0, -1, 2))));
        assertFalse(s.sealed());
        assertEquals(1, s.leaks().size());
    }

    @Test
    void aChamberOpenToMoreThanItsReachIsNoChamber() {
        Kiln.Scan s = Kiln.scan((x, y, z, side) -> y == 0 && (x != 0 || z != 0) ? Kiln.Cell.WALL : y >= -10 ? Kiln.Cell.OPEN : Kiln.Cell.WALL);
        assertTrue(s.tooBig());
        assertFalse(s.sealed());
    }

    @Test
    void anUnloadedCellLeavesItUnknown() {
        assertNull(Kiln.scan((x, y, z, side) -> y < -1 ? null : Kiln.Cell.OPEN));
    }

    @Test
    void cooledCharcoalIsMoreOfTheWoodAndHotterIsLess() {
        assertEquals(0.40, Kiln.yield(623.15), 1e-9);
        assertEquals(0.32, Kiln.yield(723.15), 0.01);
        assertEquals(0.27, Kiln.yield(823.15), 0.01);
        assertTrue(Kiln.rate(823.15) > 3 * Kiln.rate(723.15));
        assertEquals(0, Kiln.rate(500), 0);
    }

    /**
     * A burn of a hundred logs in a 5 × 5 × 4 kiln, by a crude heat balance: the walls' skin and
     * loss, the gas leaving at the chamber's heat, and the air a flue 4 blocks tall over it draws
     * through the vents (as the flue graph would, roughly). Tended all along. What it ends with.
     */
    private static final class Run {
        final Kiln.Burn b = new Kiln.Burn();
        double t = 288.15, seconds, maxK, driedAt = -1, sealedAt = -1;

        Run(double target) {
            int faces = 25 * 2 + 4 * 20, vents = 4;
            double walls = faces * Kiln.WALL_HEAT, loss = faces * Kiln.WALL_LOSS;
            b.light(100, 5, 0.3);
            for (seconds = 0; seconds < 20_000 && b.phase != Kiln.Phase.DONE; seconds++) {
                double dp = Kiln.draught(4 + 4, t, 288.15);
                double k = Kiln.ventLoss(vents, b.vents()) + 20;
                double air = Kiln.air(0.503 * Math.sqrt(2 * 1.2 * dp / k), vents, b.vents());
                b.step(t, air, 1);
                double cap = b.capacity() + walls;
                t += (b.heat - loss * (t - 288.15) - air * 1200 * (t - 288.15)) / cap;
                t = b.boil(t, cap)[0];
                if (driedAt < 0 && !b.drying() && b.phase == Kiln.Phase.BURNING) driedAt = seconds;
                b.tend(t, target, true);
                if (sealedAt < 0 && b.phase == Kiln.Phase.SEALED) sealedAt = seconds;
                b.cooled(t);
                if (b.phase == Kiln.Phase.BURNING && !b.drying()) maxK = Math.max(maxK, t);
            }
        }
    }

    @Test
    void aHundredLogsBurnInADayAndAHalfToAboutTwoCharcoalEach() {
        Run r = new Run(723.15);
        assertEquals(Kiln.Phase.DONE, r.b.phase);
        double days = r.sealedAt / 1200;
        assertTrue(days > 0.8 && days < 1.8, "sealed after " + days + " days");
        assertTrue(r.driedAt > 0 && r.driedAt < r.sealedAt);
        int items = r.b.items();
        assertTrue(items >= 170 && items <= 240, items + " charcoal");
        assertTrue(r.maxK < 723.15 + 120, "peaked at " + (r.maxK - 273.15) + " °C");
        double cooling = (r.seconds - r.sealedAt) / 1200;
        assertTrue(cooling > 0.2 && cooling < 1, "cooled in " + cooling + " days");
    }

    @Test
    void burntHotterItIsQuickerAndGivesLess() {
        Run cool = new Run(673.15), hot = new Run(823.15);
        assertTrue(hot.sealedAt < cool.sealedAt);
        assertTrue(hot.b.items() < cool.b.items(), hot.b.items() + " vs " + cool.b.items());
    }

    @Test
    void itHoldsAtBoilingWhileItDries() {
        Kiln.Burn b = new Kiln.Burn();
        b.light(10, 5, 0.3);
        double[] r = b.boil(400, 1e5);
        assertEquals(Kiln.BOILS, r[0], 1e-9);
        assertEquals((400 - Kiln.BOILS) * 1e5 / Kiln.LATENT, r[1], 1e-9);
    }

    @Test
    void openedHotItLosesSomeOfItsCharcoalAndOpenedBurningItGoesOutAndRelightsAsItWas() {
        Kiln.Burn b = new Kiln.Burn();
        b.light(10, 5, 0.3);
        b.water = 0;
        b.step(723.15, 0, 60);
        double wood = b.wood, charcoal = b.charcoal;
        assertTrue(charcoal > 0);
        b.opened(723.15);
        assertEquals(Kiln.Phase.OUT, b.phase);
        b.light(10, 5, 0.3);
        assertEquals(wood, b.wood, 1e-12);
        b.phase = Kiln.Phase.SEALED;
        b.opened(600);
        assertEquals(Kiln.Phase.DONE, b.phase);
        assertEquals(charcoal * (1 - Kiln.FLARES), b.charcoal, 1e-9);
    }

    @Test
    void airPastTheVolatilesBurnsCharcoal() {
        Kiln.Burn b = new Kiln.Burn();
        b.light(10, 5, 0.3);
        b.water = 0;
        b.wood = 0.001;
        b.charcoal = 10;
        b.step(723.15, 0.5, 1);
        assertTrue(b.burnt > 0.02);
        assertTrue(b.charcoal < 10);
    }

    @Test
    void untendedItStillSealsItselfWhenTheSmokeThins() {
        Kiln.Burn b = new Kiln.Burn();
        b.light(10, 5, 0.3);
        b.water = 0;
        b.wood = 0.01 * b.wood0;
        b.tend(723.15, 723.15, false);
        assertEquals(Kiln.Phase.SEALED, b.phase);
        assertEquals(0, b.vents(), 0);
    }

    @Test
    void untendedItsVentsStayAsTheyAre() {
        Kiln.Burn b = new Kiln.Burn();
        b.light(10, 5, 0.3);
        b.open = 0.4;
        b.tend(900, 723.15, false);
        assertEquals(0.4, b.vents(), 1e-12);
        b.tend(900, 723.15, true);
        assertTrue(b.vents() < 0.4);
    }
}
