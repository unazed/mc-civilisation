package dev.concord.sim.forecast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Setting a value deep in parsed JSON by path: "farms[0].width", "rules.tending". Missing objects are made on the way. */
final class Paths {
    private Paths() {
    }

    @SuppressWarnings("unchecked")
    static void set(Object root, String path, Object value) {
        List<Object> keys = keys(path);
        Object at = root;
        for (int k = 0; k < keys.size(); k++) {
            Object key = keys.get(k);
            boolean last = k == keys.size() - 1;
            Object next = last ? value : keys.get(k + 1) instanceof Integer ? new ArrayList<>() : new LinkedHashMap<String, Object>();
            if (key instanceof Integer n) {
                if (!(at instanceof List<?>)) throw new IllegalArgumentException(path + ": not a list before [" + n + "]");
                List<Object> list = (List<Object>) at;
                if (n >= list.size()) throw new IllegalArgumentException(path + ": no item " + n);
                if (last) list.set(n, value);
                at = list.get(n);
            } else {
                if (!(at instanceof Map<?, ?>)) throw new IllegalArgumentException(path + ": not an object before ." + key);
                Map<String, Object> map = (Map<String, Object>) at;
                if (last) map.put((String) key, value);
                else if (map.get(key) == null) map.put((String) key, next);
                at = map.get(key);
            }
        }
    }

    private static List<Object> keys(String path) {
        List<Object> out = new ArrayList<>();
        for (String part : path.split("\\.")) {
            int b = part.indexOf('[');
            if (b < 0) {
                out.add(part);
                continue;
            }
            if (b > 0) out.add(part.substring(0, b));
            for (String idx : part.substring(b + 1).split("\\]\\[?")) {
                if (!idx.isEmpty()) out.add(Integer.parseInt(idx));
            }
        }
        return out;
    }
}
