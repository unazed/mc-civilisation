package dev.concord.sim.flows;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadingsTest {
    private static long cell(int x, int y, int z) {
        return ((long) x << 40) ^ ((long) z << 20) ^ y;
    }

    /** A world of solid ground with these cells dug out. */
    private static Headings.Open dug(Set<Long> open) {
        return (x, y, z) -> open.contains(cell(x, y, z));
    }

    /** A shaft at (8, 8) in chunk (0, 0) from y 20 down to 10, and a tunnel two high east along z 8 for n blocks. */
    private static Set<Long> wellWithHeading(int n) {
        Set<Long> open = new HashSet<>();
        for (int y = 10; y <= 20; y++) open.add(cell(8, y, 8));
        for (int x = 9; x < 9 + n; x++) {
            open.add(cell(x, 10, 8));
            open.add(cell(x, 11, 8));
        }
        return open;
    }

    @Test
    void aHeadingEastIsCountedByChunkAColumnAMetre() {
        Map<Long, int[]> found = Headings.scan(8, 8, 10, dug(wellWithHeading(30)));
        // x 9..15 in chunk 0 (7 m), 16..31 in chunk 1 (16 m), 32..38 in chunk 2 (7 m).
        assertEquals(7, found.get(Headings.chunk(0, 0)).length);
        assertEquals(16, found.get(Headings.chunk(16, 0)).length);
        assertEquals(7, found.get(Headings.chunk(32, 0)).length);
        for (int f : found.get(Headings.chunk(16, 0))) assertEquals(10, f);
    }

    @Test
    void aTunnelHigherUpTheShaftIsNoHeading() {
        Set<Long> open = new HashSet<>();
        for (int y = 10; y <= 20; y++) open.add(cell(8, y, 8));
        for (int x = 9; x < 30; x++) open.add(cell(x, 16, 8)); // off the shaft half way up
        assertTrue(Headings.scan(8, 8, 10, dug(open)).isEmpty());
    }

    @Test
    void itReachesNoFurtherThanReach() {
        Map<Long, int[]> found = Headings.scan(8, 8, 10, dug(wellWithHeading(200)));
        int metres = 0;
        for (int[] f : found.values()) metres += f.length;
        assertEquals(Headings.REACH, metres);
    }

    @Test
    void aCellItCantKnowKeepsWhatWasFound() {
        Set<Long> open = wellWithHeading(30);
        assertNull(Headings.scan(8, 8, 10, (x, y, z) -> x > 20 ? null : open.contains(cell(x, y, z))));
    }

    @Test
    void onlyMetresUnderTheWaterCount() {
        assertEquals(2, Headings.wet(new int[]{10, 11, 14, 15}, 12.5));
        assertEquals(0.5, Headings.contact(8), 1e-9);
        assertEquals(1, Headings.contact(40), 1e-9);
    }

    @Test
    void aSecondChunkReachedInFullDoublesWhatAWellGivesAndSharesTheDraw() {
        Aquifer.Site site = new Aquifer.Site(5, 0.3);
        var own = new Headings.Part(site, 0, 1, 1);
        double alone = Headings.given(List.of(own));
        assertEquals(Aquifer.given(site, 0), alone, 1e-9);
        var both = List.of(own, new Headings.Part(site, 0, 1, 1));
        assertEquals(2 * alone, Headings.given(both), 1e-9);
        double[] split = Headings.split(both, 10);
        assertEquals(5, split[0], 1e-9);
        assertEquals(5, split[1], 1e-9);
        // Half reached, and shared with another well there: a quarter of what it'd give.
        assertEquals(alone / 4, new Headings.Part(site, 0, 0.5, 2).given(), 1e-9);
        // An emptied neighbour gives nothing, and the draw all comes from what does.
        var dry = List.of(own, new Headings.Part(site, Aquifer.STORAGE, 1, 1));
        assertEquals(10, Headings.split(dry, 10)[0], 1e-9);
    }

    @Test
    void aFlatWorldsFewMetresStandForAWholeWells() {
        // A metre of water over the lowest pipe a flat world allows stands for the 8 m a well works in.
        assertEquals(8, Aquifer.scale(1), 1e-9);
        assertEquals(1, Aquifer.scale(20), 1e-9);
        Aquifer.Site site = new Aquifer.Site(5, 0.3);
        assertEquals(8 * new Headings.Part(site, 0, 1, 1).given(), new Headings.Part(site, 0, 1, 1, 8).given(), 1e-9);
    }
}
