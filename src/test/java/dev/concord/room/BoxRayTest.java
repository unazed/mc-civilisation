package dev.concord.room;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BoxRayTest {
    private static final Box NEAR = Box.of(5, 0, 0, 6, 2, 2);
    private static final Box FAR = Box.of(10, 0, 0, 12, 2, 2);

    @Test
    void picksTheNearestBoxAlongTheRay() {
        assertEquals(0, Box.pointed(List.of(NEAR, FAR), 0.5, 1.5, 1.5, 1, 0, 0, 32));
        assertEquals(1, Box.pointed(List.of(FAR, NEAR), 0.5, 1.5, 1.5, 1, 0, 0, 32));
    }

    @Test
    void missesWhenLookingAway() {
        assertEquals(-1, Box.pointed(List.of(NEAR, FAR), 0.5, 1.5, 1.5, -1, 0, 0, 32));
    }

    @Test
    void respectsRange() {
        assertEquals(-1, Box.pointed(List.of(FAR), 0.5, 1.5, 1.5, 1, 0, 0, 5));
    }

    @Test
    void standingInsideStillLetsYouPickTheNextBox() {
        Box around = Box.of(0, 0, 0, 4, 2, 2);
        assertEquals(1, Box.pointed(List.of(around, NEAR), 1.5, 1.5, 1.5, 1, 0, 0, 32));
        assertEquals(0, Box.pointed(List.of(around, NEAR), 1.5, 1.5, 1.5, -1, 0, 0, 32));
    }
}
