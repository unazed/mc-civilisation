package dev.concord.heat;

/**
 * A block with a temperature (agreed design, 2026-12-03): a firebox, an oven. Each second Heat puts
 * every loaded one in one thermal network with the rooms they're in (and the outside air), steps it,
 * and tells each how hot it now is.
 */
public interface HeatBody {
    /** K. */
    double temperature();

    void temperature(double kelvin);

    /** J/K. */
    double capacity();

    /** W/K to the air of the room it stands in (a firebox's includes the heat its exhaust carries off). */
    double loss();

    /**
     * An outer shell, for a body hot inside and cooler outside (a firebox's lining): the body is the
     * inside, joined to the shell through the lining; the shell alone loses heat to the room, by
     * convection and radiation. Null: the body loses to the room directly (loss()).
     */
    default Shell shell() {
        return null;
    }

    /** A body's outer shell (see shell()). */
    interface Shell {
        /** J/K. */
        double capacity();

        /** K. */
        double temperature();

        void temperature(double kelvin);

        /** W/K through the lining, inside to shell. */
        double lining();

        /** m² of shell open to the room's air. */
        double surface();
    }

    /** W/K straight to the outside air (a firebox's exhaust up its flue). */
    default double exhaust() {
        return 0;
    }

    /** Heat it makes (W, a fire) or takes (negative: an oven's loaves) over the next second. */
    double heatIn();

    /**
     * W/K across a face it shares with another body; the pair takes the lesser of their two. A fire
     * against iron plate gives freely (Heat.CONTACT); an oven's hearth lets little through.
     */
    default double contact() {
        return Heat.CONTACT;
    }

    /** Whether it heats what touches it (a firebox). */
    default boolean fire() {
        return false;
    }

    /** The second is over at its new temperature: burn, bake, record. */
    void heated(double seconds);

    /** Its recent readings, oldest first: times (game hours), then °C, then anything else it charts. */
    float[][] history();

    /**
     * The blocks it fills, if more than its own (a boiler's whole shell): bodies touching any of them
     * exchange heat with it. Null: its own block.
     */
    default java.util.Collection<net.minecraft.core.BlockPos> cells() {
        return null;
    }

    /**
     * Held at its temperature for the second (a boiling drum: what comes in boils water rather than
     * warming it), instead of warmed by what comes in; what did is told to took().
     */
    default boolean held() {
        return false;
    }

    /** A held body's second: what came into each of its cells by contact (W; negative went out), and what it lost to its room (W). */
    default void took(java.util.Map<net.minecraft.core.BlockPos, Double> byCell, double lost) {
    }

    /** The least °C its work needs (NaN: none). */
    default double minimum() {
        return Double.NaN;
    }
}
