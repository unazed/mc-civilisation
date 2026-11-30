package dev.concord.sim.econ;

/**
 * Where the economy reports what it did, step by step (see Trace). Callers check enabled() before
 * building a record, so a probe that's off costs one call. The game's probe writes JSON lines
 * while a trace is recording; forecasts and analysis can plug in their own.
 */
public interface Probe {
    boolean enabled();

    void emit(Trace t);

    Probe NONE = new Probe() {
        @Override
        public boolean enabled() {
            return false;
        }

        @Override
        public void emit(Trace t) {
        }
    };
}
