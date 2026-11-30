package dev.concord.client.ui;

/** A rectangle on screen, in GUI pixels. */
public record Rect(int x, int y, int w, int h) {
    public int right() {
        return x + w;
    }

    public int bottom() {
        return y + h;
    }

    public boolean contains(double px, double py) {
        return px >= x && px < x + w && py >= y && py < y + h;
    }

    /** The left part, w wide. */
    public Rect left(int width) {
        return new Rect(x, y, Math.min(w, width), h);
    }

    /** What's right of the first width pixels, less a gap. */
    public Rect rightOf(int width, int gap) {
        return new Rect(x + width + gap, y, Math.max(0, w - width - gap), h);
    }

    /** The top part, h high. */
    public Rect top(int height) {
        return new Rect(x, y, w, Math.min(h, height));
    }

    /** What's below the first height pixels, less a gap. */
    public Rect below(int height, int gap) {
        return new Rect(x, y + height + gap, w, Math.max(0, h - height - gap));
    }
}
