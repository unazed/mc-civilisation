package dev.concord.room;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AmountsTest {

    @Test
    void shortFormat() {
        assertEquals("0", Amounts.shortFormat(0));
        assertEquals("999", Amounts.shortFormat(999));
        assertEquals("1k", Amounts.shortFormat(1000));
        assertEquals("1.5k", Amounts.shortFormat(1549));
        assertEquals("1.7k", Amounts.shortFormat(1728));
        assertEquals("15k", Amounts.shortFormat(15_999));
        assertEquals("150k", Amounts.shortFormat(150_000));
        assertEquals("999k", Amounts.shortFormat(999_999));
        assertEquals("2.3M", Amounts.shortFormat(2_350_000));
        assertEquals("1.1B", Amounts.shortFormat(1_100_000_000L));
    }

    @Test
    void slotCapacity() {
        assertEquals(64, Amounts.slotCapacity(99, 64));
        assertEquals(16, Amounts.slotCapacity(99, 16));
        assertEquals(1, Amounts.slotCapacity(99, 1));
        assertEquals(64, Amounts.slotCapacity(64, 64));
        assertEquals(2048, Amounts.slotCapacity(2048, 64));
        assertEquals(512, Amounts.slotCapacity(2048, 16));
    }

    @Test
    void liningSurroundsTheCells() {
        Set<Long> one = MarkRulesTest.room(0, 0, 0, 0, 0, 0);
        assertEquals(6, RoomBoxes.lining(one).size());
        Set<Long> two = MarkRulesTest.room(0, 0, 0, 1, 0, 0);
        assertEquals(10, RoomBoxes.lining(two).size());
    }

    @Test
    void unclaimedSkipsOthersBoxes() {
        Set<Long> room = MarkRulesTest.room(0, 0, 0, 3, 0, 0);
        assertEquals(MarkRulesTest.room(2, 0, 0, 3, 0, 0), RoomBoxes.unclaimed(room, List.of(Box.of(-5, 0, 0, 1, 0, 0))));
    }
}
