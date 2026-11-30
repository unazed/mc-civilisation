package dev.concord.sim.econ;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small JSON reader and writer for plain data: records (by their components), lists, maps with
 * string keys, primitive arrays, strings, numbers and booleans. NaN and infinities are written as
 * the strings "NaN", "Infinity" and "-Infinity". Doubles round-trip exactly (shortest repr), and
 * whole numbers are read as longs so large ones (block positions) keep every bit.
 */
public final class Json {
    private Json() {
    }

    // ---- writing ----

    public static String write(Object o) {
        StringBuilder sb = new StringBuilder();
        write(sb, o);
        return sb.toString();
    }

    /** Indented, for files people read and edit: objects break over lines, lists of plain values stay on one. */
    public static String pretty(Object o) {
        StringBuilder sb = new StringBuilder();
        pretty(sb, o, 0);
        return sb.append('\n').toString();
    }

    private static void pretty(StringBuilder sb, Object o, int indent) {
        if (o instanceof Record r) {
            Map<String, Object> m = new LinkedHashMap<>();
            for (RecordComponent c : r.getClass().getRecordComponents()) {
                try {
                    m.put(c.getName(), c.getAccessor().invoke(r));
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            o = m;
        }
        if (o instanceof Map<?, ?> m && !m.isEmpty()) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                sb.append(first ? "\n" : ",\n").append("  ".repeat(indent + 1));
                first = false;
                string(sb, String.valueOf(e.getKey()));
                sb.append(": ");
                pretty(sb, e.getValue(), indent + 1);
            }
            sb.append('\n').append("  ".repeat(indent)).append('}');
        } else if (o instanceof List<?> l && !flat(l)) {
            sb.append('[');
            for (int i = 0; i < l.size(); i++) {
                sb.append(i == 0 ? "\n" : ",\n").append("  ".repeat(indent + 1));
                pretty(sb, l.get(i), indent + 1);
            }
            sb.append('\n').append("  ".repeat(indent)).append(']');
        } else {
            write(sb, o);
        }
    }

    private static boolean flat(List<?> l) {
        for (Object e : l) {
            if (e instanceof Record || e instanceof Map<?, ?> || e instanceof List<?> inner && !flat(inner)) return false;
        }
        return true;
    }

    static void write(StringBuilder sb, Object o) {
        if (o == null) sb.append("null");
        else if (o instanceof String s) string(sb, s);
        else if (o instanceof Boolean b) sb.append(b.booleanValue());
        else if (o instanceof Double d) number(sb, d);
        else if (o instanceof Float f) number(sb, f.doubleValue());
        else if (o instanceof Long || o instanceof Integer || o instanceof Short || o instanceof Byte) sb.append(o);
        else if (o instanceof Enum<?> e) string(sb, e.name());
        else if (o instanceof Record r) record(sb, r, null);
        else if (o instanceof List<?> l) {
            sb.append('[');
            for (int i = 0; i < l.size(); i++) {
                if (i > 0) sb.append(',');
                write(sb, l.get(i));
            }
            sb.append(']');
        } else if (o instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) sb.append(',');
                first = false;
                string(sb, String.valueOf(e.getKey()));
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (o.getClass().isArray()) {
            sb.append('[');
            int n = Array.getLength(o);
            for (int i = 0; i < n; i++) {
                if (i > 0) sb.append(',');
                write(sb, Array.get(o, i));
            }
            sb.append(']');
        } else {
            throw new IllegalArgumentException("Can't write " + o.getClass());
        }
    }

