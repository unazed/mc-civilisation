package dev.concord.room;

import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StandSpotTest {

    @Test
    void picksTheFloorCellNextToTheHall() {
        Set<Long> room = MarkRulesTest.room(0, 1, 0, 4, 3, 4);   // floor at y = 0, air y 1..3
        // Hall sits at (2, 1, 2), so it isn't a room cell; the nearest floor spot is beside it.
        room.remove(RoomScanner.pack(2, 1, 2));
        Optional<Long> spot = StandSpot.nearest(room, 2, 1, 2);
        assertEquals(1, RoomScanner.unpackY(spot.orElseThrow()));
        long dx = RoomScanner.unpackX(spot.get()) - 2, dz = RoomScanner.unpackZ(spot.get()) - 2;
        assertEquals(1, dx * dx + dz * dz);
    }

    @Test
    void noHeadroomMeansNoSpot() {
        Set<Long> room = MarkRulesTest.room(0, 1, 0, 4, 1, 4);   // only one block tall
        assertEquals(Optional.empty(), StandSpot.nearest(room, 2, 1, 2));
    }
}
