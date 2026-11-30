package dev.concord.room;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RoomBoxesTest {

    @Test
    void rectangularRoomIsOneBox() {
        Set<Long> room = MarkRulesTest.room(-3, 64, 5, 2, 66, 9);
        assertEquals(List.of(new Box(-3, 64, 5, 2, 66, 9)), RoomBoxes.decompose(room));
    }

    @Test
    void lShapedRoomIsCoveredExactly() {
        Set<Long> room = MarkRulesTest.room(0, 0, 0, 4, 1, 1);
        room.addAll(MarkRulesTest.room(0, 0, 2, 1, 1, 5));
        List<Box> boxes = RoomBoxes.decompose(room);
        assertEquals(2, boxes.size());
        assertEquals(room, RoomBoxes.clip(room, boxes));
        long covered = 0;
        for (Box b : boxes) covered += b.volume();
        assertEquals(room.size(), covered);   // no overlaps, nothing outside
    }

    @Test
    void clipKeepsOnlyRoomCells() {
        Set<Long> room = MarkRulesTest.room(0, 0, 0, 2, 0, 0);
        Set<Long> expected = new HashSet<>(MarkRulesTest.room(0, 0, 0, 1, 0, 0));
        assertEquals(expected, RoomBoxes.clip(room, List.of(Box.of(-5, -5, -5, 1, 5, 5))));
    }

    @Test
    void floorAreaCountsStandingSpotsWithHeadroom() {
        assertEquals(25, RoomBoxes.floorArea(MarkRulesTest.room(0, 0, 0, 4, 2, 4)));   // 5 x 5, 3 high
        assertEquals(0, RoomBoxes.floorArea(MarkRulesTest.room(0, 0, 0, 4, 0, 4)));    // 1 high: no headroom
    }
}
