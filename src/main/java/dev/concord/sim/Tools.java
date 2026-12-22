package dev.concord.sim;

import java.util.ArrayList;
import java.util.List;

/**
 * Work tools (the owner's design, 2026-12-22): a tool is a multiplier on one kind of work, beside
 * skill. With none a villager works as they always did, so a tool only ever helps. A workplace draws
 * them from the stockpiles it takes from, one a worker; a tool wears with the time its worker is on
 * shift and is gone when its life is spent, so the metal is a running cost. Copper is the first rung:
 * a better metal is another line here, quicker and longer lived. Pure.
 */
public final class Tools {
    private Tools() {
    }

    /** A kind of tool: its item, the work it's for, how much quicker that work goes with it, and its life (ticks on shift). */
    public record Tool(String item, Works.Work work, double speed, double life) {
    }

    /** A tool in use: what it is and the life left in it (ticks on shift). */
    public record Held(String item, double left) {
        /** After some ticks of work: itself with less left, or null, worn out. */
        public Held worn(double ticks) {
            double l = left - Math.max(0, ticks);
            return l > 0 ? new Held(item, l) : null;
        }

        /** The share of its life left (0 to 1). */
        public double share() {
            Tool t = of(item);
            return t == null || t.life() <= 0 ? 0 : Math.max(0, Math.min(1, left / t.life()));
        }
    }

    /** Copper: soft, so a modest gain and about six working days of eight hours. */
    public static final double COPPER_SPEED = 1.25, COPPER_LIFE = 48_000;

    public static final Tool COPPER_PICK = new Tool("concord:copper_pick", Works.MINING, COPPER_SPEED, COPPER_LIFE);
    public static final Tool COPPER_FELLING_AXE = new Tool("concord:copper_felling_axe", Works.FORESTRY, COPPER_SPEED, COPPER_LIFE);
    public static final Tool COPPER_HOE = new Tool("concord:copper_hoe", Works.FARMING, COPPER_SPEED, COPPER_LIFE);

    /** Every tool; those for one work, best first. */
    public static final List<Tool> ALL = List.of(COPPER_PICK, COPPER_FELLING_AXE, COPPER_HOE);

    public static Tool of(String item) {
        for (Tool t : ALL) if (t.item().equals(item)) return t;
        return null;
    }

    /** The tools for a work, best first (none: it's done bare-handed). */
    public static List<Tool> forWork(Works.Work work) {
        List<Tool> out = new ArrayList<>();
        if (work != null) for (Tool t : ALL) if (t.work().id().equals(work.id())) out.add(t);
        return out;
    }

    /** A new one, its whole life in it. */
    public static Held fresh(Tool tool) {
        return new Held(tool.item(), tool.life());
    }

    /** How much quicker a work goes with what's held (nothing, or a tool for another work: 1). */
    public static double speed(Held held, Works.Work work) {
        Tool t = held == null ? null : of(held.item());
        return t == null || work == null || !t.work().id().equals(work.id()) ? 1 : t.speed();
    }
}
