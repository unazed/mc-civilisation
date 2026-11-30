package dev.concord.client.ui;

import java.util.HashSet;
import java.util.Set;

/**
 * Which groups are folded, for anything that folds (Sidebar groups, Tree rows in a Table). Each
 * starts open or closed by default; toggling flips one. Keys are anything with equals.
 */
public final class Folds {
    private final boolean openByDefault;
    private final Set<Object> flipped = new HashSet<>();

    private Folds(boolean openByDefault) {
        this.openByDefault = openByDefault;
    }

    /** Groups start unfolded (a sidebar). */
    public static Folds open() {
        return new Folds(true);
    }

    /** Groups start folded (lists that can grow without limit). */
    public static Folds closed() {
        return new Folds(false);
    }

    public boolean isOpen(Object key) {
        return openByDefault != flipped.contains(key);
    }

    public void toggle(Object key) {
        if (!flipped.remove(key)) flipped.add(key);
    }

    public void set(Object key, boolean open) {
        if (open == openByDefault) flipped.remove(key);
        else flipped.add(key);
    }

    /** "▾ label" when open, "▸ label" when folded. */
    public String label(Object key, String text) {
        return (isOpen(key) ? "▾ " : "▸ ") + text;
    }
}
