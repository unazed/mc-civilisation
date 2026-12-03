package dev.concord.sim.kinetics;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class KineticsTest {
    private static final double TICK = 0.05;

    /** A source with this stall torque and free speed. */
    private static Kinetics.Part wheel(long id, double stall, double free) {
        return new Kinetics.Part(id, 10, Double.POSITIVE_INFINITY, stall, stall / free, 0);
    }

    private static Kinetics.Part shaft(long id, double rating) {
        return Kinetics.Part.shaft(id, 0.1, rating, 0);
    }

    private static Kinetics.Part load(long id, double torque) {
        return new Kinetics.Part(id, 1, Double.POSITIVE_INFINITY, 0, 0, torque);
    }

    private static Kinetics.Link along(long a, long b) {
        return new Kinetics.Link(a, b, 1);
    }

    private static Network one(List<Kinetics.Part> parts, List<Kinetics.Link> links) {
        List<Network> n = Kinetics.build(parts, links);
        assertEquals(1, n.size());
        return n.get(0);
    }

    private static void run(Network n, double seconds) {
        for (int i = 0; i < seconds / TICK; i++) n.step(TICK);
    }

    @Test
    void partsNotJoinedAreSeparateNetworks() {
        List<Network> n = Kinetics.build(List.of(shaft(1, 100), shaft(2, 100), shaft(3, 100)), List.of(along(1, 2)));
        assertEquals(2, n.size());
        assertTrue(n.get(0).contains(1) && n.get(0).contains(2));
        assertTrue(n.get(1).contains(3));
    }

    @Test
    void factorsMultiplyAlongTheChainAndAMeshTurnsTheOtherWay() {
        Network n = one(List.of(shaft(1, 100), shaft(2, 100), shaft(3, 100)),
                List.of(new Kinetics.Link(1, 2, -2), new Kinetics.Link(2, 3, -3)));
        assertEquals(1, n.factor(1), 1e-12);
        assertEquals(-2, n.factor(2), 1e-12);
        assertEquals(6, n.factor(3), 1e-12);
        assertNull(n.jam());
    }

    @Test
    void aLoopThatAgreesTurnsAndOneThatDoesntJams() {
        List<Kinetics.Part> parts = List.of(shaft(1, 100), shaft(2, 100), shaft(3, 100));
        Network fine = one(parts, List.of(new Kinetics.Link(1, 2, 2), new Kinetics.Link(2, 3, 3), new Kinetics.Link(1, 3, 6)));
        assertNull(fine.jam());
        Network stuck = one(parts, List.of(new Kinetics.Link(1, 2, 2), new Kinetics.Link(2, 3, 3), new Kinetics.Link(1, 3, -6)));
        assertNotNull(stuck.jam());
        stuck.seed(1, 5);
        stuck.step(TICK);
        assertEquals(0, stuck.speed(), 0);
    }

    @Test
    void aWheelAloneRunsUpToItsFreeSpeedAndTakesItsTimeAboutIt() {
        Network n = one(List.of(wheel(1, 100, 4)), List.of());
        n.step(TICK);
        assertTrue(n.speed() > 0 && n.speed() < 1, "inertia: a tick only gets it going");
        run(n, 60);
        assertEquals(4, n.speed(), 1e-3);
        assertEquals(4, n.settled(), 1e-12);
    }

    @Test
    void aLoadSlowsItWhereTorquesBalance() {
        // 100·(1 − w/4) = 40 at w = 2.4
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 1000), load(3, 40)), List.of(along(1, 2), along(2, 3)));
        run(n, 60);
        assertEquals(2.4, n.speed(), 1e-3);
        assertEquals(2.4, n.settled(), 1e-12);
    }

    @Test
    void gearingUpTradesTorqueForSpeedAtTheLoad() {
        // The load turns twice as fast, so it needs twice its torque from the wheel: 100·(1 − w/4) = 2·20.
        Network n = one(List.of(wheel(1, 100, 4), load(2, 20)), List.of(new Kinetics.Link(1, 2, 2)));
        run(n, 60);
        assertEquals(2.4, n.speed(1), 1e-3);
        assertEquals(4.8, n.speed(2), 1e-3);
    }

    @Test
    void frictionHoldsItStillUntilTheDriveBeatsIt() {
        Network n = one(List.of(wheel(1, 30, 4), load(2, 40)), List.of(along(1, 2)));
        run(n, 5);
        assertEquals(0, n.speed(), 0);
        n.update(wheel(1, 50, 4));
        run(n, 60);
        assertEquals(0.8, n.speed(), 1e-3);
    }

    @Test
    void frictionStopsItButNeverTurnsItBack() {
        Network n = one(List.of(wheel(1, 100, 4), load(2, 40)), List.of(along(1, 2)));
        run(n, 30);
        n.update(wheel(1, 0, 4));
        run(n, 30);
        assertEquals(0, n.speed(), 0);
    }

    @Test
    void aShaftCarriesWhatIsBeyondItAndLessOnTheFastSideOfAGear() {
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 1000), shaft(3, 1000), load(4, 20)),
                List.of(along(1, 2), new Kinetics.Link(2, 3, 2), along(3, 4)));
        run(n, 60);
        assertEquals(20, n.torque(3), 1e-2);
        assertEquals(40, n.torque(2), 1e-2);
    }

    @Test
    void theWeakestPartForItsLoadIsTheOneThatBreaks() {
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 30), load(3, 40)), List.of(along(1, 2), along(2, 3)));
        run(n, 60);
        Network.Strain s = n.worst();
        assertEquals(2, s.part());
        assertTrue(s.breaks());
        assertEquals(40 / 30.0, s.load(), 1e-2);
    }

    @Test
    void aRatedPartBehindAnUnratedOneStillBreaks() {
        // Whichever end the tree starts from, a rated load driven straight off an unrated wheel is checked.
        for (boolean loadFirst : new boolean[]{true, false}) {
            Kinetics.Part rated = new Kinetics.Part(1, 1, 30, 0, 0, 40), wheel = wheel(2, 100, 4);
            Network n = one(loadFirst ? List.of(rated, wheel) : List.of(wheel, rated), List.of(along(1, 2)));
            run(n, 60);
            assertTrue(n.worst() != null && n.worst().breaks(), "load first: " + loadFirst);
            assertEquals(n.worst().load(), n.loads().get(1L), 1e-9);
        }
    }

    @Test
    void aPartsLoadIsTheWorstOfItsLinksAndAgreesWithTheWorst() {
        // Shaft 2 feeds two loads: 10 down one branch, 30 down the other, so it carries 40 into its root side.
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 80), shaft(3, 80), load(4, 10), shaft(5, 80), load(6, 30)),
                List.of(along(1, 2), along(2, 3), along(3, 4), along(2, 5), along(5, 6)));
        run(n, 60);
        java.util.Map<Long, Double> loads = n.loads();
        assertEquals(40 / 80.0, loads.get(2L), 1e-2);
        assertEquals(10 / 80.0, loads.get(3L), 1e-2);
        assertEquals(30 / 80.0, loads.get(5L), 1e-2);
        assertEquals(0, loads.get(1L), 0, "unrated");
        assertEquals(n.worst().load(), loads.values().stream().mapToDouble(d -> d).max().orElse(0), 1e-9);
    }

    @Test
    void aStalledWheelsTorqueReachesWhatHoldsItWhicheverEndIsTheRoot() {
        // The load holds 2000 against a 1500 stall: nothing turns, and the shaft between carries 1500
        // whether the wheel (id 1) or the load (id 1) is where the tree starts.
        Network wheelFirst = one(List.of(wheel(1, 1500, 2), shaft(2, 3000), load(3, 2000)), List.of(along(1, 2), along(2, 3)));
        Network loadFirst = one(List.of(load(1, 2000), shaft(2, 3000), wheel(3, 1500, 2)), List.of(along(1, 2), along(2, 3)));
        run(wheelFirst, 5);
        run(loadFirst, 5);
        assertEquals(0, wheelFirst.speed(), 0);
        assertEquals(1500, wheelFirst.torque(2), 1e-6);
        assertEquals(1500, loadFirst.torque(2), 1e-6);
    }

    @Test
    void aTurningNetworksTorquesDontDependOnTheRootEither() {
        Network a = one(List.of(wheel(1, 100, 4), shaft(2, 1000), shaft(3, 1000), load(4, 20)),
                List.of(along(1, 2), new Kinetics.Link(2, 3, 2), along(3, 4)));
        Network b = one(List.of(load(1, 20), shaft(2, 1000), shaft(3, 1000), wheel(4, 100, 4)),
                List.of(along(1, 2), new Kinetics.Link(3, 2, 2), along(3, 4)));
        // A part's load is the worst of its links: the same links whichever end the tree grew from.
        for (int i = 0; i < 40; i++) {
            a.step(TICK);
            b.step(TICK);
            assertEquals(a.loads().get(2L), b.loads().get(3L), 1e-9, "the wheel's side, tick " + i);
            assertEquals(a.loads().get(3L), b.loads().get(2L), 1e-9, "the load's side, tick " + i);
        }
    }

    @Test
    void stoppingDoesntSpikeTheTorque() {
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 1000), load(3, 40)), List.of(along(1, 2), along(2, 3)));
        run(n, 30);
        n.update(wheel(1, 0, 4));
        double most = 0;
        for (int i = 0; i < 200; i++) {
            n.step(TICK);
            most = Math.max(most, n.torque(2));
        }
        assertTrue(most <= 40 + 1e-6, "never more than the load holds back: " + most);
    }

    @Test
    void aJammedNetworkPutsTheWheelsStallTorqueIntoItsShafts() {
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 80), shaft(3, 80)),
                List.of(along(1, 2), along(2, 3), new Kinetics.Link(1, 3, -1)));
        n.step(TICK);
        assertTrue(n.jammed());
        assertTrue(n.worst().breaks(), "the wheel can't turn, so its full torque is in the shaft");
    }

    @Test
    void anUpdateMovesTheSumsAsARebuildWould() {
        List<Kinetics.Link> links = List.of(along(1, 2), new Kinetics.Link(2, 3, -3));
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 1000), load(3, 5)), links);
        n.update(load(3, 10));
        Network fresh = one(List.of(wheel(1, 100, 4), shaft(2, 1000), load(3, 10)), links);
        assertEquals(fresh.settled(), n.settled(), 1e-12);
        run(n, 60);
        run(fresh, 60);
        assertEquals(fresh.torque(2), n.torque(2), 1e-9);
    }

    @Test
    void aSeededSpeedIsKeptAcrossARebuild() {
        Network n = one(List.of(shaft(1, 100), shaft(2, 100)), List.of(new Kinetics.Link(1, 2, -2)));
        n.seed(2, 6);
        assertEquals(-3, n.speed(1), 1e-12);
        assertEquals(6, n.speed(2), 1e-12);
    }

    @Test
    void joiningKeepsMomentum() {
        // Two equal flywheels, one at 4 rad/s, the other still: both at 2 once joined.
        Network n = one(List.of(load(1, 0), load(2, 0)), List.of(along(1, 2)));
        n.join(java.util.Map.of(1L, 4.0));
        assertEquals(2, n.speed(1), 1e-12);
        assertEquals(2, n.speed(2), 1e-12);
    }

    @Test
    void joiningThroughAGearReflectsTheInertia() {
        // Part 2 turns twice as fast and the other way, so it weighs four times as much at the root.
        Network n = one(List.of(load(1, 0), load(2, 0)), List.of(new Kinetics.Link(1, 2, -2)));
        n.join(java.util.Map.of(1L, 5.0));
        assertEquals(1, n.speed(1), 1e-12);
        n.join(java.util.Map.of(1L, 3.0, 2L, -6.0));
        assertEquals(3, n.speed(1), 1e-12);
    }

    @Test
    void aJammedNetworkJoinsStill() {
        Network n = one(List.of(load(1, 0), load(2, 0)), List.of(along(1, 2), new Kinetics.Link(1, 2, -1)));
        n.join(java.util.Map.of(1L, 4.0));
        assertEquals(0, n.speed(1), 0);
    }

    @Test
    void theTorqueAcrossALinkIsWhatTheFarSideTakes() {
        // An engine (part 1, 100 N·m) spinning up a load with 30 N·m of friction, both 1 kg·m²: α = 35.
        Network n = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 0, 0), load(2, 30)), List.of(along(1, 2)));
        n.step(TICK);
        assertEquals(-65, n.across(1, 2), 1e-9);
        assertEquals(65, n.across(2, 1), 1e-9);
    }

    @Test
    void acrossAGearTheTorqueIsAtEachPartsOwnSpeed() {
        Network n = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 0, 0), load(2, 30)),
                List.of(new Kinetics.Link(1, 2, -2)));
        n.step(TICK);
        // Reflected to the engine the load is 4 kg·m² and 60 N·m: α = 40/5 = 8, so it takes 60 + 32 at the engine.
        assertEquals(-92, n.across(1, 2), 1e-9);
        assertEquals(-46, n.across(2, 1), 1e-9); // half the torque at twice the speed, along the load's (negative) turn
    }

    @Test
    void anOutsideTorqueDrivesLikeADriveAndCanBeTakenOffAgain() {
        Network n = one(List.of(load(1, 0)), List.of());
        n.external(1, 10);
        run(n, 1);
        assertEquals(10, n.speed(1), 1e-6);
        n.external(1, 0);
        run(n, 1);
        assertEquals(10, n.speed(1), 1e-6);
        n.external(1, -10);
        run(n, 1);
        assertEquals(0, n.speed(1), 1e-6);
    }
}
