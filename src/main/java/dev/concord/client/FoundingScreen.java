package dev.concord.client;

import dev.concord.network.FoundSettlementPayload;
import dev.concord.network.OpenFoundingScreenPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayList;
import java.util.List;

/**
 * Asks for the colony name (first settlement only) and the settlement name. A settlement after
 * the capital also needs settlers: a number of villagers from each settlement that can spare them.
 */
public class FoundingScreen extends Screen {
    private static final int FIELD_WIDTH = 220;
    private static final int ROW = 12;
    private static final int LIST_ROWS = 8;

    private final OpenFoundingScreenPayload info;
    private AllocationList settlers;
    private EditBox colonyField;
    private EditBox settlementField;
    private Button confirm;
    private int listTop;

    public FoundingScreen(OpenFoundingScreenPayload info) {
        super(Component.translatable("concord.screen.found.title"));
        this.info = info;
    }

    private boolean needsSettlers() {
        return !info.needsColonyName();
    }

    private int x() {
        return (width - FIELD_WIDTH) / 2;
    }

    private int top() {
        return needsSettlers() ? height / 2 - 90 : height / 2 - 40;
    }

    @Override
    protected void init() {
        int x = x();
        int y = top();

        if (info.needsColonyName()) {
            colonyField = new EditBox(font, x, y, FIELD_WIDTH, 20, Component.translatable("concord.screen.found.colony"));
            colonyField.setMaxLength(info.maxNameLength());
            colonyField.setResponder(s -> updateConfirm());
            addRenderableWidget(colonyField);
            y += 40;
        }

        settlementField = new EditBox(font, x, y, FIELD_WIDTH, 20, Component.translatable("concord.screen.found.settlement"));
        settlementField.setMaxLength(info.maxNameLength());
        settlementField.setResponder(s -> updateConfirm());
        addRenderableWidget(settlementField);
        y += 32;

        if (needsSettlers()) {
            if (settlers == null) {
                List<AllocationList.Row> rows = new ArrayList<>();
                for (OpenFoundingScreenPayload.Source src : info.sources()) {
                    rows.add(new AllocationList.Row(src.id(), src.name(),
                            Component.translatable("concord.screen.found.source", src.villagers(), src.spare()).getString(), src.spare()));
                }
                settlers = new AllocationList(rows, LIST_ROWS, this::updateConfirm);
            }
            listTop = y + 14;
            settlers.place(x, listTop, FIELD_WIDTH);
            y = listTop + settlers.height() + 8;
        }

        confirm = addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("concord.screen.found.confirm"), b -> submit())
                .bounds(x, y, FIELD_WIDTH / 2 - 4, 20).build());
        addRenderableWidget(dev.concord.client.ui.FlatButton.of(Component.translatable("gui.cancel"), b -> onClose())
                .bounds(x + FIELD_WIDTH / 2 + 4, y, FIELD_WIDTH / 2 - 4, 20).build());

        setInitialFocus(colonyField != null ? colonyField : settlementField);
        updateConfirm();
    }

    private void updateConfirm() {
        boolean colonyOk = colonyField == null || !colonyField.getValue().isBlank();
        boolean settlersOk = !needsSettlers() || settlers.total() >= info.settlersRequired();
        confirm.active = colonyOk && settlersOk && !settlementField.getValue().isBlank();
    }

    private void submit() {
        String colony = colonyField == null ? info.colonyName() : colonyField.getValue();
        PacketDistributor.sendToServer(new FoundSettlementPayload(info.pos(), colony, settlementField.getValue(),
                needsSettlers() ? settlers.chosen() : List.of()));
        onClose();
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        super.render(g, mouseX, mouseY, partialTick);
        int x = x();
        int titleY = top() - 40;
        g.drawCenteredString(font, title, width / 2, titleY, 0xFFFFFF);
        if (colonyField != null) {
            g.drawString(font, Component.translatable("concord.screen.found.colony"), x, colonyField.getY() - 11, 0xA0A0A0);
        } else {
            g.drawCenteredString(font, Component.translatable("concord.screen.found.joining", info.colonyName()),
                    width / 2, titleY + 16, 0xA0A0A0);
        }
        g.drawString(font, Component.translatable("concord.screen.found.settlement"), x, settlementField.getY() - 11, 0xA0A0A0);

        if (needsSettlers()) {
            int need = info.settlersRequired();
            g.drawString(font, Component.translatable("concord.screen.found.settlers", settlers.total(), need),
                    x, listTop - 12, settlers.total() >= need ? 0xFF80E080 : 0xFFE0C060);
            settlers.render(g, font, mouseX, mouseY);
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (needsSettlers() && button == 0 && settlers.mouseClicked(mouseX, mouseY)) {
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        if (needsSettlers() && settlers.mouseScrolled(mouseX, mouseY, scrollY)) {
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
