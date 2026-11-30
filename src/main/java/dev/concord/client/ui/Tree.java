package dev.concord.client.ui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Groups with children as Table rows: each group's row, then (if it's open in folds) its
 * children's. Columns tell them apart with isGroup(); the group's first column is usually
 * Cell.expander.
 */
public final class Tree {
    private Tree() {
    }

    /** A group's row (child null, index -1) or one of its children's. */
    public record Row<G, C>(G group, Object groupKey, C child, int index) {
        public boolean isGroup() {
            return index < 0;
        }

        /** Stable across updates, for the Table's key. */
        public Object key() {
            return isGroup() ? groupKey : groupKey + "#" + index;
        }
    }

    public static <G, C> List<Row<G, C>> rows(List<G> groups, Function<G, Object> key, Function<G, List<C>> children, Folds folds) {
        List<Row<G, C>> out = new ArrayList<>();
        for (G g : groups) {
            Object k = key.apply(g);
            out.add(new Row<>(g, k, null, -1));
            if (!folds.isOpen(k)) continue;
            List<C> kids = children.apply(g);
            for (int i = 0; i < kids.size(); i++) out.add(new Row<>(g, k, kids.get(i), i));
        }
        return out;
    }
}
