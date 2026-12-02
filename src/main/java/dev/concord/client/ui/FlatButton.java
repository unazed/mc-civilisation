package dev.concord.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The mod's button: a flat dark box with a thin outline, like the kit's panels, in place of
 * vanilla's stone. Lit when hovered or focused, dim when it can't be pressed. Made like a vanilla
 * one: FlatButton.of(label, onPress).bounds(x, y, w, h).build().
 */
public final class FlatButton extends Button {
    private static final int FILL = 0xC0181818, FILL_HOT = 0xE0303030, LINE = 0xFF4A4A4A, LINE_HOT = 0xFFA0A0A0,
            TEXT = 0xFFE0E0E0, TEXT_HOT = 0xFFFFD27F, TEXT_OFF = 0xFF606060, LINE_OFF = 0xFF303030;

    private FlatButton(int x, int y, int w, int h, Component label, OnPress onPress) {
        super(x, y, w, h, label, onPress, DEFAULT_NARRATION);
    }

    public static Builder of(Component label, OnPress onPress) {
        return new Builder(label, onPress);
    }

    @Override
    protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        boolean hot = active && isHoveredOrFocused();
        g.fill(getX(), getY(), getX() + width, getY() + height, hot ? FILL_HOT : FILL);
        g.renderOutline(getX(), getY(), width, height, !active ? LINE_OFF : hot ? LINE_HOT : LINE);
        var font = Minecraft.getInstance().font;
        Component label = getMessage();
        int colour = !active ? TEXT_OFF : hot ? TEXT_HOT : TEXT;
        int tw = font.width(label), ty = getY() + (height - 8) / 2;
        if (tw <= width - 4) {
            g.drawString(font, label, getX() + (width - tw) / 2, ty, colour);
        } else {
            g.enableScissor(getX() + 2, getY(), getX() + width - 2, getY() + height);
            g.drawString(font, label, getX() + 3, ty, colour);
            g.disableScissor();
        }
    }

    public static final class Builder {
        private final Component label;
        private final OnPress onPress;
        private int x, y, w = 150, h = 20;

        private Builder(Component label, OnPress onPress) {
            this.label = label;
            this.onPress = onPress;
        }

        public Builder bounds(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            return this;
        }

        public FlatButton build() {
            return new FlatButton(x, y, w, h, label, onPress);
        }
    }
}