    /** A record as an object; with a type, that goes first as "type". */
    static void record(StringBuilder sb, Record r, String type) {
        sb.append('{');
        boolean first = true;
        if (type != null) {
            sb.append("\"type\":");
            string(sb, type);
            first = false;
        }
        for (RecordComponent c : r.getClass().getRecordComponents()) {
            if (!first) sb.append(',');
            first = false;
            string(sb, c.getName());
            sb.append(':');
            try {
                write(sb, c.getAccessor().invoke(r));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        }
        sb.append('}');
    }

    private static void number(StringBuilder sb, double d) {
        if (Double.isNaN(d)) sb.append("\"NaN\"");
        else if (Double.isInfinite(d)) sb.append(d > 0 ? "\"Infinity\"" : "\"-Infinity\"");
        else sb.append(Double.toString(d));
    }

    private static void string(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        sb.append('"');
    }

    // ---- reading ----

    /** Parses JSON into maps (insertion-ordered), lists, strings, Long or Double, Boolean and null. */
    public static Object parse(String text) {
        Reader r = new Reader(text);
        Object v = r.value();
        r.space();
        if (r.i != text.length()) throw r.error("trailing text");
        return v;
    }

    private static final class Reader {
        final String s;
        int i;

        Reader(String s) {
            this.s = s;
        }

        IllegalArgumentException error(String what) {
            return new IllegalArgumentException(what + " at " + i);
        }

        void space() {
            while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++;
        }

        Object value() {
            space();
            if (i >= s.length()) throw error("unexpected end");
            char c = s.charAt(i);
            if (c == '{') return object();
            if (c == '[') return list();
            if (c == '"') return string();
            if (s.startsWith("true", i)) {
                i += 4;
                return Boolean.TRUE;
            }
            if (s.startsWith("false", i)) {
                i += 5;
                return Boolean.FALSE;
            }
            if (s.startsWith("null", i)) {
                i += 4;
                return null;
            }
            return number();
        }

        Map<String, Object> object() {
            Map<String, Object> out = new LinkedHashMap<>();
            i++;
            space();
            if (s.charAt(i) == '}') {
                i++;
                return out;
            }
            while (true) {
                space();
                String key = string();
                space();
                if (s.charAt(i++) != ':') throw error("expected :");
                out.put(key, value());
                space();
                char c = s.charAt(i++);
                if (c == '}') return out;
                if (c != ',') throw error("expected , or }");
            }
        }

        List<Object> list() {
            List<Object> out = new ArrayList<>();
            i++;
            space();
            if (s.charAt(i) == ']') {
                i++;
                return out;
            }
            while (true) {
                out.add(value());
                space();
                char c = s.charAt(i++);
                if (c == ']') return out;
                if (c != ',') throw error("expected , or ]");
            }
        }

        String string() {
            if (s.charAt(i) != '"') throw error("expected string");
            i++;
            StringBuilder sb = new StringBuilder();
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return sb.toString();
                if (c != '\\') {
                    sb.append(c);
                    continue;
                }
                char e = s.charAt(i++);
                switch (e) {
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case 't' -> sb.append('\t');
                    case 'b' -> sb.append('\b');
                    case 'f' -> sb.append('\f');
                    case 'u' -> {
                        sb.append((char) Integer.parseInt(s.substring(i, i + 4), 16));
                        i += 4;
                    }
                    default -> sb.append(e);
                }
            }
        }

        Object number() {
            int start = i;
            boolean real = false;
            while (i < s.length()) {
                char c = s.charAt(i);
                if (c == '.' || c == 'e' || c == 'E') real = true;
                else if (!(c == '-' || c == '+' || (c >= '0' && c <= '9'))) break;
                i++;
            }
            String t = s.substring(start, i);
            if (t.isEmpty()) throw error("unexpected character");
            if (real) return Double.parseDouble(t);
            try {
                return Long.parseLong(t);
            } catch (NumberFormatException e) {
                return Double.parseDouble(t);
            }
        }
    }

    // ---- into types ----

    /** Turns a parsed value into the given type: records by component name, lists, arrays, numbers, strings. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static Object to(Object v, Type type) {
        if (type instanceof ParameterizedType pt) {
            Class<?> raw = (Class<?>) pt.getRawType();
            if (List.class.isAssignableFrom(raw)) {
                if (v == null) return null;
                List<Object> out = new ArrayList<>();
                for (Object e : (List<?>) v) out.add(to(e, pt.getActualTypeArguments()[0]));
                return out;
            }
            if (Map.class.isAssignableFrom(raw)) {
                if (v == null) return null;
                Map<String, Object> out = new LinkedHashMap<>();
                for (Map.Entry<String, Object> e : ((Map<String, Object>) v).entrySet()) {
                    out.put(e.getKey(), to(e.getValue(), pt.getActualTypeArguments()[1]));
                }
                return out;
            }
            type = raw;
        }
        Class<?> c = (Class<?>) type;
        if (c == double.class || c == Double.class) return v == null && c == Double.class ? null : real(v);
        if (c == float.class || c == Float.class) return v == null && c == Float.class ? null : (float) real(v);
        if (c == long.class || c == Long.class) {
            if (v == null) return c == Long.class ? null : (Object) 0L;
            return ((Number) v).longValue();
        }
        if (c == int.class || c == Integer.class) {
            if (v == null) return c == Integer.class ? null : (Object) 0;
            return ((Number) v).intValue();
        }
        if (c == boolean.class || c == Boolean.class) {
            if (v == null) return c == Boolean.class ? null : (Object) false;
            return v;
        }
        if (c == String.class) return v;
        if (v == null) return null;
        if (c.isEnum()) return Enum.valueOf((Class<Enum>) c, (String) v);
        if (c.isArray()) {
            List<?> l = (List<?>) v;
            Object out = Array.newInstance(c.getComponentType(), l.size());
            for (int k = 0; k < l.size(); k++) Array.set(out, k, to(l.get(k), c.getComponentType()));
            return out;
        }
        if (c.isRecord()) return record((Map<String, Object>) v, c);
        if (c == Object.class) return v;
        throw new IllegalArgumentException("Can't read " + c);
    }

    private static double real(Object v) {
        if (v == null) return Double.NaN;
        if (v instanceof Number n) return n.doubleValue();
        return switch ((String) v) {
            case "NaN" -> Double.NaN;
            case "Infinity" -> Double.POSITIVE_INFINITY;
            case "-Infinity" -> Double.NEGATIVE_INFINITY;
            default -> Double.parseDouble((String) v);
        };
    }

    static <R> R record(Map<String, Object> m, Class<R> c) {
        RecordComponent[] comps = c.getRecordComponents();
        Class<?>[] types = new Class<?>[comps.length];
        Object[] args = new Object[comps.length];
        for (int k = 0; k < comps.length; k++) {
            types[k] = comps[k].getType();
            args[k] = to(m.get(comps[k].getName()), comps[k].getGenericType());
        }
        try {
            Constructor<R> ctor = c.getDeclaredConstructor(types);
            ctor.setAccessible(true);
            return ctor.newInstance(args);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Can't make " + c.getSimpleName(), e);
        }
    }
}
