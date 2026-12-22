package dev.concord.client.admin;

import dev.concord.client.ui.Page;
import dev.concord.client.ui.Rect;
import dev.concord.client.ui.Tabs;
import dev.concord.client.ui.UiContext;
import dev.concord.network.AdminSnapshotPayload;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;

import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

import static dev.concord.client.admin.Admin.*;

/** A settlement's economy, in tabs: its wages, and its goods' prices over time. */
public final class EconomyPage implements Page {
    private final Supplier<AdminSnapshotPayload> data;
    private final UUID id;
    private final List<Page> pages;
    private final Tabs tabs = new Tabs("admin:economy", List.of(Component.translatable("concord.screen.admin.economy.wages"),
            Component.translatable("concord.screen.admin.economy.prices")));

    public EconomyPage(Supplier<AdminSnapshotPayload> data, UUID id) {
        this.data = data;
        this.id = id;
        pages = List.of(new WagesPage(data, id), new PricesPage(data, id));
    }

    private Page open() {
        return pages.get(tabs.open());
    }

    private static Rect strip(Rect a) {
        return a.below(ROW + 6, 0);
    }

    private static Rect inner(Rect a) {
        return strip(a).below(Tabs.HEIGHT, 4);
    }

    @Override
    public void render(GuiGraphics g, UiContext ui, Rect a) {
        settlement(data, id).ifPresent(s -> g.drawString(ui.font(), name(s), a.x(), a.y(), GOLD));
        tabs.render(g, ui, strip(a));
        open().render(g, ui, inner(a));
    }

    @Override
    public boolean click(UiContext ui, Rect a, double x, double y, int button) {
        return tabs.click(ui, strip(a), x, y) || open().click(ui, inner(a), x, y, button);
    }

    @Override
    public boolean scroll(UiContext ui, Rect a, double x, double y, double amount) {
        return open().scroll(ui, inner(a), x, y, amount);
    }

    @Override
    public boolean drag(UiContext ui, Rect a, double x, double y) {
        return open().drag(ui, inner(a), x, y);
    }

    @Override
    public boolean release(UiContext ui, Rect a) {
        return open().release(ui, inner(a));
    }
}
