package dev.concord.sim;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PassTest {
    /** A plan of places, each a walk (ticks, NaN: can't be made) and a stay (ticks), logging what's done. */
    private static final class Script implements Pass.Plan {
        final double[][] places;
        int at = -1;
        boolean going;
        double stayed;
        final List<String> log = new ArrayList<>();

        Script(double[]... places) {
            this.places = places;
        }

        @Override
        public boolean going() {
            return going;
        }

        @Override
        public boolean choose() {
            if (at + 1 >= places.length) {
                log.add("idle");
                return false;
            }
            at++;
            going = true;
            stayed = 0;
            log.add("choose " + at);
            return true;
        }

        @Override
        public double walk() {
            return places[at][0];
        }

        @Override
        public void giveUp() {
            log.add("give up " + at);
            going = false;
        }

        @Override
        public void reached() {
            log.add("reached " + at);
        }

        @Override
        public double arrive(double ticks) {
            double used = Math.min(ticks, places[at][1] - stayed);
            if (used > 0) {
                stayed += used;
                log.add("stay " + at + " " + (int) used);
                return used;
            }
            log.add("done " + at);
            going = false;
            return 0;
        }
    }

    @Test
    void aWalkLongerThanAPassCarriesOnIntoTheNext() {
        Script s = new Script(new double[]{150, 0});
        Pass p = new Pass();
        p.run(s, 100);
        assertEquals(List.of("choose 0"), s.log);
        assertTrue(p.walking());
        p.run(s, 100);
        assertEquals(List.of("choose 0", "reached 0", "done 0", "idle"), s.log);
    }

    @Test
    void timeAtAPlaceIsGivenInPieces() {
        Script s = new Script(new double[]{0, 50});
        new Pass().run(s, 100);
        assertEquals(List.of("choose 0", "reached 0", "stay 0 20", "stay 0 20", "stay 0 10", "done 0", "idle"), s.log);
    }

    @Test
    void aWalkThatCantBeMadeIsGivenUpAndTheNextPlacePicked() {
        Script s = new Script(new double[]{Double.NaN, 0}, new double[]{10, 0});
        new Pass().run(s, 100);
        assertEquals(List.of("choose 0", "give up 0", "choose 1", "reached 1", "done 1", "idle"), s.log);
    }

    @Test
    void arrivingAsThePassRunsOutLeavesTheWorkForTheNext() {
        Script s = new Script(new double[]{100, 30});
        Pass p = new Pass();
        p.run(s, 100);
        assertEquals(List.of("choose 0", "reached 0"), s.log);
        assertFalse(p.walking());
        p.run(s, 100);
        assertEquals(List.of("choose 0", "reached 0", "stay 0 20", "stay 0 10", "done 0", "idle"), s.log);
    }

    @Test
    void aStepAtAPlaceTakesATickAndStepsAreCapped() {
        // Places a step away and no stay: each visit costs a tick, and a pass does at most STEPS of them.
        double[][] many = new double[200][];
        for (int i = 0; i < many.length; i++) many[i] = new double[]{0, 0};
        Script s = new Script(many);
        new Pass().run(s, 1000);
        assertEquals(Pass.STEPS - 1, s.at);
        Script few = new Script(new double[]{0, 0}, new double[]{0, 0}, new double[]{0, 0});
        new Pass().run(few, 2);
        assertEquals(1, few.at); // two ticks: two visits
    }
}
