package dev.concord.client;

/** A worker's status (a whole lang key, concord.miner.digging) as a colour: grey while waiting or stuck, dim off duty, green at work. */
public final class WorkerStatus {
    private static final int GREY = 0xFFA0A0A0, DIM = 0xFF707070, GREEN = 0xFF80E080;

    private WorkerStatus() {
    }

    public static int colour(String status) {
        String s = status.substring(status.lastIndexOf('.') + 1);
        return s.startsWith("waiting") || s.equals("blocked") || s.equals("unreachable") ? GREY : s.equals("off_duty") || s.equals("away") ? DIM : GREEN;
    }
}
