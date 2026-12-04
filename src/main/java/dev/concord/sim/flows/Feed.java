package dev.concord.sim.flows;

/**
 * An endless source or sink of fluid for testing (the creative liquid and gas sources and sinks): a
 * reservoir that never runs dry or fills, joined to the network one way. Held at a pressure, it gives
 * (or takes) whatever the network draws at that pressure, like an intake that never runs dry; set to
 * a flow, it pushes that many kg/s as a displacement pump does (a source into the network, a sink out
 * of it), its relief valve capping the push. A source's fluid comes in at its temperature with its
 * shares; a sink takes whatever reaches it.
 *
 * @param source  whether it gives (else it takes)
 * @param flow    whether it moves a set flow (else it holds a pressure)
 * @param kgPerSecond the flow, when it moves one
 * @param pascals the pressure over the outside's it's held at, when it holds one
 * @param kelvin  a source's fluid's temperature
 * @param shares  a source's fluid's carried shares (null: none)
 */
public record Feed(boolean source, boolean flow, double kgPerSecond, double pascals, double kelvin, double[] shares) {
    /** The small volume the network's pipes join (m³), as a pump's. */
    private static final double VOLUME = 1e-3;

    /**
     * Puts it in a network at height z (m): the reservoir, the volume pipes join, and the one-way link
     * between them (bore: m; relief: the most a flow's push may be, Pa). Returns {the volume's node,
     * the link}; the link's flow is what it's moving (positive: as it should go).
     */
    public int[] build(FluidNetwork net, double z, double bore, double relief) {
        int reservoir = net.fixed(z, flow ? 0 : pascals);
        if (source) {
            if (shares != null) net.shares(reservoir, shares);
            net.holdTemperature(reservoir, kelvin);
        }
        int volume = net.junction(VOLUME, z);
        int link = source ? net.pipe(reservoir, volume, 0.5, bore) : net.pipe(volume, reservoir, 0.5, bore);
        net.oneWay(link, true);
        if (flow) net.displacement(link, Math.max(0, kgPerSecond), Pumping.STIFFNESS, relief);
        return new int[]{volume, link};
    }

    /** What changes it in a network's signature. */
    public String signature() {
        StringBuilder b = new StringBuilder(source ? "S" : "K").append(flow ? 'f' : 'p').append(flow ? kgPerSecond : pascals)
                .append('@').append(Math.round(kelvin * 10));
        if (shares != null) for (double s : shares) b.append(',').append(s);
        return b.toString();
    }
}
