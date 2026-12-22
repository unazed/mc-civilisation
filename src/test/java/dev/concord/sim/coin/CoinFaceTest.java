package dev.concord.sim.coin;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CoinFaceTest {
    @Test
    void theFaceIsRound() {
        int n = 0;
        for (int y = 0; y < CoinFace.SIZE; y++) for (int x = 0; x < CoinFace.SIZE; x++) if (CoinFace.inside(x, y)) n++;
        assertEquals(80, n);
        assertTrue(!CoinFace.inside(0, 0) && !CoinFace.inside(-1, 5) && CoinFace.inside(0, 5));
    }

    @Test
    void aMirroredPixelIsSetOnBothSides() {
        String f = CoinFace.set(CoinFace.BLANK, 2, 4, CoinFace.RAISED, true);
        assertEquals(CoinFace.RAISED, CoinFace.at(f, 2, 4));
        assertEquals(CoinFace.RAISED, CoinFace.at(f, 7, 4));
        assertEquals(CoinFace.BLANK, CoinFace.set(CoinFace.BLANK, 0, 0, CoinFace.CUT, true));
    }

    @Test
    void whatIsNoFaceIsCleaned() {
        assertEquals(CoinFace.BLANK, CoinFace.clean(null));
        assertEquals(CoinFace.BLANK, CoinFace.clean("012"));
        assertEquals(CoinFace.BLANK, CoinFace.clean("x".repeat(100)));
        // Off the round it's flat; on it, what was drawn stays.
        String f = CoinFace.clean("2".repeat(100));
        assertEquals(CoinFace.FLAT, CoinFace.at(f, 0, 0));
        assertEquals(CoinFace.RAISED, CoinFace.at(f, 5, 5));
    }
}
