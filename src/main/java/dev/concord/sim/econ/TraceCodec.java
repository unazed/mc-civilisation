package dev.concord.sim.econ;

import java.util.HashMap;
import java.util.Map;

/** Traces as JSON lines: one object per line, its record type first as "type". */
public final class TraceCodec {
    private static final Map<String, Class<?>> TYPES = new HashMap<>();

    static {
        for (Class<?> c : Trace.class.getPermittedSubclasses()) TYPES.put(c.getSimpleName(), c);
    }

    private TraceCodec() {
    }

    public static String line(Trace t) {
        StringBuilder sb = new StringBuilder();
        Json.record(sb, (Record) t, t.getClass().getSimpleName());
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static Trace read(String line) {
        Map<String, Object> m = (Map<String, Object>) Json.parse(line);
        Class<?> c = TYPES.get((String) m.get("type"));
        if (c == null) throw new IllegalArgumentException("Unknown trace type " + m.get("type"));
        return (Trace) Json.record(m, c);
    }
}
