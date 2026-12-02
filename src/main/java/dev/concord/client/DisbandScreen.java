package dev.concord.client;

import dev.concord.network.AdminSnapshotPayload;
import dev.concord.network.AdminSnapshotPayload.SettlementView;
import dev.concord.network.DisbandPayload;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Confirms disbanding a settlement and decides where its villagers go: so many to each other
 * settlement, the rest forgotten. For the capital it only confirms, since the whole colony ends.
 */
public class DisbandScreen extends Screen {
    private static final int WIDTH = 260;

    private final Screen parent;
    private final AdminSnapshotPayload snapshot;
    private final SettlementView target;
    private AllocationList moves;

    public DisbandScreen(Screen parent, AdminSnapshotPayload snapshot, SettlementView target) {
        super(Component.translatable("concord.screen.disband.title", target.summary().name()));
        this.parent = parent;
        this.snapshot = snapshot;
        this.target = target;
    }

    private boolean capital() {
        return target.summary().capital();
    }

    @Override
    protected void init() {
        int x = (width - WIDTH) / 2;
        int y = height / 2 - 20;
        if (!capital() && !target.villagers().isEmpty()) {
            if (moves == null) {
                List<AllocationList.Row> rows = new ArrayList<>();
                for (SettlementView other : snapshot.settlements()) {
                    if (other.summary().id().equals(target.summary().id())) continue;
                    rows.add(new AllocationList.Row(other.summary().id(), other.summary().name(),
                            Component.translatable("concord.screen.disband.has", other.villagers().size()).getString(),
                            target.villagers().size()));
                }
                moves = new AllocationList(rows, 6, () -> {});
                moves.cap(target.villagers().size());
            }
            moves.place(x, y, WIDTH);
            y += moves.height() + 22;
        } else {
            y += 30;
        }
        Component confirm = Component.translatable(capital() ? "concord.screen.disband.confirm_colony" : "concord.screen.disband.confirm")
                .withStyle(ChatFormatting.RED);
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(confirm, b -> {
            PacketDistributor.sendToServer(new DisbandPayload(target.summary().id(), moves == null ? List.of() : moves.chosen()));
            minecraft.setScreen(parent);
        }).bounds(x, y, WIDTH / 2 - 4, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.cancel"), b -> minecraft.setScreen(parent))
                .bounds(x + WIDTH / 2 + 4, y, WIDTH / 2 - 4, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = (width - WIDTH) / 2;
        int top = height / 2 - 76;
        g.drawCenteredString(font, title, width / 2, top, 0xFFFFD27F);
        int n = target.villagers().size();
        Component text = capital()
                ? Component.translatable("concord.screen.disband.capital", target.summary().name(), snapshot.colonyName(), snapshot.settlements().size())
                : n == 0
                ? Component.translatable("concord.screen.disband.empty", target.summary().name())
                : Component.translatable("concord.screen.disband.where", n);
        int ty = top + 18;
        for (FormattedCharSequence line : font.split(text, WIDTH)) {
            g.drawString(font, line, x, ty, 0xFFFFFFFF);
            ty += 10;
        }
        if (moves != null) {
            moves.render(g, font, mouseX, mouseY);
            int moving = moves.total();
            g.drawString(font, Component.translatable("concord.screen.disband.tally", moving, n - moving),
                    x, height / 2 - 20 + moves.height() + 6, n - moving > 0 ? 0xFFE0C060 : 0xFF80E080);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (moves != null && button == 0 && moves.mouseClicked(mouseX, mouseY)) return true;
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (moves != null && moves.mouseScrolled(mouseX, mouseY, scrollY)) return true;
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
