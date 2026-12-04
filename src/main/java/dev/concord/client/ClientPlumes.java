package dev.concord.client;

import dev.concord.network.PlumesPayload;

import java.util.List;

/** The flue vents and hot bodies near the player, as the server last sent them (for the visuals addon to draw). */
public final class ClientPlumes {
    private ClientPlumes() {
    }

    private static volatile List<PlumesPayload.Plume> latest = List.of();
    private static volatile List<PlumesPayload.Haze> hazes = List.of();
    private static volatile long at;

    public static void set(PlumesPayload p) {
        latest = List.copyOf(p.plumes());
        hazes = List.copyOf(p.hazes());
        at = System.currentTimeMillis();
    }

    /** The vents breathing out now: none once the server has stopped sending (2.5 s). */
    public static List<PlumesPayload.Plume> now() {
        return System.currentTimeMillis() - at > 2500 ? List.of() : latest;
    }

    /** The hot bodies near the player: none once the server has stopped sending. */
    public static List<PlumesPayload.Haze> hazes() {
        return System.currentTimeMillis() - at > 2500 ? List.of() : hazes;
    }

    public static void reset() {
        latest = List.of();
        hazes = List.of();
        at = 0;
    }
}
