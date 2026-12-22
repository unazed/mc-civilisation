package dev.concord.client.ui;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.world.item.ItemStack;

/** An item's icon at the size of a line of text, to go before its name. */
public final class Icon {
    /** How wide one is, and how much room it takes before the text. */
    public static final int SIZE = 10, STEP = 14;

    private Icon() {
    }

    public static void draw(GuiGraphics g, ItemStack icon, int x, int y, int size) {
        if (icon.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(size / 16f, size / 16f, 1);
        g.renderItem(icon, 0, 0);
        g.pose().popPose();
    }

    /** One beside a line of text at y: how far along the text starts (0 with no icon). */
    public static int line(GuiGraphics g, ItemStack icon, int x, int y) {
        draw(g, icon, x, y - 1, SIZE);
        return room(icon);
    }

    public static int room(ItemStack icon) {
        return icon.isEmpty() ? 0 : STEP;
    }
}
