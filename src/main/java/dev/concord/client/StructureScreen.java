package dev.concord.client;

import dev.concord.structure.Example;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

/**
 * A structure's example over the whole window (from its JEI page's "Full view"): drag to turn, the
 * wheel to zoom, the layer line to peel it; a block hovered is named. Escape goes back to where it
 * was opened from.
 */
public class StructureScreen extends Screen {
    private static final int INK = 0xFFE0E0E0, FAINT = 0xFFA0A0A0, LINK = 0xFFFFFFA0;
    private final Example example;
    private final Screen from;
    private final StructureView.View view;

    public StructureScreen(Example example, Screen from) {
        super(Component.translatable("concord.example." + example.id()));
        this.example = example;
        this.from = from;
        this.view = StructureView.of(example);
    }

    private int layers() {
        return example.reach()[1];
    }

    /** Where the layer line's parts start and end: the step down, the step up, "All", "Back". */
    private int[] xs() {
        int x = 8 + font.width(Component.translatable("concord.jei.structure.layer")) + 5;
        int text = x + font.width("◀") + 3, up = text + font.width(view.layers(layers())) + 3, all = up + font.width("▶") + 8;
        int back = all + font.width(Component.translatable("concord.jei.structure.all")) + 10;
        return new int[]{x - 2, text, up - 1, up + font.width("▶") + 2, all - 2, back - 5, back - 2, back + font.width(Component.translatable("concord.jei.structure.back")) + 2};
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partial) {
        g.fill(0, 0, width, height, 0xF0101014);
        StructureView.draw(g, example, view, 0, 18, width, height - 36);
        g.drawString(font, example.size().isEmpty() ? title : title.copy().append(" · " + example.size()), 8, 6, INK, false);
        int y = height - 14;
        int[] xs = xs();
        boolean line = mouseY >= y - 2;
        g.drawString(font, Component.translatable("concord.jei.structure.layer"), 8, y, FAINT, false);
        g.drawString(font, "◀", xs[0] + 2, y, line && mouseX >= xs[0] && mouseX < xs[1] ? LINK : INK, false);
        g.drawString(font, view.layers(layers()), xs[1], y, INK, false);
        g.drawString(font, "▶", xs[2] + 1, y, line && mouseX >= xs[2] && mouseX < xs[3] ? LINK : INK, false);
        g.drawString(font, Component.translatable("concord.jei.structure.all"), xs[4] + 2, y, view.layer < 0 ? FAINT : line && mouseX >= xs[4] && mouseX < xs[5] ? LINK : INK, false);
        g.drawString(font, Component.translatable("concord.jei.structure.back"), xs[6] + 2, y, line && mouseX >= xs[6] && mouseX < xs[7] ? LINK : INK, false);
        BlockPos at = StructureView.pick(example, view, 0, 18, width, height - 36, mouseX, mouseY);
        if (at != null) g.renderTooltip(font, example.blocks().get(at).getBlock().getName(), mouseX, mouseY);
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partial) {
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseY >= height - 16) {
            int[] xs = xs();
            if (mouseX >= xs[0] && mouseX < xs[1]) view.step(layers(), -1);
            else if (mouseX >= xs[2] && mouseX < xs[3]) view.step(layers(), 1);
            else if (mouseX >= xs[4] && mouseX < xs[5]) view.step(layers(), 0);
            else if (mouseX >= xs[6] && mouseX < xs[7]) onClose();
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (button == 0) view.turn(dragX, dragY);
        return true;
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        view.zoom(scrollY);
        return true;
    }

    @Override
    public void onClose() {
        view.dragged = 0;
        minecraft.setScreen(from);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
