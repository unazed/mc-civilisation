package dev.concord.client;

import dev.concord.network.BuildPayload;
import dev.concord.network.WorkbenchViewPayload;
import dev.concord.network.WorkbenchViewPayload.Need;
import dev.concord.network.WorkbenchViewPayload.Option;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

/**
 * The Workbench: each settlement block, its materials against what the stockpiles hold, and a
 * Make button once it's researched and affordable. Locked ones say which tech unlocks them.
 * Refreshes every second.
 */
public class WorkbenchScreen extends Screen {
    private static final int WIDTH = 340, TOP = 34, ROW = 11, BLOCK = 46;
    private static final int GOLD = 0xFFFFD27F, WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF6060, GREEN = 0xFF80E080;

    private WorkbenchViewPayload view;

    public WorkbenchScreen(WorkbenchViewPayload view) {
        super(net.minecraft.network.chat.Component.translatable("block.concord.workbench"));
        this.view = view;
    }

    public net.minecraft.core.BlockPos pos() {
        return view.workbench();
    }

    /** New data; the buttons are only rebuilt when one changes (unlocked or affordable). */
    public void update(WorkbenchViewPayload view) {
        boolean same = buttons(view).equals(buttons(this.view));
        this.view = view;
        if (!same) rebuildWidgets();
    }

    private static java.util.List<Boolean> buttons(WorkbenchViewPayload v) {
        java.util.List<Boolean> out = new java.util.ArrayList<>();
        for (Option o : v.options()) {
            out.add(o.unlocked());
            out.add(o.affordable());
        }
        return out;
    }

    private int ticks;

    @Override
    public void tick() {
        if (++ticks % 20 == 0) ClientState.refresh("workbench", view.workbench());
    }

    @Override
    public void removed() {
        ClientState.closed("workbench", view.workbench());
    }

    private int left() {
        return width / 2 - WIDTH / 2;
    }

    @Override
    protected void init() {
        int y = TOP;
        for (Option o : view.options()) {
            Button make = dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.workbench.make"),
                    b -> PacketDistributor.sendToServer(new BuildPayload(view.workbench(), o.block())))
                    .bounds(left() + WIDTH - 60, y, 60, 18).build();
            make.active = o.unlocked() && o.affordable();
            if (o.unlocked()) addRenderableWidget(make);
            y += BLOCK;
        }
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.done"), b -> onClose())
                .bounds(width / 2 - 50, height - 28, 100, 20).build());
    }

    @Override
    public void renderBackground(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.renderBackground(g, mouseX, mouseY, partialTick);
        int left = left();
        g.fill(left - 10, 4, left + WIDTH + 10, height - 4, 0xC0101010);
        g.renderOutline(left - 10, 4, WIDTH + 20, height - 8, 0xFF3A3A3A);
        g.fill(left - 10, height - 34, left + WIDTH + 10, height - 33, 0xFF3A3A3A);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int left = left();
        g.drawCenteredString(font, Component.translatable("concord.screen.workbench.title", view.settlement()), width / 2, 14, GOLD);
        int y = TOP;
        for (Option o : view.options()) {
            g.renderItem(o.icon(), left, y);
            g.drawString(font, o.icon().getHoverName(), left + 22, y + 4, o.unlocked() ? WHITE : GREY);
            if (!o.unlocked()) {
                g.drawString(font, Component.translatable("concord.screen.workbench.needs_tech",
                        Component.translatable("concord.tech." + o.tech())), left + WIDTH - 4
                        - font.width(Component.translatable("concord.screen.workbench.needs_tech", Component.translatable("concord.tech." + o.tech()))),
                        y + 4, 0xFF707070);
            }
            int ny = y + 20;
            int nx = left + 22;
            for (Need n : o.needs()) {
                Component text = Component.literal(n.count() + "× ").append(Component.translatable(n.label()))
                        .append(" (" + n.have() + ")");
                int w = font.width(text) + 10;
                if (nx + w > left + WIDTH) {
                    nx = left + 22;
                    ny += ROW;
                }
                g.drawString(font, text, nx, ny, !o.unlocked() ? 0xFF707070 : n.have() >= n.count() ? GREEN : RED);
                nx += w;
            }
            y += BLOCK;
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
