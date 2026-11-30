package dev.concord.room;

import dev.concord.room.MarkRules.Verdict;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MarkRulesTest {
    /** A 3 x 2 x 3 room from (0, 0, 0) to (2, 1, 2): 18 cells. */
    private static final Set<Long> ROOM = room(0, 0, 0, 2, 1, 2);

    static Set<Long> room(int x1, int y1, int z1, int x2, int y2, int z2) {
        Set<Long> s = new HashSet<>();
        for (int x = x1; x <= x2; x++)
            for (int y = y1; y <= y2; y++)
                for (int z = z1; z <= z2; z++)
                    s.add(RoomScanner.pack(x, y, z));
        return s;
    }

    private static MarkRules.Result check(List<Box> boxes, List<Box> others) {
        return MarkRules.check(ROOM, boxes, others, 32, 4096);
    }

    @Test
    void noBoxesIsNotSaved() {
        assertEquals(new MarkRules.Result(Verdict.EMPTY, -1), check(List.of(), List.of()));
    }

    @Test
    void wholeRoomIsFine() {
        assertTrue(check(List.of(Box.of(0, 0, 0, 2, 1, 2)), List.of()).ok());
    }

    @Test
    void smallerPartOfTheRoomIsFine() {
        assertTrue(check(List.of(Box.of(0, 0, 0, 0, 1, 0)), List.of()).ok());
    }

    @Test
    void boxPokingIntoWallsIsFine() {
        assertTrue(check(List.of(Box.of(-1, -1, -1, 3, 2, 3)), List.of()).ok());
    }

    @Test
    void boxEntirelyOutsideTheRoomIsRejected() {
        assertEquals(new MarkRules.Result(Verdict.OUTSIDE, 1),
                check(List.of(Box.of(0, 0, 0, 1, 1, 1), Box.of(3, 0, 0, 6, 1, 2)), List.of()));
    }

    @Test
    void overlapWithAnotherControllerInsideTheRoomIsRejected() {
        assertEquals(new MarkRules.Result(Verdict.OVERLAPS_OTHER, 0),
                check(List.of(Box.of(0, 0, 0, 2, 1, 2)), List.of(Box.of(2, 0, 0, 4, 1, 2))));
    }

    @Test
    void overlapOnlyInsideWallsIsFine() {
        // Both poke into the wall at x = 3, but no room cell is shared.
        assertTrue(check(List.of(Box.of(0, 0, 0, 3, 1, 2)), List.of(Box.of(3, 0, 0, 6, 1, 2))).ok());
    }

    @Test
    void longSideIsRejected() {
        assertEquals(new MarkRules.Result(Verdict.TOO_LONG, 0), check(List.of(Box.of(0, 0, 0, 40, 1, 2)), List.of()));
        assertEquals(Verdict.TOO_LONG, MarkRules.checkBox(Box.of(0, 0, 0, 32, 0, 0), 32));
        assertEquals(Verdict.OK, MarkRules.checkBox(Box.of(0, 0, 0, 31, 0, 0), 32));
    }

    @Test
    void workingVolumeCountsOnlyRoomCells() {
        Box big = Box.of(-1, -1, -1, 3, 2, 3);   // 80 blocks, 18 of them room
        assertTrue(MarkRules.check(ROOM, List.of(big), List.of(), 32, 18).ok());
        assertEquals(Verdict.TOO_BIG, MarkRules.check(ROOM, List.of(big), List.of(), 32, 17).verdict());
    }
}
