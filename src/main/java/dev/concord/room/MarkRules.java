package dev.concord.room;

import java.util.List;
import java.util.Set;

/**
 * Rules for a controller's working space, checked all at once when a draft is saved.
 * The structural room (the enclosed space found by flood fill) is the hard limit: the
 * working space is the part of the room the boxes cover, so boxes may poke into walls but
 * only the room cells inside them count. Plain Java, unit tested.
 */
public final class MarkRules {

    /** How far (blocks) sneak + right-click reaches when picking a box to remove. */
    public static final double POINT_RANGE = 32;

    public enum Verdict { OK, EMPTY, OUTSIDE, TOO_LONG, OVERLAPS_OTHER, TOO_BIG }

    /** box is the index of the first offending box, or -1 when the problem isn't one box (or it's OK). */
    public record Result(Verdict verdict, int box) {
        public static final Result OK = new Result(Verdict.OK, -1);

        public boolean ok() {
            return verdict == Verdict.OK;
        }
    }

    private MarkRules() {
    }

    /** Quick check for one box as it's drawn, before the whole draft is checked on save. */
    public static Verdict checkBox(Box box, int maxSide) {
        return box.longestSide() > maxSide ? Verdict.TOO_LONG : Verdict.OK;
    }

    /**
     * @param room           the structural room's cells, packed with {@link RoomScanner#pack}
     * @param boxes          the draft being saved
     * @param others         boxes belonging to other controllers nearby
     * @param maxSide        longest allowed side of one box
     * @param maxTotalVolume largest allowed working space, in room cells
     */
    public static Result check(Set<Long> room, List<Box> boxes, List<Box> others, int maxSide, long maxTotalVolume) {
        if (boxes.isEmpty()) {
            return new Result(Verdict.EMPTY, -1);
        }
        for (int i = 0; i < boxes.size(); i++) {
            Box b = boxes.get(i);
            if (b.longestSide() > maxSide) {
                return new Result(Verdict.TOO_LONG, i);
            }
            Set<Long> inside = RoomBoxes.clip(room, List.of(b));
            if (inside.isEmpty()) {
                return new Result(Verdict.OUTSIDE, i);
            }
            for (long p : inside) {
                int x = RoomScanner.unpackX(p), y = RoomScanner.unpackY(p), z = RoomScanner.unpackZ(p);
                for (Box o : others) {
                    if (o.contains(x, y, z)) {
                        return new Result(Verdict.OVERLAPS_OTHER, i);
                    }
                }
            }
        }
        if (RoomBoxes.clip(room, boxes).size() > maxTotalVolume) {
            return new Result(Verdict.TOO_BIG, -1);
        }
        return Result.OK;
    }
}
