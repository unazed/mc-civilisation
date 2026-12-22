package dev.concord.client;

import dev.concord.network.SkyPayload;
import net.minecraft.client.Minecraft;

/** The weather to come, as the server last sent it (for the visuals addon's sky). */
public final class ClientSky {
    private ClientSky() {
    }

    private static volatile long rainAt = -1;
    private static volatile long at;

    public static void set(SkyPayload p) {
        var level = Minecraft.getInstance().level;
        rainAt = p.untilRain() < 0 || level == null ? -1 : level.getGameTime() + p.untilRain();
        at = System.currentTimeMillis();
    }

    /** The game time rain starts at, or -1: it's raining, or the server's stopped saying (15 s). */
    public static long rainAt() {
        return System.currentTimeMillis() - at > 15000 ? -1 : rainAt;
    }
}
