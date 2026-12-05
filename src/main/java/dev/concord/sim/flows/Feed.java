package dev.concord.sim.flows;

/**
 * An endless source or sink of fluid for testing (the creative liquid and gas sources and sinks): a
 * reservoir at the outside's pressure that never runs dry or fills, joined to the network one way,
 * with both a flow and a pressure set as limits, as a bench power supply's current and voltage are.
 * It moves its flow (a source into the network, a sink out of it) as a displacement pump does, unless
 * that would take more push than its pressure: then it pushes with its pressure and the flow drops
 * (the pump's relief valve, set to it). It never moves more than its flow, pushed or not: a sink set
 * to no pressure only takes what comes, up to its flow. A source's fluid comes in at its temperature
 * with its shares; a sink takes whatever reaches it.
 *
 * @param source  whether it gives (else it takes)
 * @param kgPerSecond the most it moves
 * @param pascals the most it pushes (a sink: pulls), over the outside's
 * @param kelvin  a source's fluid's temperature
 * @param shares  a source's fluid's carried shares (null: none)
 */
public record Feed(boolean source, double kgPerSecond, double pascals, double kelvin, double[] shares) {
    /** The small volume the network's pipes join (m³), as a pump's. */
    private static final double VOLUME = 1e-3;
    /** How little its flow gives way (Pa a kg/s past it). */
    public static final double STIFFNESS = Pumping.STIFFNESS * 1000;

    /**
     * Puts it in a network at height z (m): the reservoir, the volume pipes join, and the one-way link
     * between them (bore: m). Returns {the volume's node, the link}; the link's flow is what it's
     * moving (positive: as it should go).
     */
    public int[] build(FluidNetwork net, double z, double bore) {
        int reservoir = net.fixed(z, 0);
        if (source) {
            if (shares != null) net.shares(reservoir, shares);
            net.holdTemperature(reservoir, kelvin);
        }
        int volume = net.junction(VOLUME, z);
        int link = source ? net.pipe(reservoir, volume, 0.5, bore) : net.pipe(volume, reservoir, 0.5, bore);
        net.oneWay(link, true);
        // A relief of 0 is none to the solver: a millipascal is no push to speak of. Stiff as a cylinder's
        // admission: at a pump's stiffness a source into a condenser's vacuum let half as much again through.
        net.displacement(link, Math.max(0, kgPerSecond), STIFFNESS, Math.max(1e-3, pascals));
        return new int[]{volume, link};
    }

    /** What changes it in a network's signature. */
    public String signature() {
        StringBuilder b = new StringBuilder(source ? "S" : "K").append(kgPerSecond).append('p').append(pascals)
                .append('@').append(Math.round(kelvin * 10));
        if (shares != null) for (double s : shares) b.append(',').append(s);
        return b.toString();
    }
}
