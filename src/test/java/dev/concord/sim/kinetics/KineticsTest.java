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
    void atRestALinkNeedCarryOnlyWhatASidesOwnFrictionCant() {
        // An engine pushing 100 N·m with 50 of friction of its own, against a load 1000 N·m of friction holds.
        Network n = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 0, 50), load(2, 1000)), List.of(along(1, 2)));
        n.step(TICK);
        assertEquals(0, n.speed(1), 0);
        // Shared in proportion the link reads 95 N·m, but 50 is all it must carry: a 60 N·m clutch holds.
        assertEquals(100.0 * 1000 / 1050, Math.abs(n.across(1, 2)), 1e-9);
        assertEquals(50, n.least(1, 2), 1e-9);
        assertEquals(50, n.least(2, 1), 1e-9);
        // An engine its own friction holds asks nothing of the link.
        Network own = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 40, 0, 50), load(2, 1000)), List.of(along(1, 2)));
        assertEquals(0, own.least(1, 2), 0);
        // Across a gear it's at each part's own speed, as across is.
        Network geared = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 0, 50), load(2, 1000)), List.of(new Kinetics.Link(1, 2, 2)));
        assertEquals(50, geared.least(1, 2), 1e-9);
        assertEquals(25, geared.least(2, 1), 1e-9);
    }

    @Test
    void turningOrAboutToALinksLeastIsntSaid() {
        Network n = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 0, 0), load(2, 30)), List.of(along(1, 2)));
        assertTrue(Double.isNaN(n.least(1, 2)), "about to turn: its drive beats its friction");
        n.step(TICK);
        assertTrue(Double.isNaN(n.least(1, 2)));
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

    @Test
    void aDriveTakesItThroughNoughtWithoutStopping() {
        // 1 kg·m² at 0.975 rad/s against 10 N·m: half a rad/s a tick, so it crosses mid-tick and never sits at 0.
        Network n = one(List.of(load(1, 0)), List.of());
        n.seed(1, 0.975);
        n.external(1, -10);
        n.step(TICK);
        assertEquals(0.475, n.speed(1), 1e-12);
        n.step(TICK);
        assertEquals(-0.025, n.speed(1), 1e-12, "through nought in one tick");
        run(n, 1);
        assertEquals(-10.025, n.speed(1), 1e-9);
    }

    @Test
    void throughNoughtFrictionTurnsRoundWithIt() {
        // 30 N·m against the turn and 10 of friction: 40 slowing it before nought, 20 speeding it after.
        Network n = one(List.of(load(1, 10)), List.of());
        n.seed(1, 1);
        n.external(1, -30);
        n.step(TICK); // 1 − 2 would be −1: nought is reached half way through, then 20 N·m for the other half
        assertEquals(-0.5, n.speed(1), 1e-12);
        // A drive friction can hold still stops there.
        Network held = one(List.of(load(1, 10)), List.of());
        held.seed(1, 0.1);
        held.external(1, -8);
        run(held, 1);
        assertEquals(0, held.speed(1), 0);
    }

    @Test
    void aMasslessNetworkWithNoDragStaysFinite() {
        Network n = one(List.of(new Kinetics.Part(1, 0, Double.POSITIVE_INFINITY, 50, 0, 0)), List.of());
        assertTrue(Double.isInfinite(n.settled()), "nothing limits it");
        n.step(TICK);
        assertEquals(0, n.speed(1), 0);
        assertTrue(Double.isFinite(n.torque(1)));
    }

    @Test
    void theRootCarriesWhatItsChildrenTake() {
        // An unrated engine at the root: its own link torque is nothing, but it carries the load's 40.
        Network n = one(List.of(wheel(1, 100, 4), shaft(2, 1000), load(3, 40)), List.of(along(1, 2), along(2, 3)));
        run(n, 60);
        assertEquals(0, n.torque(1), 0);
        assertEquals(40, n.carried(1), 1e-2);
        assertEquals(n.torque(2), n.carried(2), 1e-9);
        // Geared up from the root, the root carries the child's torque at its own speed: twice it.
        Network geared = one(List.of(wheel(1, 100, 4), load(2, 20)), List.of(new Kinetics.Link(1, 2, 2)));
        run(geared, 60);
        assertEquals(40, geared.carried(1), 1e-2);
    }

    @Test
    void aJammedWheelOnTheFarSideOfTheJamStillLoadsTheShafts() {
        // The loop 1-2-3-1 disagrees; the tree is 1→2 and 1→3, so the jam is the link 2-3 and the
        // wheel sits at its far end (b). Its stall torque goes round through the root to the jam.
        Network n = one(List.of(shaft(1, 80), shaft(2, 80), wheel(3, 100, 4)),
                List.of(along(1, 2), along(2, 3), new Kinetics.Link(1, 3, -1)));
        n.step(TICK);
        assertTrue(n.jammed());
        assertEquals(3, n.jam().b());
        assertEquals(100, n.torque(3), 1e-9);
        assertEquals(100, n.torque(2), 1e-9);
        assertEquals(100, n.carried(1), 1e-9);
        assertTrue(n.worst().breaks());
    }

    /** One tick as Power takes it: the clutch between part 1 of a and part 2 of b decides its torque, then both step. */
    private static double clutch(Network a, Network b, double ratio, double capacity) {
        double tau = Kinetics.slip(a, 1, b, 2, ratio, capacity, TICK);
        a.external(1, tau);
        b.external(2, -tau / ratio);
        a.step(TICK);
        b.step(TICK);
        return tau;
    }

    @Test
    void aSlippingClutchBringsALightSideUpWithoutThrowingItPast() {
        // 700 N·m for a whole tick on 1 kg·m² would be 35 rad/s: past the flywheel's 10 and back again.
        Network heavy = one(List.of(new Kinetics.Part(1, 50, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        Network light = one(List.of(new Kinetics.Part(2, 1, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        heavy.seed(1, 10);
        double tau = clutch(heavy, light, 1, 700);
        assertTrue(tau < 0 && tau > -700, "braking the faster side, short of capacity: " + tau);
        assertEquals(heavy.speed(1), light.speed(2), 1e-6);
        assertEquals(500 / 51.0, light.speed(2), 1e-6, "momentum kept");
        for (int i = 0; i < 20; i++) assertEquals(0, clutch(heavy, light, 1, 700), 1e-3, "together: nothing more to do");
        assertEquals(heavy.speed(1), light.speed(2), 1e-6);
    }

    @Test
    void aSlippingClutchGivesItsCapacityWhileThatIsntEnough() {
        // Two heavy flywheels: 700 N·m closes 1.4 rad/s a tick between them, so 20 rad/s takes 15 ticks.
        Network a = one(List.of(new Kinetics.Part(1, 50, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        Network b = one(List.of(new Kinetics.Part(2, 50, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        b.seed(2, 20);
        int full = 0;
        for (int i = 0; i < 40; i++) {
            double slip = a.speed(1) - b.speed(2);
            double tau = clutch(a, b, 1, 700);
            assertTrue(slip > -1e-6 || tau > 0, "driving the slower side");
            assertTrue(a.speed(1) - b.speed(2) < 1e-6, "never past: tick " + i);
            if (tau == 700) full++;
        }
        assertEquals(14, full);
        assertEquals(10, a.speed(1), 1e-6);
        assertEquals(10, b.speed(2), 1e-6);
    }

    @Test
    void aClutchAcrossAGearMeetsAtTheRatio() {
        // Locked, part 2 would turn at −2 × part 1.
        Network a = one(List.of(new Kinetics.Part(1, 5, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        Network b = one(List.of(new Kinetics.Part(2, 1, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        a.seed(1, 3);
        clutch(a, b, -2, 700);
        assertEquals(-2 * a.speed(1), b.speed(2), 1e-6);
        assertEquals(15 / 9.0, a.speed(1), 1e-6, "part 2 weighs four times as much at part 1");
    }

    @Test
    void aClutchDrivenThroughHoldsItsSidesTogetherShortOfCapacity() {
        // An engine on a light side, a flywheel with a little friction on the other: what the clutch
        // passes settles at what the far side takes, and the sides stay together tick after tick.
        Network engine = one(List.of(new Kinetics.Part(1, 1, Double.POSITIVE_INFINITY, 100, 25, 0)), List.of());
        Network fly = one(List.of(new Kinetics.Part(2, 20, Double.POSITIVE_INFINITY, 0, 0, 30)), List.of());
        for (int i = 0; i < 2000; i++) {
            double tau = clutch(engine, fly, 1, 700);
            assertTrue(Math.abs(tau) < 700, "it could lock: tick " + i);
            assertEquals(engine.speed(1), fly.speed(2), 1e-6, "tick " + i);
        }
        assertEquals(2.8, engine.speed(1), 1e-3); // 100 − 25 w = 30
        assertEquals(-30, clutch(engine, fly, 1, 700), 1e-3, "what the far side takes");
    }

    @Test
    void anOverloadedClutchKeepsSlippingAtItsCapacity() {
        // The far side needs 750 N·m to turn and the clutch has 700: it stays still however light
        // it is, and the engine's side runs on against the full 700 (it once read as meeting).
        Network engine = one(List.of(new Kinetics.Part(1, 20, Double.POSITIVE_INFINITY, 2000, 100, 0)), List.of());
        Network held = one(List.of(new Kinetics.Part(2, 1, Double.POSITIVE_INFINITY, 0, 0, 750)), List.of());
        engine.seed(1, 5);
        for (int i = 0; i < 400; i++) {
            assertEquals(-700, clutch(engine, held, 1, 700), 0, "tick " + i);
            assertEquals(0, held.speed(2), 0);
        }
        assertEquals(13, engine.speed(1), 1e-3); // 2000 − 100 w = 700
    }

    @Test
    void aClutchStopsALightSideAgainstAJam() {
        Network jammed = one(List.of(load(1, 0), load(3, 0)), List.of(along(1, 3), new Kinetics.Link(1, 3, -1)));
        Network light = one(List.of(new Kinetics.Part(2, 1, Double.POSITIVE_INFINITY, 0, 0, 0)), List.of());
        light.seed(2, 8);
        double tau = clutch(jammed, light, 1, 700);
        assertEquals(160, tau, 1e-3); // 8 rad/s off 1 kg·m² in a tick
        assertEquals(0, light.speed(2), 1e-6);
    }
}
