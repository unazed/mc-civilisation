package dev.concord.client.admin;

import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.AdminSnapshotPayload.WorkplaceView;
import dev.concord.sim.Loyalty;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** Shared bits for the admin pages: colours, formatting, and finding things in the snapshot. */
public final class Admin {
    public static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, DIM = 0xFF707070,
            RED = 0xFFFF6060, GREEN = 0xFF80E080, AMBER = 0xFFE0C060, LINK = 0xFFA0C8FF;
    public static final int ROW = 12;

    private Admin() {
    }

    public static String overview() {
        return "colony/overview";
    }

    public static String research() {
        return "colony/research";
    }

    public static String timetables() {
        return "colony/timetables";
    }

    /** A settlement page's path: summary, people, jobs, buildings or policies. */
    public static String page(UUID settlement, String page) {
        return settlement + "/" + page;
    }

    public static Optional<SettlementView> settlement(Supplier<AdminSnapshotPayload> data, UUID id) {
        return data.get().settlements().stream().filter(s -> s.summary().id().equals(id)).findFirst();
    }

    public static String name(SettlementView s) {
        return s.summary().name() + (s.summary().capital() ? " ★" : "");
    }

    public static String workplace(WorkplaceView w) {
        return workplace(w.kind(), w.pos());
    }

    public static String workplace(String kind, BlockPos pos) {
        String named = dev.concord.client.ClientState.nameOf(pos);
        if (!named.isEmpty()) return named;
        return Component.translatable("concord.workplace." + kind, pos.getX() + " " + pos.getZ()).getString();
    }

    public static Component band(double loyalty) {
        return Component.translatable("concord.loyalty." + Loyalty.band(loyalty).name().toLowerCase(Locale.ROOT));
    }

    /** Happiness as 1 to 5 bars: thriving 5, content 4, unsettled 3, restless 2 (1 under 40). */
    public static int moodBars(double loyalty) {
        return switch (Loyalty.band(loyalty)) {
            case THRIVING -> 5;
            case CONTENT -> 4;
            case UNSETTLED -> 3;
            case RESTLESS -> loyalty >= 40 ? 2 : 1;
        };
    }

    public static int bandColour(double loyalty) {
        return switch (Loyalty.band(loyalty)) {
            case THRIVING -> 0xFF60E0E0;
            case CONTENT -> GREEN;
            case UNSETTLED -> AMBER;
            case RESTLESS -> RED;
        };
    }

    public static String fmt(double v) {
        return v >= 10 || v == Math.floor(v) ? String.valueOf(Math.round(v)) : String.format(Locale.ROOT, "%.1f", v);
    }

    /** A priority as a signed number: "+2", "0", "−1". */
    public static String priority(int p) {
        return p > 0 ? "+" + p : p < 0 ? "−" + -p : "0";
    }

    public static double days(SettlementView s, int mealsPerDay) {
        if (s.stats().need() > 0) return s.food() / s.stats().need();
        int n = s.villagers().size();
        return n == 0 ? Double.POSITIVE_INFINITY : s.food() / (n * (double) mealsPerDay);
    }

    public static Component food(SettlementView s, int mealsPerDay) {
        double d = days(s, mealsPerDay);
        return Double.isInfinite(d)
                ? Component.translatable("concord.screen.admin.food_meals", fmt(s.food()))
                : Component.translatable("concord.screen.admin.food_days", fmt(d));
    }
}
