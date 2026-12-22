package dev.concord.sim.logistics;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LabelsTest {
    private static long covered(int[] at, int w, List<Labels.Taken> taken) {
        return taken.stream().mapToLong(t -> t.covered(at[0], at[1], w, 10)).sum();
    }

    @Test
    void aLabelSitsOverTheMiddleOfItsLine() {
        int[] xs = {0, 100}, ys = {50, 50};
        assertArrayEquals(new int[]{40, 38}, Labels.place(20, xs, ys, Labels.line(xs, ys)));
    }

    /** Two boxes a gap apart with a line between them, and another line running down through the gap. */
    @Test
    void itKeepsClearOfBoxesAndOtherLines() {
        int[] xs = {0, 64}, ys = {12, 12};
        List<Labels.Taken> taken = new ArrayList<>(Labels.line(xs, ys));
        taken.add(new Labels.Taken(-104, 0, 104, 24, true));
        taken.add(new Labels.Taken(64, 0, 104, 24, true));
        taken.addAll(Labels.line(new int[]{40, 40}, new int[]{-60, 90}));
        int[] at = Labels.place(30, xs, ys, taken);
        assertTrue(covered(at, 30, taken) == 0, at[0] + ", " + at[1]);
    }

    @Test
    void withNoRoomItCoversALineBeforeABox() {
        int[] xs = {0, 30}, ys = {12, 12};
        List<Labels.Taken> boxes = List.of(new Labels.Taken(-104, 0, 104, 24, true), new Labels.Taken(30, 0, 104, 24, true));
        List<Labels.Taken> taken = new ArrayList<>(Labels.line(xs, ys));
        taken.addAll(boxes);
        taken.addAll(Labels.line(new int[]{15, 15}, new int[]{-60, 90}));
        int[] at = Labels.place(26, xs, ys, taken);
        assertTrue(covered(at, 26, boxes) == 0, at[0] + ", " + at[1]);
    }
}
