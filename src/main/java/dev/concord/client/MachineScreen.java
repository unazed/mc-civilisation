package dev.concord.client;

import dev.concord.block.QuernBlockEntity;
import dev.concord.menu.MachineMenu;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;

/**
 * A Quern's or an Oven's screen, laid out like a furnace's: what goes in on the left, an arrow
 * that fills as it's worked, what comes out on the right; an oven's fuel under its flour with a
 * flame between. A bakehouse's station shows just that, to look at; a machine on its own has the
 * player's inventory below.
 */
public class MachineScreen extends AbstractContainerScreen<MachineMenu> {
    private static final int LABEL = 0x404040;
    private static final int EMPTY = 0xFF8B8B8B, DONE = 0xFFFFFFFF, FIRE = 0xFFE8742A, GLOW = 0xFFF7D23C;
    private static final int ARROW_X = 81, ARROW_W = 22, FLAME_X = 57, FLAME_H = 14;
    private final int arrowY, flameY;
    /** The flame's shape, as rows of x, y, width, height. */
    private static final int[][] FLAME = {{6, 0, 2, 2}, {6, 2, 4, 1}, {4, 3, 6, 2}, {4, 5, 8, 1}, {2, 6, 10, 5}, {4, 11, 6, 3}};

    public MachineScreen(MachineMenu menu, Inventory inventory, Component title) {
        super(menu, inventory, title);
        imageWidth = 176;
        int middle = MachineMenu.middle(menu.kind()), inv = MachineMenu.invY(menu.kind());
        arrowY = middle;
        flameY = middle + 1;
        imageHeight = menu.locked() ? MachineMenu.bottom(menu.kind()) + 8 : inv + 82;
        inventoryLabelY = inv - 11;
    }

    @Override
    protected void renderBg(GuiGraphics g, float partialTick, int mouseX, int mouseY) {
        int x = leftPos, y = topPos;
        StockpileScreen.panel(g, x, y, imageWidth, imageHeight);
        Slot out = menu.output();
        for (Slot s : menu.slots) {
            if (s == out) StockpileScreen.inset(g, x + s.x - 5, y + s.y - 5, 26, 26);
            else StockpileScreen.inset(g, x + s.x - 1, y + s.y - 1, 18, 18);
        }
        arrow(g, x + ARROW_X, y + arrowY, ARROW_W, EMPTY);
        arrow(g, x + ARROW_X, y + arrowY, Mth.ceil(menu.progress() * ARROW_W), DONE);
        if (menu.kind() == MachineMenu.Kind.OVEN) {
            flame(g, x + FLAME_X, y + flameY, FLAME_H, EMPTY);
            int lit = Mth.ceil(menu.flame() * FLAME_H);
            flame(g, x + FLAME_X, y + flameY, lit, FIRE);
            int core = Math.min(lit, 6);
            if (core > 0) g.fill(x + FLAME_X + 5, y + flameY + FLAME_H - core, x + FLAME_X + 9, y + flameY + FLAME_H, GLOW);
        }
    }

    /** An arrow pointing right, 22 by 16, drawn as far as so many columns. */
    private static void arrow(GuiGraphics g, int x, int y, int columns, int colour) {
        for (int c = 0; c < Math.min(columns, ARROW_W); c++) {
            int half = c < 14 ? 2 : 6 - (c - 14) * 6 / 8;
            g.fill(x + c, y + 8 - half, x + c + 1, y + 8 + Math.max(half, 1), colour);
        }
    }

    /** The flame, its lowest so many rows. */
    private static void flame(GuiGraphics g, int x, int y, int rows, int colour) {
        int top = FLAME_H - Math.min(rows, FLAME_H);
        for (int[] r : FLAME) {
            int from = Math.max(r[1], top), to = r[1] + r[3];
            if (from < to) g.fill(x + r[0], y + from, x + r[0] + r[2], y + to, colour);
        }
    }

    @Override
    protected void renderLabels(GuiGraphics g, int mouseX, int mouseY) {
        g.drawString(font, title, titleLabelX, titleLabelY, LABEL, false);
        if (!menu.locked()) {
            g.drawString(font, playerInventoryTitle, inventoryLabelX, inventoryLabelY, LABEL, false);
            return;
        }
        if (minecraft != null && minecraft.level != null && minecraft.level.getBlockEntity(menu.pos()) instanceof QuernBlockEntity quern
                && !quern.worker().isEmpty()) {
            String who = font.plainSubstrByWidth(quern.worker(), 90);
            g.drawString(font, who, imageWidth - 8 - font.width(who), titleLabelY, LABEL, false);
        }
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        renderTooltip(g, mouseX, mouseY);
        if (menu.kind() == MachineMenu.Kind.OVEN && menu.getCarried().isEmpty()
                && isHovering(FLAME_X, flameY, 12, FLAME_H, mouseX, mouseY)) {
            g.renderTooltip(font, Component.translatable("concord.screen.bakehouse.heat", menu.loaves()), mouseX, mouseY);
        }
    }
}
